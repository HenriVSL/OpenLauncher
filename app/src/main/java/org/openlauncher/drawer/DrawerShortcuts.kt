package org.openlauncher.drawer

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.os.Process
import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openlauncher.app
import org.openlauncher.util.AppActions

/** One frequently-used shortcut chip. */
class ShortcutChip(val info: ShortcutInfo, val label: CharSequence, val icon: Drawable?) {
    val usageKey: String get() = DrawerLogic.shortcutUsageKey(info.`package`, info.id)
    override fun equals(other: Any?) = other is ShortcutChip && other.usageKey == usageKey && other.label == label
    override fun hashCode() = usageKey.hashCode()
}

/**
 * Loads the frequently-used shortcut chips from UsageStore keys "sc:<pkg>/<id>". Shortcut usage
 * is recorded by whoever launches shortcuts (see [DrawerLogic.shortcutUsageKey]); until something
 * records one, the row stays empty.
 */
object DrawerShortcuts {

    suspend fun loadFrequent(context: Context, limit: Int, visiblePackages: Set<String>): List<ShortcutChip> =
        withContext(Dispatchers.IO) {
            val la = context.getSystemService(LauncherApps::class.java)
            val ok = runCatching { la.hasShortcutHostPermission() }.getOrDefault(false)
            if (!ok || limit <= 0) return@withContext emptyList()
            val density = context.resources.displayMetrics.densityDpi
            val keys = context.app.usage.top(limit * 3) { it.startsWith(DrawerLogic.SHORTCUT_PREFIX) }
            val out = ArrayList<ShortcutChip>()
            for (key in keys) {
                if (out.size >= limit) break
                val (pkg, id) = DrawerLogic.parseShortcutKey(key) ?: continue
                if (pkg !in visiblePackages) continue
                val q = LauncherApps.ShortcutQuery()
                    .setPackage(pkg)
                    .setShortcutIds(listOf(id))
                    .setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                    )
                val info = runCatching { la.getShortcuts(q, Process.myUserHandle()) }.getOrNull()
                    ?.firstOrNull { it.isEnabled } ?: continue
                val label = info.shortLabel ?: info.longLabel ?: continue
                val icon = runCatching { la.getShortcutIconDrawable(info, density) }.getOrNull()
                out += ShortcutChip(info, label, icon)
            }
            out
        }

    fun launch(context: Context, chip: ShortcutChip, source: View?): Boolean {
        val la = context.getSystemService(LauncherApps::class.java)
        return try {
            la.startShortcut(chip.info, source?.let { AppActions.boundsOf(it) }, source?.let { AppActions.launchOptions(it.context, it)?.toBundle() })
            context.app.usage.recordLaunch(chip.usageKey)
            true
        } catch (e: Exception) {
            false
        }
    }
}
