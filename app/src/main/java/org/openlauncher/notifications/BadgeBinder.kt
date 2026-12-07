package org.openlauncher.notifications

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.util.LruCache
import android.view.View
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.BadgeStyle
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.ui.IconView
import java.util.concurrent.ConcurrentHashMap

/**
 * The API home, drawer, folders and search use to show notification badges. Everything here
 * honours Settings → Notification badges: with badges off, counts are 0 and drawables null.
 *
 * Easiest use: [bind] an [IconView] once (on creation or when recycled) and it keeps its badge
 * current while attached. For custom drawing, call [badgeFor] and re-query when [changes] emits.
 */
object BadgeBinder {

    private val _changes = MutableStateFlow(0)
    /**
     * Bumps whenever any badge may have changed: notifications posted/removed, badge settings,
     * icon style (badge colours follow icons). Collect it and re-query [badgeFor]/[countFor].
     */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private val users = ConcurrentHashMap<Long, UserHandle>()
    private val colors = ConcurrentHashMap<PackageUserKey, Int>()
    private val smallIcons = LruCache<String, Drawable>(32)
    private const val NO_COLOR = 0

    internal fun bump() {
        _changes.value++
    }

    internal fun clearColorCache() {
        colors.clear()
    }

    fun isEnabled(context: Context): Boolean = context.app.prefs[Prefs.BADGES_ENABLED]

    // ---- Counts ----

    fun countFor(context: Context, packageName: String, user: UserHandle): Int =
        if (isEnabled(context)) NotificationStore.countFor(packageName, user) else 0

    fun countFor(context: Context, key: AppKey): Int =
        userFor(context, key)?.let { countFor(context, key.component.packageName, it) } ?: 0

    /** Sum over a folder's apps and shortcuts, each app counted once. */
    fun countForFolder(context: Context, contents: List<LayoutItem>): Int {
        if (!isEnabled(context)) return 0
        return BadgeRules.rollUp(keysOf(context, contents)) { NotificationStore.countFor(it.packageName, it.user) }
    }

    /** Drawer-button roll-up: every launchable app's count (system-only packages excluded). */
    fun countForAll(context: Context): Int {
        if (!isEnabled(context)) return 0
        val launchable = context.app.apps.apps.value.mapTo(HashSet()) { PackageUserKey(it.packageName, it.user) }
        val badged = NotificationStore.snapshot.value.badges
        return BadgeRules.rollUp(badged.keys.filter { it in launchable }) { badged[it]?.count ?: 0 }
    }

    /** Badge info for one app while badges are on; emits null when off or nothing is pending. */
    fun observe(context: Context, packageName: String, user: UserHandle): Flow<BadgeInfo?> {
        val key = PackageUserKey(packageName, user)
        return combine(NotificationStore.snapshot, _changes) { snap, _ -> if (isEnabled(context)) snap.badges[key] else null }
            .distinctUntilChanged()
    }

    // ---- Drawables ----

    /** Badge for an app icon of [iconSizePx], or null when badges are off or it has no notifications. */
    fun badgeFor(context: Context, packageName: String, user: UserHandle, iconSizePx: Int, appKey: AppKey? = null): Drawable? {
        if (!isEnabled(context)) return null
        val info = NotificationStore.badgeInfo(packageName, user) ?: return null
        return drawable(context, info.count, info.latest, PackageUserKey(packageName, user), appKey, iconSizePx)
    }

    fun badgeFor(context: Context, key: AppKey, iconSizePx: Int): Drawable? {
        val user = userFor(context, key) ?: return null
        return badgeFor(context, key.component.packageName, user, iconSizePx, key)
    }

    /** Badge for any layout item: apps, pinned shortcuts (their app's badge) and folders (roll-up). */
    fun badgeForItem(context: Context, item: LayoutItem, iconSizePx: Int): Drawable? = when (item.type) {
        ItemType.FOLDER -> badgeForFolder(context, context.app.layout.folderContents(item.id), iconSizePx)
        ItemType.APP, ItemType.DEEP_SHORTCUT -> item.appKey?.let { badgeFor(context, it, iconSizePx) }
        else -> null
    }

