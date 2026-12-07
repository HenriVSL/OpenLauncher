package org.openlauncher.home

import org.openlauncher.actions.LauncherAction
import org.openlauncher.notifications.BadgeBinder
import org.openlauncher.widgets.InternalActionUri
import android.annotation.SuppressLint
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import org.openlauncher.Launcher
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.model.AppInfo
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.ui.IconView

/**
 * Turns layout items into views on the desktop pages and dock. Binding is incremental: views
 * are kept while an item's content is unchanged and only moved when its position changes, so
 * widgets are not recreated on every layout edit.
 */
class HomeBinder(private val launcher: Launcher, private val home: HomeView, private val itemHandler: Handler) {

    interface Handler {
        fun onItemClick(item: LayoutItem, view: View)
        fun onItemLongClick(item: LayoutItem, view: View, surface: Surface)
        /** Raw coordinates of the last DOWN on an item, for starting drags. */
        fun onItemTouchDown(item: LayoutItem, view: View, ev: MotionEvent)
    }

    private class Bound(val item: LayoutItem, val signature: Any, val view: View)

    private val bound = HashMap<Long, Bound>()
    private lateinit var config: HomeConfig
    private val launcherApps = launcher.getSystemService(LauncherApps::class.java)
    private val shortcutCache = HashMap<String, ShortcutInfo?>()

    fun viewFor(id: Long): View? = bound[id]?.view
    fun itemFor(id: Long): LayoutItem? = bound[id]?.item
    val boundItems: Collection<LayoutItem> get() = bound.values.map { it.item }

    fun setConfig(c: HomeConfig) {
        config = c
    }

    /** Drops every view; the next [bind] recreates them (after a settings change). */
    fun clear() {
        for (b in bound.values) (b.view.parent as? ViewGroup)?.removeView(b.view)
        bound.clear()
        shortcutCache.clear()
    }

    /** Drops icon and folder views (not widgets) so the next [bind] reloads their icons. */
    fun invalidateIcons() {
        val ids = bound.filterValues { isIcon(it.item) }.keys.toList()
        for (id in ids) bound.remove(id)?.let { (it.view.parent as? ViewGroup)?.removeView(it.view) }
        shortcutCache.clear()
    }

    fun bind(items: List<LayoutItem>, apps: List<AppInfo>) {
        val labels = HashMap<org.openlauncher.model.AppKey, String>(apps.size)
        for (a in apps) labels[a.key] = a.label
        val visible = items.filter { it.container == Container.DESKTOP || it.container == Container.DOCK }
        val keep = HashSet<Long>()
        for (item in visible) {
            val parent = parentFor(item) ?: continue
            keep += item.id
            val sig = signature(item, items, labels)
            val old = bound[item.id]
            if (old != null && old.signature == sig) {
                if (old.item != item) {
                    reposition(old.view, item, parent)
                    old.view.tag = item
                    bound[item.id] = Bound(item, sig, old.view)
                }
                continue
            }
            old?.let { (it.view.parent as? ViewGroup)?.removeView(it.view) }
            val v = create(item, labels) ?: continue
            v.tag = item
            parent.addView(v, lpFor(item))
            bound[item.id] = Bound(item, sig, v)
        }
        val gone = bound.keys - keep
        for (id in gone) {
            bound.remove(id)?.let { (it.view.parent as? ViewGroup)?.removeView(it.view) }
        }
    }

    private fun parentFor(item: LayoutItem): CellLayout? = when (item.container) {
        Container.DESKTOP -> home.workspace.pageAt(item.screen)
        Container.DOCK -> if (item.cellX < config.dockIcons) home.dock.getChildAt(item.screen) as? CellLayout else null
        else -> null
    }

    private fun isIcon(item: LayoutItem) = item.type != ItemType.WIDGET && item.type != ItemType.SEARCH_WIDGET

    private fun lpFor(item: LayoutItem): CellLayout.LayoutParams {
        val dock = item.container == Container.DOCK
        val rect = if (dock) GridRect(item.cellX * 2, 0, 1, 1) else Placement.rectOf(item)
        val pct = if (dock) config.effectiveDockIconSize else config.iconSize
        return CellLayout.LayoutParams(rect, isIcon(item) || dock, pct)
    }

    private fun reposition(v: View, item: LayoutItem, parent: CellLayout) {
        val lp = lpFor(item)
        if (v.parent !== parent) {
            (v.parent as? ViewGroup)?.removeView(v)
            parent.addView(v, lp)
        } else {
            v.layoutParams = lp
            parent.fitIcon(v)
        }
    }

    /** What, besides position, decides an item's view; a change recreates the view. */
    private fun signature(item: LayoutItem, all: List<LayoutItem>, labels: Map<org.openlauncher.model.AppKey, String>): Any {
        val base = item.copy(screen = 0, cellX = 0, cellY = 0, subX = 0, subY = 0, spanX = 1, spanY = 1, container = if (item.container == Container.DOCK) 1 else 0)
        return when (item.type) {
            ItemType.FOLDER -> base to all.filter { it.container == item.id }
            ItemType.APP, ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT -> base to item.appKey?.let { labels[it] }
            else -> base
        }
    }

