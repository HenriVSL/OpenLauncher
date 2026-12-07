package org.openlauncher.drawer

import org.openlauncher.search.SearchBarStyler
import org.openlauncher.feed.FeedColors
import org.openlauncher.feed.cards.CardRepository
import org.openlauncher.feed.cards.CardSurface
import org.openlauncher.feed.cards.CardsHost
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import org.openlauncher.DragPayload
import org.openlauncher.DrawerController
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.data.BarPlacement
import org.openlauncher.data.DrawerStyle
import org.openlauncher.data.DrawerTransition
import org.openlauncher.data.get
import org.openlauncher.folder.FolderControllerImpl
import org.openlauncher.folder.FolderIconStyle
import org.openlauncher.folder.FolderWindow
import org.openlauncher.model.AppInfo
import org.openlauncher.model.AppKey
import org.openlauncher.popup.PopupContainer
import org.openlauncher.theme.SystemBars
import org.openlauncher.util.AppActions
import java.text.Collator
import kotlin.math.hypot

/**
 * The app drawer: a full-screen panel in [Launcher.drawerLayer] with a filtering search field,
 * frequent shortcut chips, a frequent apps row and every visible app in a grid, list or paged
 * grid, plus tabs (Apps/Work/user tabs), drawer folders and a fast scrollbar.
 */