    /** Folder roll-up badge: Dynamic shows the newest notification among the contents. */
    fun badgeForFolder(context: Context, contents: List<LayoutItem>, iconSizePx: Int): Drawable? {
        if (!isEnabled(context)) return null
        val keys = keysOf(context, contents)
        return rollUpDrawable(context, keys, iconSizePx)
    }

    /** Drawer-button roll-up badge over every launchable app. */
    fun badgeForAll(context: Context, iconSizePx: Int): Drawable? {
        if (!isEnabled(context)) return null
        val launchable = context.app.apps.apps.value.mapTo(HashSet()) { PackageUserKey(it.packageName, it.user) }
        return rollUpDrawable(context, NotificationStore.snapshot.value.badges.keys.filter { it in launchable }, iconSizePx)
    }

    private fun rollUpDrawable(context: Context, keys: Collection<PackageUserKey>, iconSizePx: Int): Drawable? {
        val badges = NotificationStore.snapshot.value.badges
        val infos = keys.distinct().mapNotNull { badges[it] }
        if (infos.isEmpty()) return null
        val newest = infos.maxBy { it.latest.postTime }
        val total = infos.sumOf { it.count }
        val key = newest.latest.appKey
        // Roll-ups tint with the accent, not one member's colour, unless Dynamic shows a member.
        return if (context.app.prefs[Prefs.BADGES_STYLE] == BadgeStyle.DYNAMIC) {
            drawable(context, total, newest.latest, key, null, iconSizePx)
        } else {
            BadgeDrawables.create(context.app.prefs[Prefs.BADGES_STYLE], context.app.prefs[Prefs.BADGES_SIZE], iconSizePx, total, accent(context))
        }
    }

    private fun drawable(context: Context, count: Int, latest: NotificationEntry, key: PackageUserKey, appKey: AppKey?, iconSizePx: Int): Drawable {
        val p = context.app.prefs
        val style = p[Prefs.BADGES_STYLE]
        val size = p[Prefs.BADGES_SIZE]
        val appColor = dominantColor(context, key, appKey)
        return when (style) {
            BadgeStyle.DYNAMIC -> {
                val tint = latest.color.takeIf { it != 0 }?.let { it or (0xFF shl 24) } ?: appColor
                BadgeDrawables.create(style, size, iconSizePx, count, tint, latest.avatar, smallIcon(context, latest))
            }
            else -> BadgeDrawables.create(style, size, iconSizePx, count, appColor)
        }
    }

    private fun smallIcon(context: Context, e: NotificationEntry): Drawable? {
        if (e.avatar != null) return null
        val cacheKey = "${e.key}@${e.postTime}"
        smallIcons.get(cacheKey)?.let { return it.constantState?.newDrawable()?.mutate() ?: it }
        val d = runCatching { e.smallIcon?.loadDrawable(context) }.getOrNull() ?: return null
        smallIcons.put(cacheKey, d)
        return d.constantState?.newDrawable()?.mutate() ?: d
    }

    /** The app icon's dominant colour (cached), else the theme accent. */
    fun dominantColor(context: Context, key: PackageUserKey, appKey: AppKey? = null): Int {
        colors[key]?.let { return if (it == NO_COLOR) accent(context) else it }
        val app = context.app
        val ak = appKey ?: app.apps.findByPackage(key.packageName).firstOrNull { it.user == key.user }?.key
        val color = ak?.let { k ->
            runCatching {
                val bmp = app.icons.get(k).toBitmap(24, 24)
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                BadgeColors.dominant(px)
            }.getOrNull()
        }
        colors[key] = color ?: NO_COLOR
        return color ?: accent(context)
    }

    /** Launcher-wide accent (Style → Palette and Mode) for badges without an icon colour. */
    fun accent(context: Context): Int = org.openlauncher.theme.LauncherTheme.get(context).current().scheme.primary