    private fun create(item: LayoutItem, labels: Map<org.openlauncher.model.AppKey, String>): View? {
        val surface = if (item.container == Container.DOCK) Surface.DOCK else Surface.DESKTOP
        val v: View = when (item.type) {
            ItemType.APP, ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT -> createIcon(item, labels)
            ItemType.FOLDER -> launcher.folders.createFolderIcon(item).also { fv ->
                (fv as? IconView)?.let { styleIcon(it, item) }
            }
            ItemType.WIDGET, ItemType.SEARCH_WIDGET -> {
                if (item.container == Container.DOCK) return null
                WidgetFrame(launcher, config.widgetRadius).apply {
                    val hosted = launcher.widgets.createWidgetView(item)
                    (hosted.parent as? ViewGroup)?.removeView(hosted)
                    addView(hosted, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    onDown = { ev ->
                        home.touchedSomething = true
                        // Only widgets that scroll (lists, stacks) keep vertical drags; on a clock
                        // or weather widget, swipe up/down still run the home gestures.
                        home.touchedWidget = scrollsVertically(this, ev.x, ev.y)
                        itemHandler.onItemTouchDown(tag as LayoutItem, this, ev)
                    }
                }
            }
        }
        if (v !is WidgetFrame) {
            v.setOnClickListener { itemHandler.onItemClick(it.tag as LayoutItem, it) }
            attachTouch(v)
        }
        v.isLongClickable = true
        v.setOnLongClickListener { itemHandler.onItemLongClick(it.tag as LayoutItem, it, surface); true }
        return v
    }

    /** Whether (x, y) in [v]'s coordinates lands on something that scrolls vertically. */
    private fun scrollsVertically(v: View, x: Float, y: Float): Boolean {
        if (v is android.widget.AdapterView<*> || v.canScrollVertically(1) || v.canScrollVertically(-1)) return true
        if (v !is ViewGroup) return false
        for (i in v.childCount - 1 downTo 0) {
            val c = v.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            val cx = x + v.scrollX - c.left
            val cy = y + v.scrollY - c.top
            if (cx >= 0 && cy >= 0 && cx < c.width && cy < c.height && scrollsVertically(c, cx, cy)) return true
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouch(v: View) {
        v.setOnTouchListener { view, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                val item = view.tag as LayoutItem
                home.touchedItem = item
                itemHandler.onItemTouchDown(item, view, ev)
            }
            false
        }
    }

    private fun styleIcon(iv: IconView, item: LayoutItem) {
        val dock = item.container == Container.DOCK
        org.openlauncher.theme.ThemeViews.desktopLabel(iv, org.openlauncher.theme.LauncherTheme.get(launcher).colors(org.openlauncher.theme.ThemeSurface.HOME))
        iv.iconScalePercent = if (dock) config.effectiveDockIconSize else config.iconSize
        iv.showLabel = (if (dock) config.dockLabels else config.labels) && item.title != ""
    }

    private fun createIcon(item: LayoutItem, labels: Map<org.openlauncher.model.AppKey, String>): IconView {
        val iv = IconView(launcher)
        styleIcon(iv, item)
        // IconCache renders shortcut icons in the current icon shape too.
        val icon: Drawable = launcher.app.icons.getForItem(item)
        var label: CharSequence = item.title?.takeIf { it.isNotEmpty() } ?: item.appKey?.let { labels[it] } ?: ""
        if (item.type == ItemType.DEEP_SHORTCUT && item.title == null) {
            shortcutFor(item)?.let { si -> label = si.shortLabel ?: label }
        }
        iv.bind(icon, label)
        bindBadge(iv, item)
        return iv
    }

    /** Notification badges: the app's own badge, or the all-apps roll-up on a drawer button. */
    private fun bindBadge(iv: IconView, item: LayoutItem) {
        when {
            item.type == ItemType.APP || item.type == ItemType.DEEP_SHORTCUT -> BadgeBinder.bind(iv, item)
            InternalActionUri.parse(item.intentUri).let { it == LauncherAction.APP_DRAWER.id || it == LauncherAction.ICON.id } -> BadgeBinder.bindAll(iv)
        }
    }

    /** The pinned shortcut behind a DEEP_SHORTCUT item, when the launcher may query it. */
    fun shortcutFor(item: LayoutItem): ShortcutInfo? {
        val key = item.appKey ?: return null
        val id = item.intentUri ?: return null
        val cacheKey = "${key.flatten()}/$id"
        if (shortcutCache.containsKey(cacheKey)) return shortcutCache[cacheKey]
        val si = runCatching {
            if (!launcherApps.hasShortcutHostPermission()) return@runCatching null
            val user = launcher.app.apps.userFor(key.userSerial) ?: return@runCatching null
            val q = LauncherApps.ShortcutQuery()
                .setPackage(key.component.packageName)
                .setShortcutIds(listOf(id))
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                )
            launcherApps.getShortcuts(q, user)?.firstOrNull()
        }.getOrNull()
        shortcutCache[cacheKey] = si
        return si
    }
}
