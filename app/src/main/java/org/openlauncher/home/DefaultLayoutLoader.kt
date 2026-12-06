package org.openlauncher.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import org.openlauncher.data.LayoutRepository
import org.openlauncher.model.AppInfo
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/**
 * Writes the first-run layout: the default handlers for common intents in the dock and a few
 * more common apps on the first page. Resolution is here; ordering and placement rules are in
 * [DefaultLayoutPlanner].
 */
class DefaultLayoutLoader(private val context: Context) {

    private val pm = context.packageManager

    fun load(repo: LayoutRepository, apps: List<AppInfo>, dockSlots: Int, columns: Int, rows: Int) {
        val me = Process.myUserHandle()
        val own = apps.filter { it.user == me && it.packageName != context.packageName }
        val dock = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
        ).map { resolve(it, own) }
        val page = listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS),
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
            Intent(Settings.ACTION_SETTINGS),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC),
        ).map { resolve(it, own) } + own.firstOrNull { it.packageName == "com.android.vending" }

        val plan = DefaultLayoutPlanner.plan(dock, page, own, dockSlots, columns, rows, maxPageApps = minOf(columns, 5))
        plan.dock.forEachIndexed { i, app ->
            repo.add(LayoutItem(type = ItemType.APP, container = Container.DOCK, cellX = i, appKey = app.key))
        }
        for ((app, cell) in plan.page) {
            repo.add(LayoutItem(type = ItemType.APP, container = Container.DESKTOP, screen = 0, cellX = cell.x, cellY = cell.y, appKey = app.key))
        }
    }

    /** The launchable app that handles [intent] by default, else the first handler. */
    private fun resolve(intent: Intent, apps: List<AppInfo>): AppInfo? {
        val packages = ArrayList<String>()
        runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()?.activityInfo?.packageName
            // "android" is the chooser: no default set.
            ?.takeIf { it != "android" }?.let { packages += it }
        runCatching { pm.queryIntentActivities(intent, 0) }.getOrNull()?.forEach { packages += it.activityInfo.packageName }
        val selector = intent.selector
        if (selector != null) {
            runCatching { pm.queryIntentActivities(selector, 0) }.getOrNull()?.forEach { packages += it.activityInfo.packageName }
        }
        for (p in packages) apps.firstOrNull { it.packageName == p }?.let { return it }
        return null
    }
}
