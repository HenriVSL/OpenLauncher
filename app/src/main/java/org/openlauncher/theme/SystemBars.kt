package org.openlauncher.theme

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.data.FolderMode
import org.openlauncher.data.Prefs
import org.openlauncher.data.SearchMode
import org.openlauncher.data.get

/** Status/navigation bar icon tint for one state of the launcher; true = dark icons. */
data class BarIcons(val status: Boolean, val nav: Boolean)

/** Pure decisions behind the launcher's system bars (Look & feel → Dark icons, Transparent bars). */
object SystemBarLogic {

    /**
     * [surfaceDarkIcons] is the tint wanted by a full-screen surface on top of home (drawer, search
     * or folder in Immersive mode, the feed), or null when home is showing. On home, a bar that is
     * not transparent is painted black, so its icons must be light whatever Dark icons says.
     */
    fun barIcons(surfaceDarkIcons: Boolean?, homeDarkIcons: Boolean, transparentStatus: Boolean, transparentNav: Boolean): BarIcons =
        if (surfaceDarkIcons != null) BarIcons(surfaceDarkIcons, surfaceDarkIcons)
        else BarIcons(homeDarkIcons && transparentStatus, homeDarkIcons && transparentNav)

    /**
     * Dark icons over a surface of L* [surfaceTone] drawn at [alpha] (0–255) over the wallpaper:
     * the blended tone decides. Wallpaper tone is taken as 90 (light), 10 (dark) or 50 (unknown);
     * exactly 50 gives light icons, so a fully transparent surface over an unknown wallpaper keeps
     * the old "unknown → light icons" rule.
     */
    fun darkIconsOver(surfaceTone: Double, alpha: Int, wallpaperLight: Boolean?): Boolean {
        val a = alpha.coerceIn(0, 255) / 255.0
        val wallpaperTone = when (wallpaperLight) { true -> 90.0; false -> 10.0; null -> 50.0 }
        return a * surfaceTone + (1 - a) * wallpaperTone > 50.0
    }

    /** Immersive folder scrim: the folder surface over the (blurred) home, see [FOLDER_SCRIM_ALPHA]. */
    fun folderScrim(folder: SurfaceColors): Int = ColorScience.withAlpha(folder.surface, FOLDER_SCRIM_ALPHA)

    /** Opaque enough that the scrim, not the wallpaper, decides the bar icon tint. */
    const val FOLDER_SCRIM_ALPHA = 0xB3
}

/**
 * Applies the bar tint for whatever surface is on top, and the black bars of Look & feel →
 * Transparent notification/navigation bar (off) on home. Surfaces call [apply] after they open or
 * close, and the Launcher's theme observer calls it on every theme change, so the tint never goes
 * stale (no save/restore of earlier values).
 */
object SystemBars {

    private val extraSurfaces = java.util.WeakHashMap<Launcher, () -> Boolean?>()

    /**
     * Registers a surface the Launcher has no controller field for (the feed): [tint] returns its
     * dark-icons choice while it covers home, else null. Pass null to unregister.
     */
    fun setExtraSurface(launcher: Launcher, tint: (() -> Boolean?)?) {
        if (tint == null) extraSurfaces.remove(launcher) else extraSurfaces[launcher] = tint
    }

    /** Tint for the topmost launcher surface; null = home. */
    private fun surfaceTint(launcher: Launcher, state: ThemeState): Boolean? {
        val prefs = launcher.app.prefs
        return when {
            launcher.folders.isOpen && prefs[Prefs.FOLDER_MODE] == FolderMode.IMMERSIVE ->
                !state.colors(ThemeSurface.FOLDER).isDark
            // Immersive search paints the launcher-wide scheme surface edge to edge.
            launcher.search.isOpen && prefs[Prefs.SEARCH_MODE] == SearchMode.IMMERSIVE -> !state.isDark
            launcher.drawer.isOpen -> state.colors(ThemeSurface.DRAWER).darkSystemBarIcons(state.wallpaperLight)
            else -> extraSurfaces[launcher]?.invoke()
        }
    }

    fun apply(launcher: Launcher) {
        val prefs = launcher.app.prefs
        val state = LauncherTheme.get(launcher).current()
        val statusTransparent = prefs[Prefs.LF_TRANSPARENT_STATUS]
        val navTransparent = prefs[Prefs.LF_TRANSPARENT_NAV]
        val icons = SystemBarLogic.barIcons(surfaceTint(launcher, state), state.darkStatusBarIcons, statusTransparent, navTransparent)
        val ctl = androidx.core.view.WindowCompat.getInsetsController(launcher.window, launcher.window.decorView)
        ctl.isAppearanceLightStatusBars = icons.status
        ctl.isAppearanceLightNavigationBars = icons.nav
        scrim(launcher, top = true)?.visibility = if (statusTransparent) View.GONE else View.VISIBLE
        scrim(launcher, top = false)?.visibility = if (navTransparent) View.GONE else View.VISIBLE
    }

    /**
     * Adds the two black bar views on top of home (inside the home layer, so the drawer, search,
     * feed and overlays still draw above them). Call once after home has added its views.
     */
    fun attachScrims(launcher: Launcher) {
        for (top in listOf(true, false)) {
            if (scrim(launcher, top) != null) continue
            val v = BarScrimView(launcher, top)
            launcher.homeLayer.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, if (top) Gravity.TOP else Gravity.BOTTOM))
        }
        apply(launcher)
    }

    private fun scrim(launcher: Launcher, top: Boolean): View? =
        launcher.homeLayer.findViewWithTag(if (top) TAG_STATUS else TAG_NAV)

    private const val TAG_STATUS = "theme_status_bar_scrim"
    private const val TAG_NAV = "theme_nav_bar_scrim"

    /** Black strip as tall as the status (top) or navigation (bottom) bar inset. Ignores touches. */
    @SuppressLint("ViewConstructor")
    private class BarScrimView(context: Context, private val top: Boolean) : View(context) {
        init {
            tag = if (top) TAG_STATUS else TAG_NAV
            setBackgroundColor(Color.BLACK)
            visibility = GONE
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val bars = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.systemBars())
            val h = if (bars == null) 0 else if (top) bars.top else bars.bottom
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
        }

        override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
            requestLayout()
            return super.onApplyWindowInsets(insets)
        }
    }
}

/**
 * Theming for the settings app and other non-launcher activities (action picker, quick start,
 * feed settings, pin item): applies [ThemeContexts.applyToActivity] and recreates the activity
 * when a later theme needs a different base theme. Call in onCreate *before* super.onCreate.
 */
object ThemeActivities {
    /** [windowBackground] false for dialog-style activities, whose window background is the dialog card. */
    fun attach(activity: AppCompatActivity, windowBackground: Boolean = true) {
        val key = ThemeContexts.applyToActivity(activity, windowBackground = windowBackground)
        var recreating = false
        val handle = LauncherTheme.get(activity).observe { s ->
            if (!recreating && !activity.isFinishing && ThemeContexts.themeKey(activity, s) != key) {
                recreating = true
                activity.recreate()
            }
        }
        activity.lifecycle.addObserver(LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_DESTROY) handle.close() })
    }
}
