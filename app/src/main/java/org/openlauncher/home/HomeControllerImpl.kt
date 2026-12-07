package org.openlauncher.home

import android.app.WallpaperManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.openlauncher.DragController
import org.openlauncher.DragPayload
import org.openlauncher.HomeController
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface
import org.openlauncher.actions.Gesture
import org.openlauncher.app
import org.openlauncher.data.AppRepository
import org.openlauncher.data.Prefs
import org.openlauncher.data.SearchBarPlacement
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.search.SearchBarStyler
import org.openlauncher.settings.SettingsActivity
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.SystemBars
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.theme.ThemeSurface
import org.openlauncher.theme.ThemeViews
import org.openlauncher.util.AppActions

/**
 * The home screen: desktop pages, dock, page indicator, desktop search bar, edit mode, widget
 * resizing and every drop target on the home screen (implements both [HomeController] and
 * [DragController]).
 */
class HomeControllerImpl(private val launcher: Launcher, private val container: FrameLayout) :
    HomeController, DragController, HomeView.Callbacks, HomeBinder.Handler, PagedView.Listener, Workspace.EditListener {

    private val app = launcher.app
    private val prefs = app.prefs
    private val layout = app.layout
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val home = HomeView(launcher)
    private val binder = HomeBinder(launcher, home, this)
    private val dragManager = DragManager(launcher, this)

    var config: HomeConfig = HomeConfig.read(prefs)
        private set

    private var editing = false
    private var resizeFrame: View? = null
    private var cardMenu: PopupMenu? = null
    private var downRawX = 0f
    private var downRawY = 0f

    val isLocked: Boolean get() = prefs[Prefs.HOME_LOCK_LAYOUT]

    private val wallpaperZoom = WallpaperZoom(home)

    /**
     * Wallpaper zoom for surfaces that animate in front of home (the drawer reports its open and
     * close progress): 0 = none, 1 = fully zoomed out. Combined with home's own sources (edit
     * mode, app launch); does nothing when Wallpaper zoom effects is off.
     */
    override fun setWallpaperZoom(progress: Float) {
        wallpaperZoom.set(ZOOM_EXTERNAL, progress, animate = false)
        // The drawer covers home: fade the desktop out with it so a see-through drawer (Style →
        // App drawer → Transparency) shows the wallpaper, not icons and labels under its own.
        home.alpha = 1f - progress.coerceIn(0f, 1f)
    }

    override val undoAnchor: View get() = home.undoAnchor

    private fun onHomeResumed() {
        // Back from an app: zoom the wallpaper back in.
        wallpaperZoom.set(ZOOM_LAUNCH, 0f)
    }

    private fun onHomeStopped() {
        // Dock → Remember position off: the dock is back on its first page next time.
        if (!prefs[Prefs.DOCK_REMEMBER_POSITION] && home.dock.childCount > 0) home.dock.snapToPage(0, false)
        // Dock → Automatically close: an overlay dock hides once an app took over.
        if (config.dockOverlay && prefs[Prefs.DOCK_AUTO_CLOSE]) { home.dockHidden = true; dockToggled = false }
    }

    /** Zooms the wallpaper as an app opens (Home → Wallpaper zoom effects). */
    private fun onLaunching() {
        wallpaperZoom.set(ZOOM_LAUNCH, 1f)
        if (config.dockOverlay && prefs[Prefs.DOCK_AUTO_CLOSE]) { home.dockHidden = true; dockToggled = false }
    }

    fun start() {
        container.addView(home, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        home.callbacks = this
        home.workspace.listener = this
        home.workspace.editListener = this
        SearchBarStyler.apply(home.searchBar, launcher)
        home.searchBar.setOnLongClickListener {
            if (!dragManager.isDragging && !editing) launcher.popup.showForSearchBar(null, it)
            true
        }
        home.editBar.house.setOnClickListener { setDefaultPage(home.workspace.currentPage) }
        home.editBar.wallpapers.setOnClickListener { openWallpaperPicker() }
        home.editBar.settings.setOnClickListener {
            runCatching { launcher.startActivity(SettingsActivity.intent(launcher)) }
        }
        launcher.lifecycle.addObserver(LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> onHomeResumed()
                Lifecycle.Event.ON_STOP -> onHomeStopped()
                Lifecycle.Event.ON_DESTROY -> scope.cancel()
                else -> {}
            }
        })
        home.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                updateWallpaper(home.workspace.scrollPos)
                wallpaperZoom.refresh()
            }
            override fun onViewDetachedFromWindow(v: View) {}
        })

        applyConfig()
        applyTheme()
        home.workspace.snapToPage(defaultPage, false)

        scope.launch {
            combine(layout.items, app.apps.apps) { items, apps -> items to apps }.collect { (items, apps) ->
                bind(items, apps)
            }
        }
        loadDefaultLayoutIfEmpty()
        scope.launch { app.apps.changes.collect { onPackageChange(it) } }
        // Icon pack, shape or per-package icon changes: reload icons in place.
        scope.launch {
            app.icons.version.drop(1).collect {
                binder.invalidateIcons()
                bind(layout.items.value, app.apps.apps.value)
            }
        }
    }

    /** First run, and after Reset to default or a restore that left no items. */
    private fun loadDefaultLayoutIfEmpty() {
        scope.launch {
            val apps = app.apps.apps.first { it.isNotEmpty() }
            if (layout.isEmpty) {
                DefaultLayoutLoader(launcher).load(layout, apps, config.dockIcons, config.columns, config.rows)
            }
        }
    }

    // ---- Settings and binding ----

    private fun applyConfig() {
        val c = config
        if (editing) {
            editing = false
            home.setEditMode(false)
            home.workspace.setEditMode(false, false, 1f, 0f)
            wallpaperZoom.set(ZOOM_EDIT, 0f, animate = false)
        }
        // A smaller grid would leave items outside it, drawn over the dock or not at all.
        if (!layout.isEmpty) {
            val moved = Placement.fitToGrid(layout.items.value, prefs[Prefs.HOME_PAGE_COUNT], c.columns, c.rows, c.subgrid)
            if (moved.isNotEmpty()) layout.updateAll(moved)
            // Fewer dock icons or pages: overflowing dock items move on instead of vanishing.
            val dockMoved = Placement.fitDock(
                layout.items.value, c.dockIcons, c.dockPages, prefs[Prefs.HOME_PAGE_COUNT], c.columns, c.rows, c.subgrid,
            )
            if (dockMoved.isNotEmpty()) layout.updateAll(dockMoved)
        }
        wallpaperZoom.enabled = prefs[Prefs.HOME_WALLPAPER_ZOOM]
        wallpaperZoom.animationsEnabled = !c.disableAnimations
        binder.setConfig(c)
        binder.clear()
        home.config = c
        // Overlay docks start hidden; a Toggle dock choice survives unrelated settings changes.
        home.dockHidden = c.dockOverlay != dockToggled
        val ws = home.workspace
        ws.removeAllViews()
        ws.effect = c.transition
        ws.infinite = c.infinite
        ws.animationsEnabled = !c.disableAnimations
        ensurePages(Placement.pagesNeeded(layout.items.value, prefs[Prefs.HOME_PAGE_COUNT]))
        val dock = home.dock
        val dockPage = if (prefs[Prefs.DOCK_REMEMBER_POSITION]) dock.currentPage else 0
        dock.removeAllViews()
        dock.infinite = c.dockInfinite
        dock.animationsEnabled = !c.disableAnimations
        for (i in 0 until c.dockPages) {
            dock.addView(CellLayout(launcher, c.dockIcons, 1).apply { labelsShown = c.dockLabels })
        }
        dock.snapToPage(dockPage.coerceIn(0, c.dockPages - 1), false)
        applyWindowFlags()
        bind(layout.items.value, app.apps.apps.value)
    }

    private fun newPage() = CellLayout(launcher, config.columns, config.rows).apply { labelsShown = config.labels }

    private fun ensurePages(n: Int) {
        val ws = home.workspace
        val target = n.coerceAtLeast(1)
        while (ws.pageCount < target) ws.addPage(newPage())
        while (ws.pageCount > target) ws.removeLastPage()
        if (home.indicator.count != ws.pageCount) home.post { updateWallpaper(ws.scrollPos) }
        home.indicator.count = ws.pageCount
        home.requestLayout()
    }

    private fun bind(items: List<LayoutItem>, apps: List<org.openlauncher.model.AppInfo>) {
        ensurePages(Placement.pagesNeeded(items, prefs[Prefs.HOME_PAGE_COUNT]))
        binder.bind(items, apps)
    }

    override fun reloadSettings() {
        val c = HomeConfig.read(prefs)
        val old = config
        if (c != old) {
            config = c
            applyConfig()
            if (c.searchPlacement == SearchBarPlacement.WIDGET && old.searchPlacement != SearchBarPlacement.WIDGET) addSearchWidgetIfMissing()
        } else {
            ensurePages(Placement.pagesNeeded(layout.items.value, prefs[Prefs.HOME_PAGE_COUNT]))
            applyWindowFlags()
        }
        if (wallpaperZoom.enabled != prefs[Prefs.HOME_WALLPAPER_ZOOM]) wallpaperZoom.enabled = prefs[Prefs.HOME_WALLPAPER_ZOOM]
        restyleSearchBars()
        applyTheme()
        updateEditBar()
        if (prefs[Prefs.HOME_NEEDS_DEFAULT_LAYOUT]) {
            prefs.set(Prefs.HOME_NEEDS_DEFAULT_LAYOUT, false)
            loadDefaultLayoutIfEmpty()
        }
    }

    /** Search bar settings (radius, right-hand icon) on home's bar and every search widget. */
    private fun restyleSearchBars() {
        SearchBarStyler.apply(home.searchBar, launcher)
        for (item in binder.boundItems) {
            if (item.type != ItemType.SEARCH_WIDGET) continue
            val frame = binder.viewFor(item.id) as? ViewGroup ?: continue
            findSearchBar(frame)?.let { SearchBarStyler.apply(it, launcher) }
        }
    }

    private fun findSearchBar(v: View): org.openlauncher.ui.SearchBarView? {
        if (v is org.openlauncher.ui.SearchBarView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findSearchBar(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun addSearchWidgetIfMissing() {
        if (layout.items.value.any { it.type == ItemType.SEARCH_WIDGET }) return
        val p = findPlacement(minOf(4, config.columns), 1) ?: return
        layout.add(p.copy(type = ItemType.SEARCH_WIDGET))
    }

    private var statusBarPref: Boolean? = null
    private var statusBarToggled = false

    /** Toggle notification bar action: flips the status bar from its configured visibility. */
    override fun toggleStatusBar() {
        statusBarToggled = !statusBarToggled
        val window = launcher.window
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        applyWindowFlags()
    }

    /** Status bar visibility, icon tint and black bars on home (Look & feel). */
    private fun applyWindowFlags() {
        val window = launcher.window
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        // The Toggle notification bar action flips the configured state until the setting changes.
        val showPref = prefs[Prefs.LF_SHOW_STATUS_BAR]
        if (showPref != statusBarPref) { statusBarPref = showPref; statusBarToggled = false }
        if (showPref != statusBarToggled) ctl.show(WindowInsetsCompat.Type.statusBars()) else ctl.hide(WindowInsetsCompat.Type.statusBars())
        // Picks the drawer's / search window's tint instead while they are open.
        SystemBars.apply(launcher)
    }

    private var themeKey: Any? = null

    /** Style → Home screen colours on home-owned chrome; rebinds icons when label or folder-icon colours change. */
    private fun applyTheme() {
        val t = LauncherTheme.get(launcher).current()
        val h = t.colors(ThemeSurface.HOME)
        home.editBar.applyColors(h)
        val key = listOf(h.customText, h.text, t.colors(ThemeSurface.FOLDER).background)
        if (themeKey != null && key != themeKey) {
            binder.invalidateIcons()
            bind(layout.items.value, app.apps.apps.value)
        }
        themeKey = key
    }

    // ---- Pages ----

    private val defaultPage: Int get() = prefs[Prefs.HOME_DEFAULT_PAGE].coerceIn(0, maxOf(home.workspace.pageCount - 1, 0))

    // While the workspace settles, the page it is heading to (Home button, feed swipe, placement).
    override val currentPage: Int get() = home.workspace.targetPage.coerceAtMost(maxOf(pageCount - 1, 0))
    override val pageCount: Int get() = home.workspace.pageCount

    override fun isOnDefaultPage() = currentPage == defaultPage
    override fun goToDefaultPage(animate: Boolean) = home.workspace.snapToPage(defaultPage, animate)
    override fun jumpToPage(page: Int) = home.workspace.snapToPage(page.coerceIn(0, maxOf(pageCount - 1, 0)))

    /** Appends an empty page and returns its index. */
    fun addPage(): Int {
        val n = pageCount + 1
        prefs.set(Prefs.HOME_PAGE_COUNT, n)
        ensurePages(n)
        return n - 1
    }

    /** Removes up to [max] empty pages from the end (pages added while dragging). */
    fun trimTrailingEmptyPages(max: Int) {
        var left = max
        while (left-- > 0 && pageCount > 1) {
            val last = pageCount - 1
            if (layout.items.value.any { it.container == Container.DESKTOP && it.screen == last }) break
            prefs.set(Prefs.HOME_PAGE_COUNT, last)
            if (currentPage >= last) home.workspace.snapToPage(last - 1, false)
            ensurePages(last)
        }
    }

    private fun setDefaultPage(page: Int) {
        if (page !in 0 until pageCount) return
        prefs.set(Prefs.HOME_DEFAULT_PAGE, page)
        updateEditBar()
    }

    private fun updateEditBar() {
        home.editBar.setDefault(home.workspace.currentPage == defaultPage)
        home.editBar.house.visibility = if (home.workspace.currentPage < pageCount) View.VISIBLE else View.INVISIBLE
    }

    private fun movePage(from: Int, to: Int) {
        val n = pageCount
        val map = PageMath.moveMapping(from, to, n)
        val changed = layout.items.value.filter { it.container == Container.DESKTOP && it.screen in 0 until n && map[it.screen] != it.screen }
            .map { it.copy(screen = map[it.screen]) }
        layout.updateAll(changed)
        prefs.set(Prefs.HOME_DEFAULT_PAGE, PageMath.defaultAfterMove(prefs[Prefs.HOME_DEFAULT_PAGE], from, to, n))
        home.workspace.snapToPage(to, false)
        updateEditBar()
        // The workspace settles on the moved card after this frame; refresh the house then too.
        home.post { updateEditBar() }
    }

    private fun removePage(page: Int) {
        val n = pageCount
        if (n <= 1 || page !in 0 until n) return
        val all = layout.items.value
        val top = all.filter { it.container == Container.DESKTOP && it.screen == page }
        val folderIds = top.filter { it.type == ItemType.FOLDER }.map { it.id }.toSet()
        val removed = top + all.filter { it.container in folderIds }
        val oldDefault = prefs[Prefs.HOME_DEFAULT_PAGE]
        for (it in top) layout.remove(it.id)
        layout.updateAll(layout.items.value.filter { it.container == Container.DESKTOP && it.screen > page }.map { it.copy(screen = it.screen - 1) })
        prefs.set(Prefs.HOME_DEFAULT_PAGE, PageMath.defaultAfterRemove(oldDefault, page, n))
        prefs.set(Prefs.HOME_PAGE_COUNT, n - 1)
        ensurePages(Placement.pagesNeeded(layout.items.value, n - 1))
        home.workspace.snapToPage(minOf(page, pageCount - 1), false)
        updateEditBar()
        showUndo(R.string.home_page_removed, onUndo = {
            layout.updateAll(layout.items.value.filter { it.container == Container.DESKTOP && it.screen >= page }.map { it.copy(screen = it.screen + 1) })
            prefs.set(Prefs.HOME_PAGE_COUNT, pageCount + 1)
            ensurePages(pageCount + 1)
            layout.restore(removed)
            prefs.set(Prefs.HOME_DEFAULT_PAGE, oldDefault)
            home.workspace.snapToPage(page, false)
            updateEditBar()
        }, onCommit = { deleteWidgets(removed) })
    }

    /** Removes a desktop/dock item (and a folder's contents) with an Undo bar. */
    fun removeWithUndo(item: LayoutItem) {
        val removed = listOf(item) + layout.items.value.filter { it.container == item.id }
        layout.remove(item.id)
        showUndo(R.string.home_item_removed, onUndo = { layout.restore(removed) }, onCommit = { deleteWidgets(removed) })
    }

    private fun deleteWidgets(items: List<LayoutItem>) {
        for (it in items) if (it.type == ItemType.WIDGET) launcher.widgets.deleteWidget(it)
    }

    private fun showUndo(text: Int, onUndo: () -> Unit, onCommit: () -> Unit) {
        if (!prefs[Prefs.LF_UNDO_BAR]) { onCommit(); return }
        ThemeViews.snackbar(Snackbar.make(home, text, Snackbar.LENGTH_LONG), LauncherTheme.get(launcher).colors(ThemeSurface.POPUP))
            // Above the dock, search bar and indicator (or the widget sheet in edit mode), never over them.
            .setAnchorView(home.undoAnchor)
            .setAction(R.string.home_undo) { onUndo() }
            .addCallback(object : Snackbar.Callback() {
                override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                    if (event != DISMISS_EVENT_ACTION) onCommit()
                }
            })
            .show()
    }

    // ---- PagedView.Listener (workspace) ----

    override fun onScroll(pos: Float) {
        val n = pageCount
        home.indicator.setPosition(if (config.infinite) pos else pos.coerceIn(0f, maxOf(n - 1, 0).toFloat()))
        updateWallpaper(pos)
    }

    override fun onPageSettled(page: Int) {
        updateEditBar()
    }

    override fun onEdgeSwipe(next: Boolean) {
        if (editing) return
        // A left swipe asks for the next page.
        onGesture(if (next) Gesture.SWIPE_LEFT else Gesture.SWIPE_RIGHT)
    }

    private fun updateWallpaper(pos: Float) {
        val token = home.windowToken ?: return
        val n = pageCount
        runCatching {
            val wm = WallpaperManager.getInstance(launcher)
            wm.setWallpaperOffsetSteps(if (n > 1) 1f / (n - 1) else 1f, 1f)
            wm.setWallpaperOffsets(token, PageMath.wallpaperOffset(pos, n, config.wallpaperScroll), 0.5f)
        }
    }

    // ---- HomeView.Callbacks ----

    override val gesturesEnabled: Boolean get() = !dragManager.isDragging && resizeFrame == null

    override fun onGesture(gesture: Gesture) {
        launcher.actions.onGesture(gesture, home)
    }

    override fun onItemSwipe(item: LayoutItem, up: Boolean): Boolean {
        val action = if (up) item.swipeUpAction else item.swipeDownAction
        val v = binder.viewFor(item.id)
        if (!action.isNullOrEmpty() && action != "none") {
            return launcher.actions.run(action, v)
        }
        if (item.type == ItemType.FOLDER && item.swipeToOpen && v != null) {
            launcher.folders.open(item, v)
            return true
        }
        return false
    }

    override fun onEmptyLongPress() = enterEditMode()

    // ---- HomeBinder.Handler ----

    override fun onItemTouchDown(item: LayoutItem, view: View, ev: MotionEvent) {
        downRawX = ev.rawX
        downRawY = ev.rawY
    }

    override fun onItemClick(item: LayoutItem, view: View) {
        if (dragManager.isDragging || editing) return
        when (item.type) {
            ItemType.APP -> item.appKey?.let { if (AppActions.launch(launcher, it, view)) onLaunching() }
            ItemType.DEEP_SHORTCUT -> startShortcut(item, view)
            ItemType.INTENT_SHORTCUT -> if (startIntentShortcut(item, view)) onLaunching()
            ItemType.FOLDER -> {
                val first = layout.folderContents(item.id).firstOrNull()
                if (item.swipeToOpen && first != null) onItemClick(first, view)
                else launcher.folders.open(item, view)
                return
            }
            ItemType.WIDGET, ItemType.SEARCH_WIDGET -> return
        }
    }

    private fun startShortcut(item: LayoutItem, view: View) {
        val key = item.appKey ?: return
        val id = item.intentUri ?: return
        val user = app.apps.userFor(key.userSerial) ?: return
        val ok = runCatching {
            launcher.getSystemService(LauncherApps::class.java)
                .startShortcut(key.component.packageName, id, AppActions.boundsOf(view), AppActions.launchOptions(launcher, view)?.toBundle(), user)
            app.usage.recordLaunch(org.openlauncher.drawer.DrawerLogic.shortcutUsageKey(key.component.packageName, id))
        }.isSuccess
        if (ok) onLaunching() else Toast.makeText(launcher, "Can't open shortcut", Toast.LENGTH_SHORT).show()
    }

    private fun startIntentShortcut(item: LayoutItem, view: View): Boolean = launcher.widgets.openIntentShortcut(item, view)

    override fun onItemLongClick(item: LayoutItem, view: View, surface: Surface) {
        if (dragManager.isDragging || editing) return
        home.suppressGestures = true
        // Keep the workspace from turning the rest of this touch into a page swipe.
        view.parent?.requestDisallowInterceptTouchEvent(true)
        when (item.type) {
            ItemType.FOLDER -> launcher.popup.showForFolder(item, view)
            ItemType.WIDGET, ItemType.SEARCH_WIDGET -> launcher.popup.showForWidget(item, view)
            else -> launcher.popup.showForItem(item, view, surface)
        }
        if (!isLocked) dragManager.beginPending(item, view, downRawX, downRawY, surface)
    }

    // ---- DragController ----

    override fun startDrag(payload: DragPayload, view: View, touchX: Float, touchY: Float, source: Surface) {
        dismissResize()
        dragManager.startDrag(payload, view, touchX, touchY, source)
    }

    override val isDragging: Boolean get() = dragManager.isDragging

    // ---- Edit mode ----

    override val isInEditMode: Boolean get() = editing

    override fun enterEditMode() {
        if (editing) return
        dismissResize()
        launcher.popup.dismiss()
        dragManager.cancelPending()
        editing = true
        val wsTop = home.workspaceTop.toFloat()
        val wsH = (home.workspaceBottom - home.workspaceTop).toFloat().coerceAtLeast(1f)
        val dp = launcher.resources.displayMetrics.density
        val targetTop = home.insetTop + 72 * dp
        // The card ends just above the widget sheet.
        val scale = ((home.editSheetTop() - 24 * dp - targetTop) / wsH).coerceIn(0.4f, 0.7f)
        val pivotY = ((targetTop - wsTop) / (1f - scale)).coerceAtLeast(0f)
        home.setEditMode(true)
        home.workspace.setEditMode(true, !config.disableAnimations, scale, pivotY)
        wallpaperZoom.set(ZOOM_EDIT, 1f)
        updateEditBar()
        launcher.widgets.showSheet()
    }

    override fun exitEditMode() {
        if (!editing) return
        editing = false
        cardMenu?.dismiss()
        home.setEditMode(false)
        home.workspace.setEditMode(false, !config.disableAnimations, 1f, home.workspace.scalePivotY)
        wallpaperZoom.set(ZOOM_EDIT, 0f)
        if (launcher.widgets.isSheetShowing) launcher.widgets.hideSheet()
    }

    override fun onBackPressed(): Boolean {
        if (resizeFrame != null) { dismissResize(); return true }
        if (editing) { exitEditMode(); return true }
        return false
    }

    override fun onCardTapped(page: Int) {
        exitEditMode()
        home.workspace.snapToPage(page)
    }

    override fun onCardLongPressed(page: Int, card: View) {
        val menu = PopupMenu(ThemeContexts.wrap(launcher), card)
        menu.menu.add(0, 1, 0, R.string.home_default_page)
        menu.menu.add(0, 2, 1, R.string.home_remove_page).isEnabled = pageCount > 1 && !isLocked
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> setDefaultPage(page)
                2 -> removePage(page)
            }
            true
        }
        menu.show()
        cardMenu = menu
    }

    override fun onCardDragStarted() {
        cardMenu?.dismiss()
        cardMenu = null
    }

    override fun onPageMoved(from: Int, to: Int) {
        if (isLocked) return
        movePage(from, to)
    }

    override fun onAddPageTapped() {
        if (isLocked) return
        val p = addPage()
        home.workspace.snapToPage(p)
    }

    private fun openWallpaperPicker() {
        val chooser = Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), launcher.getString(R.string.home_choose_wallpaper))
        runCatching { launcher.startActivity(chooser) }
    }

    /** Whether Toggle dock flipped the dock away from its configured state. */
    private var dockToggled = false

    override fun toggleDock() {
        home.dockHidden = !home.dockHidden
        dockToggled = home.dockHidden != config.dockOverlay
    }

    // ---- Items ----

    override fun viewFor(itemId: Long): View? = binder.viewFor(itemId)

    override fun startResize(itemId: Long) {
        val item = layout.get(itemId) ?: return
        if (item.container != Container.DESKTOP || isLocked) return
        dismissResize()
        launcher.popup.dismiss()
        home.workspace.snapToPage(item.screen, false)
        val cell = home.workspace.pageAt(item.screen) ?: return
        val c = config
        val occ = Placement.desktopOccupancy(layout.items.value, item.screen, c.columns, c.rows, c.subgrid)
        val frame = ResizeFrame(
            launcher, cell, occ, item.id, Placement.rectOf(item), prefs[Prefs.HOME_WIDGET_OVERLAP], c.subgrid,
            onChange = { r ->
                layout.get(itemId)?.let {
                    layout.update(it.copy(cellX = r.cellX, cellY = r.cellY, subX = r.subX, subY = r.subY, spanX = r.spanX, spanY = r.spanY))
                }
            },
            onDone = { dismissResize() },
        )
        launcher.overlayLayer.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        resizeFrame = frame
    }

    private fun dismissResize() {
        resizeFrame?.let { launcher.overlayLayer.removeView(it) }
        resizeFrame = null
    }

    override fun findPlacement(spanX: Int, spanY: Int): LayoutItem? = findPlacement(spanX, spanY, currentPage)

    /** First free area from [fromPage] on (new apps start at the first page: "first free cell"). */
    private fun findPlacement(spanX: Int, spanY: Int, fromPage: Int): LayoutItem? {
        if (isLocked) return null
        val c = config
        val f = Placement.findOnDesktop(layout.items.value, pageCount, fromPage, c.columns, c.rows, c.subgrid, spanX, spanY)
        if (f.addsPage) addPage()
        return LayoutItem(
            type = ItemType.APP, container = Container.DESKTOP, screen = f.screen,
            cellX = f.rect.cellX, cellY = f.rect.cellY, subX = f.rect.subX, subY = f.rect.subY,
            spanX = f.rect.spanX, spanY = f.rect.spanY,
        )
    }

    // ---- Package changes ----

    private suspend fun onPackageChange(change: AppRepository.Change) {
        when (change) {
            is AppRepository.Change.Added -> {
                if (!prefs[Prefs.HOME_ADD_NEW_APPS]) return
                val apps = withTimeoutOrNull(5000) {
                    app.apps.apps.first { list -> list.any { it.packageName == change.packageName && it.user == change.user } }
                } ?: return
                for (a in apps.filter { it.packageName == change.packageName && it.user == change.user }) {
                    if (layout.items.value.any { it.type == ItemType.APP && it.appKey == a.key }) continue
                    val p = findPlacement(1, 1, fromPage = 0) ?: return
                    layout.add(p.copy(type = ItemType.APP, appKey = a.key))
                }
            }
            is AppRepository.Change.Removed -> {
                withTimeoutOrNull(5000) {
                    app.apps.apps.first { list -> list.none { it.packageName == change.packageName && it.user == change.user } }
                }
                // Still listed after the reload: it was replaced (update), not uninstalled.
                if (app.apps.apps.value.any { it.packageName == change.packageName && it.user == change.user }) return
                val serial = app.apps.serialFor(change.user)
                val gone = layout.items.value.filter {
                    it.appKey?.component?.packageName == change.packageName && it.appKey?.userSerial == serial &&
                        it.type != ItemType.FOLDER
                }
                for (it in gone) {
                    if (it.type == ItemType.WIDGET) launcher.widgets.deleteWidget(it)
                    if (layout.get(it.id) != null) layout.remove(it.id)
                }
            }
            is AppRepository.Change.Updated -> app.icons.invalidate(change.packageName)
        }
    }

    private companion object {
        const val ZOOM_EDIT = "edit"
        const val ZOOM_LAUNCH = "launch"
        const val ZOOM_EXTERNAL = "external"
    }
}
