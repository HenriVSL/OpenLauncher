package org.openlauncher.popup

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.UserHandle
import android.view.View
import org.openlauncher.app
import org.openlauncher.util.AppActions

/** App shortcuts (LauncherApps) and per-app widget lookups for popups. */
object Shortcuts {
    const val MAX_IN_POPUP = 5

    /**
     * Manifest and dynamic shortcuts for [packageName] (pinned-only ones are not offered again),
     * manifest first, each group by rank. Empty when we aren't the default launcher: LauncherApps
     * then throws SecurityException, which means "no shortcuts" here.
     */
    fun forApp(context: Context, packageName: String, activity: android.content.ComponentName?, user: UserHandle): List<ShortcutInfo> {
        val la = context.getSystemService(LauncherApps::class.java)
        val q = LauncherApps.ShortcutQuery().setPackage(packageName).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
        )
        if (activity != null) q.setActivity(activity)
        val all = try {
            la.getShortcuts(q, user).orEmpty()
        } catch (e: SecurityException) {
            emptyList()
        } catch (e: IllegalStateException) {
            emptyList() // user locked
        }
        return all.filter { it.isEnabled && (it.isDeclaredInManifest || it.isDynamic) }
            .sortedWith(compareBy<ShortcutInfo> { if (it.isDeclaredInManifest) 0 else 1 }.thenBy { it.rank })
            .take(MAX_IN_POPUP)
    }

    fun start(context: Context, info: ShortcutInfo, source: View?) {
        val la = context.getSystemService(LauncherApps::class.java)
        try {
            la.startShortcut(info, source?.let { AppActions.boundsOf(it) }, null)
            context.app.usage.recordLaunch(usageKey(info.`package`, info.id))
        } catch (e: Exception) {
            android.widget.Toast.makeText(context, org.openlauncher.R.string.popup_cant_open, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun usageKey(pkg: String, id: String) = org.openlauncher.drawer.DrawerLogic.shortcutUsageKey(pkg, id)

    fun icon(context: Context, info: ShortcutInfo) =
        runCatching { context.getSystemService(LauncherApps::class.java).getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi) }.getOrNull()

    fun widgetsFor(context: Context, packageName: String, user: UserHandle): List<AppWidgetProviderInfo> =
        runCatching { AppWidgetManager.getInstance(context).getInstalledProvidersForPackage(packageName, user) }.getOrNull().orEmpty()

    /**
     * Grid span of a widget from its minimum size in dp, using the platform's historical cell rule
     * (n cells = 70n − 30 dp). [targetCells] from API 31 providers wins when set.
     */
    fun spanFor(minDp: Int, targetCells: Int = 0): Int =
        if (targetCells > 0) targetCells else maxOf(1, (minDp + 30 + 69) / 70)
}