    // ---- View binding ----

    private sealed class Target {
        data class App(val packageName: String, val user: UserHandle, val appKey: AppKey?) : Target()
        data class Item(val item: LayoutItem) : Target()
        data object All : Target()
    }

    private class Binding(var target: Target) : View.OnAttachStateChangeListener {
        var job: Job? = null
        override fun onViewAttachedToWindow(v: View) {
            job?.cancel()
            val view = v as IconView
            val ctx = view.context
            job = CoroutineScope(Dispatchers.Main).launch {
                val layoutFlow = ctx.app.layout.items.map { list ->
                    val t = target
                    if (t is Target.Item && t.item.type == ItemType.FOLDER) list.filter { it.container == t.item.id } else null
                }.distinctUntilChanged()
                combine(_changes, NotificationStore.snapshot, layoutFlow) { _, _, _ -> }.collect { refresh(view) }
            }
        }
        override fun onViewDetachedFromWindow(v: View) {
            job?.cancel(); job = null
        }
        fun refresh(view: IconView) {
            val ctx = view.context
            val s = view.iconSizePx
            view.badge = when (val t = target) {
                is Target.App -> badgeFor(ctx, t.packageName, t.user, s, t.appKey)
                is Target.Item -> badgeForItem(ctx, t.item, s)
                Target.All -> badgeForAll(ctx, s)
            }
        }
    }

    private fun bindTarget(view: IconView, target: Target) {
        val existing = view.getTag(R.id.notifications_badge_binding) as? Binding
        val b = existing ?: Binding(target).also {
            view.setTag(R.id.notifications_badge_binding, it)
            view.addOnAttachStateChangeListener(it)
            if (view.isAttachedToWindow) it.onViewAttachedToWindow(view)
        }
        val folderChanged = existing != null && (existing.target as? Target.Item)?.item?.id != (target as? Target.Item)?.item?.id
        b.target = target
        if (folderChanged && view.isAttachedToWindow) b.onViewAttachedToWindow(view)
        b.refresh(view)
    }

    /** Keeps [view]'s badge in sync with an app's notifications while it is attached. Call again on rebind. */
    fun bind(view: IconView, packageName: String, user: UserHandle, appKey: AppKey? = null) =
        bindTarget(view, Target.App(packageName, user, appKey))

    /** As [bind] for a drawer/search [AppKey]. */
    fun bind(view: IconView, key: AppKey) {
        val user = userFor(view.context, key)
        if (user == null) { unbind(view); return }
        bind(view, key.component.packageName, user, key)
    }

    /** As [bind] for a desktop/dock/folder layout item (apps, pinned shortcuts, folder roll-ups). */
    fun bind(view: IconView, item: LayoutItem) = bindTarget(view, Target.Item(item))

    /** As [bind] for the drawer button: roll-up of all apps. */
    fun bindAll(view: IconView) = bindTarget(view, Target.All)

    /** Stops updating [view] and clears its badge. */
    fun unbind(view: IconView) {
        (view.getTag(R.id.notifications_badge_binding) as? Binding)?.let {
            it.onViewDetachedFromWindow(view)
            view.removeOnAttachStateChangeListener(it)
        }
        view.setTag(R.id.notifications_badge_binding, null)
        view.badge = null
    }

    // ---- Helpers ----

    private fun userFor(context: Context, key: AppKey): UserHandle? =
        users[key.userSerial] ?: context.app.apps.userFor(key.userSerial)?.also { users[key.userSerial] = it }

    private fun keysOf(context: Context, contents: List<LayoutItem>): List<PackageUserKey> =
        contents.mapNotNull { item ->
            if (item.type != ItemType.APP && item.type != ItemType.DEEP_SHORTCUT) return@mapNotNull null
            val k = item.appKey ?: return@mapNotNull null
            userFor(context, k)?.let { PackageUserKey(k.component.packageName, it) }
        }
}