class DrawerControllerImpl(private val launcher: Launcher, private val container: FrameLayout) :
    DrawerController, DrawerCallbacks, DrawerRootView.Listener, DrawerFolderHost {

    private val app = launcher.app
    private val prefs = app.prefs
    private val density = launcher.resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * density).toInt()
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val matcher = AppMatcher()
    private val groupStore = DrawerGroupStore.get(launcher)
    private val cells = DrawerCells(launcher, this)
    private val cardRepo = CardRepository.get(launcher)
    private val cards = CardsHost(launcher, CardSurface.DRAWER, FeedColors.cardStyleFor(launcher)).also { cells.cardsView = it.view }
    private var lastHasCards: Boolean? = null

    private fun hasDrawerCards() = cardRepo.cards.value.any { it.enabled && CardSurface.DRAWER in it.surfaces }
    private val collator = Collator.getInstance()
    private val buckets: (String) -> String = DrawerBuckets.forLocale()
    private val flingVelocity = ViewConfiguration.get(launcher).scaledMinimumFlingVelocity * 6f
    private val dragSlop = ViewConfiguration.get(launcher).scaledTouchSlop.toFloat()

    private var config = DrawerConfig.read(prefs)
    private var colors = DrawerColors.resolve(launcher, config.transparency)

    // ---- Data ----
    private var allApps: List<AppInfo> = emptyList()
    private var rawApps: List<AppInfo> = emptyList()
    private var lastIconVersion = -1
    private var hidden: Set<AppKey> = emptySet()
    private var groups: List<DrawerGroup> = emptyList()
    private var overrides: Map<String, DrawerCategory> = emptyMap()
    private var excluded: Set<String> = emptySet()
    private var folderMeta: Map<String, DrawerFolderMeta> = emptyMap()
    private val folderList = MutableStateFlow<List<DrawerFolder>>(emptyList())
    override val folders: StateFlow<List<DrawerFolder>> get() = folderList
    private var folderIconStyle = FolderIconStyle.from(launcher)
    private var chips: List<ShortcutChip> = emptyList()
    private var query = ""
    private var tabs: List<DrawerLogic.TabSpec> = emptyList()
    private var currentTab = 0

    // ---- Views ----
    private val root = DrawerRootView(launcher)
    private val panel = FrameLayout(launcher)
    private val column = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
    private val content = FrameLayout(launcher)
    private val searchField = DrawerSearchField(launcher)
    private val tabBar = DrawerTabBar(launcher)
    /** The open drawer folder (shared folder window in the overlay layer) and folder popup. */
    private var folderWindow: FolderWindow? = null
    private var folderPopup: PopupContainer? = null
    private var recycler: RecyclerView? = null
    private var adapter: DrawerAdapter? = null
    private var scroller: FastScrollerView? = null
    private var pager: RecyclerView? = null
    private var pagesAdapter: DrawerPagesAdapter? = null
    private var indicator: DrawerPageIndicator? = null
    private var header: LinearLayout? = null
    private var tabPlacement = BarPlacement.NONE
    private var insets: WindowInsetsCompat? = null

    // ---- State ----
    override var isOpen = false
        private set
    private var pendingCloseAfterLaunch = false
    private var pendingResetAfterLaunch = false
    private var chipsJob: Job? = null
    private var prewarmJob: Job? = null
    private val iconTouch = IconTouch()
    override val iconTouchListener: View.OnTouchListener get() = iconTouch

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!config.rememberPosition) resetPosition()
        }
    }

    init {
        root.visibility = View.GONE
        root.listener = this
        root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        container.addView(root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        panel.isFocusableInTouchMode = true // lets the search field give up focus cleanly
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            insets = ins
            applyInsets()
            ins
        }

        searchField.onQueryChanged = { q -> if (q != query) { query = q; refresh(); scrollToTop() } }
        searchField.onSubmit = { q -> openSearchWindow(q) }
        tabBar.onTabSelected = { i -> if (i != currentTab) { currentTab = i; refresh(); scrollToTop() } }

        buildPanel()
        observe()

        ContextCompat.registerReceiver(launcher, screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        launcher.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = onLauncherStopped()
            override fun onDestroy(owner: LifecycleOwner) {
                scope.cancel()
                handler.removeCallbacksAndMessages(null)
                runCatching { launcher.unregisterReceiver(screenOffReceiver) }
            }
        })
    }

    // =====================================================================================
    // Building views
    // =====================================================================================

    private fun buildPanel() {
        cells.config = config
        cells.colors = colors
        panel.removeAllViews()
        column.removeAllViews()
        content.removeAllViews()
        (searchField.parent as? ViewGroup)?.removeView(searchField)
        (tabBar.parent as? ViewGroup)?.removeView(tabBar)
        recycler = null; adapter = null; scroller = null
        pager = null; pagesAdapter = null; indicator = null; header = null
        tabPlacement = BarPlacement.NONE

        panel.background = ColorDrawable(colors.background)
        styleSearchField()
        searchField.setPrivateKeyboard(config.privateKeyboard)

        if (config.style == DrawerStyle.HORIZONTAL) buildPaged() else buildList()

        val searchLp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(16), dp(8), dp(16), dp(8)) }
        if (config.searchPlacement == BarPlacement.TOP) column.addView(searchField, searchLp)
        column.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (config.searchPlacement == BarPlacement.BOTTOM) column.addView(searchField, searchLp)

        panel.addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        refresh()
        applyInsets()
    }

    private fun buildList() {
        val listStyle = config.style == DrawerStyle.LIST
        val span = if (listStyle) 1 else config.columns
        val a = DrawerAdapter(cells, listStyle)
        val rv = RecyclerView(launcher).apply {
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            itemAnimator = null
            layoutManager = GridLayoutManager(launcher, span).also { it.spanSizeLookup = a.spanLookup(span) }
            adapter = a
            recycledViewPool.setMaxRecycledViews(DrawerAdapter.T_CELL, config.columns * 12)
            recycledViewPool.setMaxRecycledViews(DrawerAdapter.T_ROW, 24)
            val endPad = if (config.fastScrollbar) dp(16) else dp(8)
            setPaddingRelative(dp(8), dp(4), endPad, dp(8))
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
                }
            })
        }
        recycler = rv
        adapter = a
        content.addView(rv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (config.fastScrollbar) {
            val fs = FastScrollerView(launcher, rv).apply {
                setColors(colors.accent, colors.onAccent, FastScrollerView.idleColor(colors.text))
                setPadding(0, dp(8), 0, dp(8))
                onDragStateChanged = { if (it) hideKeyboard() }
            }
            scroller = fs
            content.addView(fs, FrameLayout.LayoutParams(fs.stripWidth + dp(96), MATCH_PARENT, Gravity.END))
        }
    }

    private fun buildPaged() {
        val box = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
        val h = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        val pa = DrawerPagesAdapter(cells, config.rows, config.columns)
        val ind = DrawerPageIndicator(launcher).apply {
            activeColor = colors.accent
            inactiveColor = FastScrollerView.idleColor(colors.text)
        }
        val rv = RecyclerView(launcher).apply {
            layoutManager = LinearLayoutManager(launcher, LinearLayoutManager.HORIZONTAL, false)
            overScrollMode = View.OVER_SCROLL_NEVER
            itemAnimator = null
            adapter = pa
            setPadding(dp(8), 0, dp(8), 0)
            clipToPadding = true
            PagerSnapHelper().attachToRecyclerView(this)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val w = rv.width - rv.paddingLeft - rv.paddingRight
                    if (w > 0) ind.position = rv.computeHorizontalScrollOffset().toFloat() / w
                }
                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
                }
            })
        }
        box.addView(h, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        box.addView(rv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        box.addView(ind, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        content.addView(box, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        header = h
        pager = rv
        pagesAdapter = pa
        indicator = ind
    }

    private fun placeTabBar(placement: BarPlacement) {
        if (placement == tabPlacement && (placement == BarPlacement.NONE || tabBar.parent != null)) return
        (tabBar.parent as? ViewGroup)?.removeView(tabBar)
        tabPlacement = placement
        val idx = column.indexOfChild(content)
        val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        when (placement) {
            BarPlacement.TOP -> column.addView(tabBar, idx, lp)
            BarPlacement.BOTTOM -> column.addView(tabBar, idx + 1, lp)
            BarPlacement.NONE -> Unit
        }
        applyInsets()
    }

    private fun applyInsets() {
        val ins = insets ?: return
        val bars = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = ins.getInsets(WindowInsetsCompat.Type.ime()).bottom
        // adjustNothing: lift the content above the keyboard ourselves.
        val imeUp = ime > bars.bottom
        val barAtBottom = config.searchPlacement == BarPlacement.BOTTOM ||
            tabPlacement == BarPlacement.BOTTOM || config.style == DrawerStyle.HORIZONTAL
        val panelBottom = when {
            imeUp -> ime
            barAtBottom -> bars.bottom
            else -> 0 // the list scrolls behind the navigation bar and pads itself instead
        }
        panel.setPadding(bars.left, bars.top, bars.right, panelBottom)
        recycler?.updatePadding(bottom = if (panelBottom == 0) bars.bottom + dp(8) else dp(8))
    }

    // =====================================================================================
    // Data
    // =====================================================================================

    private fun observe() {
        // Adding or removing the drawer's cards row (Cards settings) changes the list itself.
        scope.launch {
            cardRepo.cards.collect {
                val has = hasDrawerCards()
                if (lastHasCards != null && has != lastHasCards) refresh()
                lastHasCards = has
            }
        }
        scope.launch {
            val groupState = combine(groupStore.groups, groupStore.folderMeta, groupStore.categoryExcluded) { g, m, e -> Triple(g, m, e) }
            combine(app.apps.apps, app.hiddenApps.hidden, groupState, groupStore.categoryOverrides, combine(app.icons.version, app.icons.overrides.version) { a, b -> a + b * 1_000_003 }) { a, h, g, o, v ->
                arrayOf(a, h, g, o, v)
            }.collect { arr ->
                @Suppress("UNCHECKED_CAST")
                run {
                    val newApps = arr[0] as List<AppInfo>
                    val iconVersion = arr[4] as Int
                    if (newApps !== rawApps || iconVersion != lastIconVersion) prewarmIcons(newApps)
                    rawApps = newApps
                    lastIconVersion = iconVersion
                    // Per-app label overrides (Edit shortcut dialog) apply everywhere in the drawer.
                    var renamed = false
                    val labelled = newApps.map { a ->
                        app.icons.labelFor(a).let { l -> if (l == a.label) a else { renamed = true; a.copy(label = l) } }
                    }
                    // The repository sorts by the original labels; renamed apps move to their new place.
                    allApps = if (renamed) labelled.sortedWith { x, y -> collator.compare(x.label, y.label) } else labelled
                    hidden = arr[1] as Set<AppKey>
                    val (g, m, e) = arr[2] as Triple<List<DrawerGroup>, Map<String, DrawerFolderMeta>, Set<String>>
                    groups = g
                    folderMeta = m
                    excluded = e
                    overrides = arr[3] as Map<String, DrawerCategory>
                }
                refresh()
            }
        }
    }

    /** Loads icons off the main thread so first scroll through the drawer does not stall. */
    private fun prewarmIcons(apps: List<AppInfo>) {
        prewarmJob?.cancel()
        prewarmJob = scope.launch(Dispatchers.Default) {
            for (a in apps) {
                if (!isActive) break
                runCatching { app.icons.get(a.key) }
            }
        }
    }

    private fun loadChips() {
        if (!config.frequentShortcuts) {
            if (chips.isNotEmpty()) { chips = emptyList(); refresh() }
            return
        }
        chipsJob?.cancel()
        val visiblePackages = allApps.asSequence().filter { it.key !in hidden }.map { it.packageName }.toSet()
        chipsJob = scope.launch {
            val loaded = runCatching { DrawerShortcuts.loadFrequent(launcher, config.columns, visiblePackages) }.getOrDefault(emptyList())
            if (loaded != chips) { chips = loaded; refresh() }
        }
    }

    /** User folders, then category folders (when on and not removed). Empty folders are left out. */
    private fun buildFolders(visible: List<AppInfo>): List<DrawerFolder> {
        val out = ArrayList<DrawerFolder>()
        for (g in groups) {
            if (g.kind != DrawerGroup.Kind.FOLDER) continue
            val members = g.members.toHashSet()
            val apps = visible.filter { it.key.flatten() in members }
            if (apps.isNotEmpty()) out += DrawerFolder(g.id, g.name, apps, icon = folderMeta[g.id]?.icon)
        }
        if (config.categoryFolders) {
            DrawerCategories.group(visible, { it.key.flatten() }, { it.category }, overrides, excluded).forEach { (cat, apps) ->
                val id = "cat:${cat.name}"
                val meta = folderMeta[id]
                if (meta?.hidden == true) return@forEach
                out += DrawerFolder(id, meta?.name ?: DrawerFolderActions.categoryName(launcher, cat), apps, cat, meta?.icon)
            }
        }
        return out
    }

    private fun labelOf(item: DrawerItem) = when (item) {
        is DrawerItem.App -> item.app.label
        is DrawerItem.Folder -> item.folder.name
        else -> ""
    }

    /** Rebuilds the visible list from the current data, tab, query and settings. */
    private fun refresh() {
        val visible = allApps.filter { it.key !in hidden }
        val work = visible.filter { it.isWorkProfile }
        val personal = if (config.workTab && work.isNotEmpty()) visible.filter { !it.isWorkProfile } else visible
        val userTabs = groups.filter { it.kind == DrawerGroup.Kind.TAB }
        val allFolders = buildFolders(visible)
        folderList.value = allFolders
        tabs = DrawerLogic.tabs(
            hasWorkApps = work.isNotEmpty(),
            workTabEnabled = config.workTab,
            userTabs = userTabs.map { it.id to it.name },
            appsTitle = launcher.getString(R.string.drawer_tab_apps),
            workTitle = launcher.getString(R.string.drawer_tab_work),
        )
        currentTab = currentTab.coerceIn(0, tabs.lastIndex)
        val tab = tabs[currentTab]
        val tabApps = when (tab.kind) {
            DrawerLogic.TabKind.APPS -> personal
            DrawerLogic.TabKind.WORK -> work
            DrawerLogic.TabKind.GROUP -> {
                val members = userTabs.firstOrNull { it.id == tab.groupId }?.members.orEmpty().toHashSet()
                visible.filter { it.key.flatten() in members }
            }
        }

        val headerItems = ArrayList<DrawerItem>()
        val cellItems: List<DrawerItem>
        if (query.isNotBlank()) {
            // Searching from the Apps tab looks through every visible app, including work apps.
            val pool = if (tab.kind == DrawerLogic.TabKind.APPS) visible else tabApps
            val results = matcher.filter(pool, query) { it.label }
            cellItems = results.map { DrawerItem.App(it) }
            headerItems += DrawerItem.SearchEverywhere(query.trim(), results.isEmpty())
        } else {
            if (tab.kind == DrawerLogic.TabKind.APPS) {
                if (hasDrawerCards()) headerItems += DrawerItem.Cards
                if (config.frequentShortcuts && chips.isNotEmpty()) headerItems += DrawerItem.Chips(chips)
                if (config.frequentApps) {
                    val byKey = visible.associateBy { it.key.flatten() }
                    val freq = DrawerLogic.frequentApps(app.usage.top(64), byKey, config.columns)
                    if (freq.isNotEmpty()) headerItems += DrawerItem.Frequent(freq)
                }
                if (headerItems.isNotEmpty()) headerItems += DrawerItem.Divider
            }
            val folders = if (tab.kind == DrawerLogic.TabKind.APPS) allFolders.map { DrawerItem.Folder(it) } else emptyList()
            val apps = tabApps.map { DrawerItem.App(it) }
            cellItems = when {
                folders.isEmpty() -> apps
                config.foldersFirst -> folders + apps
                else -> (folders + apps).sortedWith { a, b -> collator.compare(labelOf(a), labelOf(b)) }
            }
        }

        // Tabs
        val placement = DrawerLogic.tabBarPlacement(config.tabPlacement, tabs.size)
        tabBar.setTabs(tabs.map { it.title }, currentTab, colors)
        placeTabBar(placement)

        // Vertical / List
        adapter?.let { a ->
            // In a filtered list the "search everywhere" row goes after the results.
            val items = if (query.isNotBlank()) cellItems + headerItems else headerItems + cellItems
            a.submit(items)
            scroller?.let { fs ->
                val showScroller = config.fastScrollbar && query.isBlank()
                fs.visibility = if (showScroller) View.VISIBLE else View.GONE
                fs.index = if (showScroller) SectionIndex.build(cellItems.map(::labelOf), headerItems.size, buckets) else SectionIndex.EMPTY
            }
        }

        // Horizontal
        pagesAdapter?.let { pa ->
            header?.let { bindHeader(it, headerItems) }
            val pages = DrawerLogic.paginate(cellItems, config.rows, config.columns)
            pa.submit(pages)
            indicator?.pageCount = pages.size
        }
    }

    private fun bindHeader(h: LinearLayout, items: List<DrawerItem>) {
        h.removeAllViews()
        for (item in items) {
            val v: View = when (item) {
                is DrawerItem.Chips -> cells.newChipsRow().also { cells.bindChips(it, item.chips) }
                is DrawerItem.Frequent -> cells.newFrequentRow().also { cells.bindFrequent(it, item.apps) }
                DrawerItem.Divider -> cells.newDivider()
                DrawerItem.Cards -> cells.newCardsSlot().also { cells.bindCards(it) }
                is DrawerItem.SearchEverywhere -> cells.newSearchEverywhere().also { cells.bindSearchEverywhere(it, item) }
                else -> continue
            }
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
            h.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, lp?.height ?: WRAP_CONTENT).apply {
                if (lp != null) setMargins(lp.leftMargin, lp.topMargin, lp.rightMargin, lp.bottomMargin)
            })
        }
    }

    private fun scrollToTop() {
        recycler?.scrollToPosition(0)
        pager?.scrollToPosition(0)
        indicator?.position = 0f
    }

    private fun closeFolder() {
        folderPopup?.dismiss(animate = false)
        folderWindow?.close(animate = false)
        folderWindow = null
    }

    private fun resetPosition() {
        closeFolder()
        if (currentTab != 0) { currentTab = 0; refresh() }
        scrollToTop()
    }

    // =====================================================================================
    // Open / close
    // =====================================================================================

    private val animationsOn: Boolean get() = !config.disableAnimations

    override fun open(animate: Boolean) {
        if (isOpen) return
        isOpen = true
        handler.removeCallbacksAndMessages(null)
        pendingCloseAfterLaunch = false

        val fresh = DrawerColors.resolve(launcher, config.transparency)
        if (fresh != colors) { colors = fresh; buildPanel() } else refresh()
        loadChips()
        cards.refresh()

        root.visibility = View.VISIBLE
        if (insets == null) ViewCompat.getRootWindowInsets(container)?.let { insets = it; applyInsets() }
        ViewCompat.requestApplyInsets(root)
        applySystemBars(true)

        panel.animate().cancel()
        resetPanelTransforms()
        trackWallpaperZoom()
        if (animate && animationsOn) {
            val h = (container.height.takeIf { it > 0 } ?: launcher.resources.displayMetrics.heightPixels).toFloat()
            when (config.transition) {
                DrawerTransition.SLIDE_UP -> {
                    panel.translationY = h
                    panel.animate().translationY(0f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
                }
                DrawerTransition.ZOOM -> {
                    panel.alpha = 0f; panel.scaleX = 0.9f; panel.scaleY = 0.9f
                    panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
                }
                DrawerTransition.FADE -> {
                    panel.alpha = 0f
                    panel.animate().alpha(1f).setDuration(220).start()
                }
            }
        }

        if (config.showKeyboard && config.searchPlacement != BarPlacement.NONE) showKeyboard()
        reportWallpaperZoom()
    }

    /** How far the drawer covers home (0..1), read from the panel's current slide and fade. */
    private fun coverFraction(): Float {
        if (root.visibility != View.VISIBLE) return 0f
        val h = panel.height.toFloat()
        val slide = if (h > 0f) (1f - panel.translationY / h).coerceIn(0f, 1f) else if (isOpen) 1f else 0f
        return minOf(slide, panel.alpha.coerceIn(0f, 1f))
    }

    /** Home zooms the wallpaper out as the drawer comes in (Home → Wallpaper zoom effects). */
    private fun reportWallpaperZoom() = launcher.home.setWallpaperZoom(coverFraction())

    /** Every panel animation (open, close, snap back) reports its progress frame by frame. */
    private fun trackWallpaperZoom() {
        panel.animate().setUpdateListener { reportWallpaperZoom() }
    }

    override fun close(animate: Boolean) = closeInternal(animate, slideFromCurrent = false)

    /**
     * @param slideFromCurrent finish a finger-tracking close by sliding down from where the panel is.
     * @param quickFade used when a drag starts: get out of the way of the drag visual fast.
     */
    private fun closeInternal(animate: Boolean, slideFromCurrent: Boolean, quickFade: Boolean = false, velocity: Float = 0f) {
        if (!isOpen) return
        isOpen = false
        pendingCloseAfterLaunch = false
        hideKeyboard()
        closeFolder()
        applySystemBars(false)
        panel.animate().cancel()
        trackWallpaperZoom()
        if (!animate || !animationsOn) { finishClose(); return }
        val h = panel.height.toFloat().takeIf { it > 0f } ?: launcher.resources.displayMetrics.heightPixels.toFloat()
        val anim = panel.animate().withEndAction { finishClose() }
        when {
            quickFade -> anim.alpha(0f).setDuration(150)
            slideFromCurrent || config.transition == DrawerTransition.SLIDE_UP -> {
                val remaining = (h - panel.translationY).coerceAtLeast(0f)
                val byVelocity = if (velocity > 0f) (remaining / velocity * 1000f).toLong() else Long.MAX_VALUE
                anim.translationY(h).setDuration(minOf(260L, byVelocity).coerceAtLeast(120L)).setInterpolator(AccelerateInterpolator())
            }
            config.transition == DrawerTransition.ZOOM -> anim.alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(200).setInterpolator(AccelerateInterpolator())
            else -> anim.alpha(0f).setDuration(180)
        }
        anim.start()
    }

    private fun finishClose() {
        root.visibility = View.GONE
        reportWallpaperZoom()
        resetPanelTransforms()
        content.translationY = 0f
        if (searchField.query.isNotEmpty()) searchField.edit.setText("")
        if (!config.rememberPosition) resetPosition()
    }

    private fun resetPanelTransforms() {
        panel.translationY = 0f
        panel.alpha = 1f
        panel.scaleX = 1f
        panel.scaleY = 1f
    }

    /** Status/navigation bar icon colours that stay legible over the drawer background. */
    @Suppress("UNUSED_PARAMETER")
    private fun applySystemBars(opening: Boolean) = SystemBars.apply(launcher)

    override fun onBackPressed(): Boolean {
        folderPopup?.let { it.dismiss(animate = true); return true }
        if (searchField.query.isNotEmpty()) { searchField.edit.setText(""); return true }
        return false
    }

    override fun reloadSettings() {
        val next = DrawerConfig.read(prefs)
        // Theme changes (palette, mode, wallpaper, Style colours) rebuild too, not only settings.
        val fresh = DrawerColors.resolve(launcher, next.transparency)
        // Switching category folders back on brings back any that were removed from the drawer.
        if (next.categoryFolders && !config.categoryFolders) groupStore.showHiddenCategories()
        val iconStyle = FolderIconStyle.from(launcher)
        if (next == config && fresh == colors) {
            // Bar settings aren't part of DrawerConfig; restyle just the field when they change.
            if (SearchBarStyler.styleFor(prefs, SearchBarStyler.Bar.DRAWER) != lastBarStyle) styleSearchField()
            // Folder icon appearance (Settings → Folders) only needs the cells rebound.
            if (iconStyle != folderIconStyle) { folderIconStyle = iconStyle; refresh() }
            return
        }
        folderIconStyle = iconStyle
        config = next
        colors = fresh
        buildPanel()
        if (isOpen) { loadChips(); applySystemBars(true) }
    }

    // =====================================================================================
    // Keyboard
    // =====================================================================================

    private fun showKeyboard() {
        val edit = searchField.edit
        edit.requestFocus()
        edit.post {
            if (!isOpen) return@post
            val imm = launcher.getSystemService(InputMethodManager::class.java)
            if (imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT) != true) {
                WindowCompat.getInsetsController(launcher.window, edit).show(WindowInsetsCompat.Type.ime())
            }
        }
    }

    private fun hideKeyboard() {
        val edit = searchField.edit
        if (edit.hasFocus()) {
            launcher.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(edit.windowToken, 0)
            panel.requestFocus()
        }
    }

    // =====================================================================================
    // Cell callbacks
    // =====================================================================================

    override fun onAppClick(app: AppInfo, view: View) {
        if (AppActions.launch(launcher, app.key, view)) afterLaunch()
    }

    override fun onAppLongClick(app: AppInfo, anchor: View, visual: View): Boolean {
        anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        iconTouch.arm(anchor, app, visual)
        launcher.popup.showForApp(app, anchor, Surface.DRAWER)
        return true
    }

    /** Drawer folders open in the shared folder window (same window and styling as desktop folders). */
    override fun onFolderClick(folder: DrawerFolder, view: View) {
        hideKeyboard()
        val source = DrawerFolderSource(launcher, folder.id, this)
        folderWindow = (launcher.folders as FolderControllerImpl).openSource(source, view)
    }

    override fun onFolderLongClick(folder: DrawerFolder, view: View): Boolean {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        hideKeyboard()
        launcher.popup.dismiss()
        folderPopup?.dismiss(animate = false)
        folderPopup = DrawerFolderActions.showPopup(launcher, folder, view) { folderPopup = null }
        return true
    }

    override fun launchFromFolder(app: AppInfo, view: View) = onAppClick(app, view)

    override fun dragFromFolder(app: AppInfo, view: View, rawX: Float, rawY: Float) = startDrag(app, view, view, rawX, rawY)

    override fun onChipClick(chip: ShortcutChip, view: View) {
        if (DrawerShortcuts.launch(launcher, chip, view)) afterLaunch()
    }

    override fun onSearchEverywhere() = openSearchWindow(searchField.query)

    /** Drawer search bar → Search interface: the OpenLauncher window, or the Google app. */
    private fun openSearchWindow(q: String) {
        SearchBarStyler.handOff(launcher, searchField, SearchBarStyler.Bar.DRAWER, q.trim())
        closeInternal(animate = false, slideFromCurrent = false)
    }

    /** Style → Drawer search bar and Settings → Search bars → Drawer (radius, colours, logo, right-hand icon). */
    private fun styleSearchField() {
        val st = SearchBarStyler.styleFor(prefs, SearchBarStyler.Bar.DRAWER)
        lastBarStyle = st
        searchField.applyColors(colors, st)
        SearchBarStyler.applyRightIcon(searchField.rightIcon, searchField, launcher, st.rightIcon, searchField.edit.currentTextColor) {
            searchField.rightIconIsGlyph = it
        }
    }

    private var lastBarStyle: SearchBarStyler.BarStyle? = null

    /**
     * After a launch the drawer closes (Automatically close) or resets to the top (unless
     * Remember position) once the launched app covers the launcher, so nothing jumps visibly.
     */
    private fun afterLaunch() {
        if (config.autoClose) {
            pendingCloseAfterLaunch = true
            // Fallback when the launched activity is translucent and the launcher never stops.
            handler.postDelayed({ if (pendingCloseAfterLaunch) close(false) }, 1500)
        } else if (!config.rememberPosition) {
            pendingResetAfterLaunch = true
        }
    }

    private fun onLauncherStopped() {
        if (pendingCloseAfterLaunch) close(false)
        if (pendingResetAfterLaunch) {
            pendingResetAfterLaunch = false
            if (searchField.query.isNotEmpty()) searchField.edit.setText("")
            resetPosition()
        }
    }

    // =====================================================================================
    // Long-press → drag
    // =====================================================================================

    /**
     * Watches icon touches without consuming them: once an icon has been long-pressed (popup
     * shown), moving past the touch slop turns the gesture into a drag owned by the home package.
     */
    private inner class IconTouch : View.OnTouchListener {
        private var armedView: View? = null
        private var armedApp: AppInfo? = null
        private var armedVisual: View? = null
        private var lastRawX = 0f
        private var lastRawY = 0f
        private var startX = 0f
        private var startY = 0f

        fun arm(view: View, app: AppInfo, visual: View) {
            armedView = view
            armedApp = app
            armedVisual = visual
            startX = lastRawX
            startY = lastRawY
            // Keep the list and the drawer's close gesture from stealing the rest of the gesture.
            view.parent?.requestDisallowInterceptTouchEvent(true)
        }

        @SuppressLint("ClickableViewAccessibility") // observes only; clicks still go through performClick
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            lastRawX = e.rawX
            lastRawY = e.rawY
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> disarm()
                MotionEvent.ACTION_MOVE -> if (armedView === v && hypot(e.rawX - startX, e.rawY - startY) > dragSlop) {
                    val app = armedApp ?: return false
                    val visual = armedVisual ?: v
                    disarm()
                    startDrag(app, v, visual, e.rawX, e.rawY)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> disarm()
            }
            return false
        }

        private fun disarm() {
            armedView = null
            armedApp = null
            armedVisual = null
        }
    }

    private fun startDrag(app: AppInfo, touched: View, visual: View, rawX: Float, rawY: Float) {
        launcher.drag.startDrag(DragPayload.App(app), visual, rawX, rawY, Surface.DRAWER)
        launcher.popup.dismiss()
        touched.isPressed = false
        touched.cancelLongPress()
        closeInternal(animate = true, slideFromCurrent = false, quickFade = true)
    }

    // =====================================================================================
    // Root gestures: finger-tracking close and pull to search
    // =====================================================================================

    override fun isGestureEnabled() = isOpen && !launcher.folders.isOpen && folderPopup == null

    override fun canScrollUp(): Boolean = recycler?.canScrollVertically(-1) ?: false

    override fun canScrollDown(): Boolean = recycler?.canScrollVertically(1) ?: false

    override fun pullToSearchEnabled() = config.pullToSearch

    override fun onCloseDragStart() {
        panel.animate().cancel()
        resetPanelTransforms()
        hideKeyboard()
        recycler?.stopScroll()
    }

    override fun onCloseDrag(distance: Float) {
        panel.translationY = distance
        reportWallpaperZoom()
    }

    override fun onCloseDragEnd(distance: Float, velocityY: Float) {
        val h = panel.height.toFloat()
        if (DrawerLogic.shouldClose(distance, h, velocityY, flingVelocity)) {
            closeInternal(animate = true, slideFromCurrent = true, velocity = velocityY)
        } else {
            trackWallpaperZoom()
            panel.animate().translationY(0f).setDuration(if (animationsOn) 200 else 0).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    override fun onPull(distance: Float) {
        content.translationY = -DrawerLogic.rubberBand(distance, dp(120).toFloat())
    }

    override fun onPullEnd(distance: Float, velocityY: Float) {
        content.animate().translationY(0f).setDuration(if (animationsOn) 180 else 0).start()
        val trigger = distance > dp(96) || (velocityY < -flingVelocity && distance > dp(40))
        if (trigger && isOpen) openSearchWindow("")
    }
}
