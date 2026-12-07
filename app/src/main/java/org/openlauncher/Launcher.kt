package org.openlauncher

import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import org.openlauncher.actions.ActionControllerImpl
import org.openlauncher.actions.Gesture
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.drawer.DrawerControllerImpl
import org.openlauncher.feed.FeedController
import org.openlauncher.feed.FeedControllerImpl
import org.openlauncher.folder.FolderControllerImpl
import org.openlauncher.home.HomeControllerImpl
import org.openlauncher.popup.PopupControllerImpl
import org.openlauncher.search.SearchControllerImpl
import org.openlauncher.widgets.WidgetControllerImpl

/**
 * The HOME activity. Builds five stacked layers and hands each to its feature controller:
 *
 *  1. [homeLayer]    desktop pages, dock, page indicator, desktop search bar (home package)
 *  1b. [feedLayer]   the feed page left of the first home page (feed package)
 *  2. [drawerLayer]  the app drawer (drawer package)
 *  3. [searchLayer]  the search window (search package)
 *  4. [overlayLayer] popups, folder windows, widget sheet, drag visuals (popup/folder/widgets/home)
 *
 * Feature code reaches other features only through the controller interfaces in Controllers.kt.
 */
class Launcher : AppCompatActivity() {

    lateinit var root: FrameLayout; private set
    lateinit var homeLayer: FrameLayout; private set
    lateinit var feedLayer: FrameLayout; private set
    lateinit var drawerLayer: FrameLayout; private set
    lateinit var searchLayer: FrameLayout; private set
    lateinit var overlayLayer: FrameLayout; private set

    lateinit var home: HomeController; private set
    lateinit var drag: DragController; private set
    lateinit var drawer: DrawerController; private set
    lateinit var search: SearchController; private set
    lateinit var popup: PopupController; private set
    lateinit var folders: FolderController; private set
    lateinit var widgets: WidgetController; private set
    lateinit var actions: ActionController; private set
    lateinit var feed: FeedController; private set

    /**
     * Receives every touch event before normal dispatch. Return true to consume it. Used by the
     * drag controller to keep tracking a drag that started in the drawer, a popup or a folder.
     */
    var touchInterceptor: ((MotionEvent) -> Boolean)? = null

    /** Called with activity results for requests started by feature code via [startForResult]. */
    private val resultHandlers = HashMap<Int, (Int, Intent?) -> Unit>()
    private var nextRequestCode = 1000

    /** Theming engine observation: re-applies colours live (palette, mode, wallpaper, schedule, Style colours). */
    private var themeHandle: AutoCloseable? = null

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        applyOrientation()
        if (::home.isInitialized) {
            home.reloadSettings()
            drawer.reloadSettings()
            feed.reloadSettings()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyOrientation()

        root = FrameLayout(this)
        homeLayer = layer()
        feedLayer = layer()
        drawerLayer = layer()
        searchLayer = layer()
        overlayLayer = layer()
        setContentView(root)

        val homeImpl = HomeControllerImpl(this, homeLayer)
        home = homeImpl
        drag = homeImpl
        folders = FolderControllerImpl(this)
        widgets = WidgetControllerImpl(this)
        popup = PopupControllerImpl(this)
        drawer = DrawerControllerImpl(this, drawerLayer)
        search = SearchControllerImpl(this, searchLayer)
        actions = ActionControllerImpl(this)
        feed = FeedControllerImpl(this, feedLayer)
        homeImpl.start()

        app.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        org.openlauncher.theme.SystemBars.attachScrims(this)
        var firstTheme = true
        themeHandle = org.openlauncher.theme.LauncherTheme.get(this).observe {
            // The first call is the state the controllers were just built with.
            if (firstTheme) { firstTheme = false; return@observe }
            home.reloadSettings()
            drawer.reloadSettings()
            feed.reloadSettings()
            org.openlauncher.theme.SystemBars.apply(this)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                closeTopSurface()
            }
        })
        org.openlauncher.quickstart.QuickStart.onLauncherCreate(this, savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        org.openlauncher.quickstart.QuickStart.onLauncherResume(this)
    }

    /** Look & feel → Allow home screen rotation. */
    private fun applyOrientation() {
        val want = if (app.prefs[Prefs.LF_ALLOW_ROTATION]) ActivityInfo.SCREEN_ORIENTATION_FULL_USER else ActivityInfo.SCREEN_ORIENTATION_NOSENSOR
        if (requestedOrientation != want) requestedOrientation = want
    }

    override fun onDestroy() {
        themeHandle?.close()
        app.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        if (::feed.isInitialized) feed.destroy()
        super.onDestroy()
    }

    private fun layer() = FrameLayout(this).also { root.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (touchInterceptor?.invoke(ev) == true) return true
        // The feed sees touches before home. With Feed -> Show before first page on, a rightward
        // swipe on page 0 (or from the left edge with Edge swipe) opens the feed, so the Swipe
        // right gesture does not fire there; with the feed off, feed.dispatchTouchEvent never
        // claims a gesture and Swipe right keeps working on every page.
        if (::feed.isInitialized && feed.dispatchTouchEvent(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    /** Closes the topmost transient surface. Returns false when nothing was open. */
    fun closeTopSurface(): Boolean = when {
        popup.isShowing -> { popup.dismiss(); true }
        folders.isOpen -> { folders.close(); true }
        // In edit mode the sheet belongs to it: Back leaves edit mode (which also hides the sheet).
        widgets.isSheetShowing && !home.isInEditMode -> { widgets.hideSheet(); true }
        search.isOpen -> search.onBackPressed().also { if (!it) search.close() } || true
        drawer.isOpen -> drawer.onBackPressed().also { if (!it) drawer.close() } || true
        feed.isOpen -> feed.onBackPressed()
        home.onBackPressed() -> true
        else -> false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val isHome = Intent.ACTION_MAIN == intent.action && intent.hasCategory(Intent.CATEGORY_HOME)
        if (!isHome) return
        // Home pressed while already in front (not returning from another app).
        val alreadyHome = hasWindowFocus() && (intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT) == 0
        if (!alreadyHome) {
            closeAllSurfaces(animate = false)
            return
        }
        if (closeTopSurface()) return
        actions.onGesture(Gesture.HOME_BUTTON)
    }

    fun closeAllSurfaces(animate: Boolean) {
        popup.dismiss()
        if (folders.isOpen) folders.close(animate)
        if (widgets.isSheetShowing) widgets.hideSheet()
        if (search.isOpen) search.close()
        if (drawer.isOpen) drawer.close(animate)
        if (feed.isOpen) feed.close(animate)
        if (home.isInEditMode) home.exitEditMode()
    }

    /** startActivityForResult with a callback, for widget bind/configure and pickers. */
    @Suppress("DEPRECATION")
    fun startForResult(intent: Intent, onResult: (resultCode: Int, data: Intent?) -> Unit) {
        val code = nextRequestCode++
        resultHandlers[code] = onResult
        startActivityForResult(intent, code)
    }

    /** Registers a handler for a request code used by an API that starts the activity itself (AppWidgetHost). */
    fun allocateRequestCode(onResult: (resultCode: Int, data: Intent?) -> Unit): Int {
        val code = nextRequestCode++
        resultHandlers[code] = onResult
        return code
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        resultHandlers.remove(requestCode)?.invoke(resultCode, data)
    }
}
