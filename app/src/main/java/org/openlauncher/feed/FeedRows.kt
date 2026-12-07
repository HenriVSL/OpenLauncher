package org.openlauncher.feed

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.view.View
import org.openlauncher.app
import org.openlauncher.drawer.DrawerLogic
import org.openlauncher.model.AppInfo
import org.openlauncher.model.AppKey
import org.openlauncher.util.AppActions

/** A suggested shortcut resolved from a "sc:<pkg>/<id>" usage key. */
class FeedShortcut(val info: ShortcutInfo, val label: CharSequence, val icon: Drawable?, val usageKey: String)

/**
 * The feed's top rows from local usage counts (UsageStore), no AI ranking: frequently used apps
 * and suggested shortcuts.
 */
object FeedRows {

    fun frequentApps(context: Context, limit: Int): List<AppInfo> {
        val app = context.app
        val hidden = app.hiddenApps.hidden.value
        val byKey = app.apps.apps.value.associateBy { it.key }
        val ranked = app.usage.top(limit * 3) { FeedLogic.isAppKey(it) }
        return FeedLogic.pickResolvable(ranked, limit) { k ->
            AppKey.unflatten(k)?.let { key -> byKey[key]?.takeIf { key !in hidden } }
        }
    }

    /** Blocking (binder calls): run off the main thread. Empty unless OpenLauncher is the default launcher. */
    fun suggestedShortcuts(context: Context, limit: Int): List<FeedShortcut> {
        if (limit <= 0) return emptyList()
        val la = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val ok = try { la.hasShortcutHostPermission() } catch (e: Exception) { false }
        if (!ok) return emptyList()
        val app = context.app
        val visible = app.apps.apps.value.filter { it.key !in app.hiddenApps.hidden.value }.mapTo(HashSet()) { it.packageName }
        val density = context.resources.displayMetrics.densityDpi
        val profiles = try { la.profiles } catch (e: Exception) { emptyList() }
        val ranked = app.usage.top(limit * 3) { FeedLogic.isShortcutKey(it) }
        return FeedLogic.pickResolvable(ranked, limit) { key ->
            val (pkg, id) = DrawerLogic.parseShortcutKey(key) ?: return@pickResolvable null
            if (pkg !in visible) return@pickResolvable null
            val q = LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setShortcutIds(listOf(id))
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                )
            val info = profiles.firstNotNullOfOrNull { user ->
                try {
                    la.getShortcuts(q, user)?.firstOrNull { it.isEnabled }
                } catch (e: SecurityException) {
                    null
                } catch (e: IllegalStateException) {
                    null // profile locked
                }
            } ?: return@pickResolvable null
            val label = info.shortLabel ?: info.longLabel ?: return@pickResolvable null
            val icon = try { la.getShortcutIconDrawable(info, density) } catch (e: Exception) { null }
            FeedShortcut(info, label, icon, key)
        }
    }

    fun launch(context: Context, s: FeedShortcut, source: View?): Boolean = try {
        context.getSystemService(LauncherApps::class.java).startShortcut(s.info, source?.let { AppActions.boundsOf(it) }, AppActions.launchOptions(context, source)?.toBundle())
        context.app.usage.recordLaunch(s.usageKey)
        true
    } catch (e: Exception) {
        false
    }
}
