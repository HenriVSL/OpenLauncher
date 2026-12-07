package org.openlauncher.quickstart

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.AppInfo
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/**
 * "Start from the system launcher". Android keeps each launcher's database private to that app,
 * so the system launcher's layout can't be read (without root, which OpenLauncher doesn't use).
 * What any app *can* see is which apps handle calls, messages, the web, the camera and photos by
 * default: the apps a stock dock shows. This copies those into the dock.
 */
object SystemDock {

    /** Default handlers, in dock order, de-duplicated; at most [max]. Blocking (PackageManager). */
    fun resolve(ctx: Context, apps: List<AppInfo>, max: Int): List<AppInfo> {
        val me = Process.myUserHandle()
        val own = apps.filter { it.user == me && it.packageName != ctx.packageName }
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS),
        )
        val out = ArrayList<AppInfo>()
        for (i in intents) {
            val a = handler(ctx.packageManager, i, own) ?: continue
            if (out.none { it.packageName == a.packageName }) out += a
            if (out.size >= max) break
        }
        return out
    }

    /** The default handler of [intent], else its first launchable handler. */
    private fun handler(pm: PackageManager, intent: Intent, apps: List<AppInfo>): AppInfo? {
        val packages = ArrayList<String>()
        runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()?.activityInfo?.packageName
            ?.takeIf { it != "android" }?.let { packages += it } // "android" is the chooser: no default
        runCatching { pm.queryIntentActivities(intent, 0) }.getOrNull()?.forEach { packages += it.activityInfo.packageName }
        intent.selector?.let { s -> runCatching { pm.queryIntentActivities(s, 0) }.getOrNull()?.forEach { packages += it.activityInfo.packageName } }
        for (p in packages) apps.firstOrNull { it.packageName == p }?.let { return it }
        return null
    }

    /** Replaces the first dock page with [dock]; the desktop is untouched. Main thread. */
    fun apply(ctx: Context, dock: List<AppInfo>) {
        val layout = ctx.app.layout
        val slots = ctx.app.prefs[Prefs.DOCK_ICONS].coerceAtLeast(1)
        layout.inContainer(Container.DOCK).filter { it.screen == 0 }.forEach { layout.remove(it.id) }
        dock.take(slots).forEachIndexed { i, a ->
            layout.add(LayoutItem(type = ItemType.APP, container = Container.DOCK, screen = 0, cellX = i, appKey = a.key))
        }
    }
}
