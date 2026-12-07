package org.openlauncher.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.os.Build
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.openlauncher.app
import org.openlauncher.model.LayoutItem

/** Widget-id remapping after a device restore. */
object WidgetRestore {
    /**
     * Rewrites the appWidgetId of every WIDGET layout item found in [oldToNew]. Call on the main
     * thread (LayoutRepository writes are synchronous and UI observes its flow).
     */
    fun remapWidgetIds(context: Context, oldToNew: Map<Int, Int>) {
        if (oldToNew.isEmpty()) return
        val layout = context.app.layout
        layout.load()
        layout.updateAll(WidgetIdRemapper.remap(layout.items.value, oldToNew))
    }

    /** [items] ready to store, and how many widgets fell back to the "tap to set up" placeholder. */
    class Rebound(val items: List<LayoutItem>, val needSetup: Int)

    /**
     * For Restore backup (our own archive): widget ids in a backup are only valid on the device and
     * install that made it. Ids still bound to the same provider under our host are kept; every
     * other widget gets a fresh id bound with bindAppWidgetIdIfAllowed. When binding isn't allowed
     * (no "Always allow" yet) or the provider is gone, the item keeps its place with id -1, which
     * home shows as "Widget unavailable — tap to set up" (tap runs the bind-permission flow).
     * Ids of [previous] (the layout being replaced) that are no longer used are released.
     * Main thread.
     */
    fun rebindRestored(context: Context, items: List<LayoutItem>, previous: List<LayoutItem>): Rebound {
        val app = context.app
        val host = LauncherWidgetHost(context)
        val awm = AppWidgetManager.getInstance(context)
        val ours = runCatching { host.appWidgetIds.toSet() }.getOrDefault(emptySet())
        val (_, rebind) = WidgetIdRemapper.planRebind(items) { item ->
            val key = item.appKey
            val info = if (item.appWidgetId in ours) runCatching { awm.getAppWidgetInfo(item.appWidgetId) }.getOrNull() else null
            info != null && (key == null || (info.provider == key.component && app.apps.serialFor(info.profile) == key.userSerial))
        }
        var needSetup = 0
        val replaced = HashMap<Long, LayoutItem>()
        for (item in rebind) {
            val key = item.appKey
            val user = key?.let { app.apps.userFor(it.userSerial) }
            val info = if (key != null && user != null) {
                runCatching { awm.getInstalledProvidersForProfile(user) }.getOrNull()?.firstOrNull { it.provider == key.component }
            } else null
            // A fresh id of a widget that must be configured would show an unconfigured widget;
            // the placeholder's tap runs bind + configure instead.
            val needsConfigure = info?.configure != null && !(Build.VERSION.SDK_INT >= 31 &&
                (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0)
            var newId = -1
            if (info != null && !needsConfigure) {
                val id = runCatching { host.allocateAppWidgetId() }.getOrDefault(-1)
                if (id >= 0) {
                    val options = GridMetrics.sizeOptions(context, item.spanX, item.spanY)
                    val bound = runCatching { awm.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, options) }.getOrDefault(false)
                    if (bound) newId = id else runCatching { host.deleteAppWidgetId(id) }
                }
            }
            if (newId < 0) needSetup++
            replaced[item.id] = item.copy(appWidgetId = newId)
        }
        val result = items.map { replaced[it.id] ?: it }
        for (id in WidgetIdRemapper.releasedIds(previous, result)) runCatching { host.deleteAppWidgetId(id) }
        return Rebound(result, needSetup)
    }
}

/**
 * Receives AppWidgetManager.ACTION_APPWIDGET_HOST_RESTORED, sent by the system after it restored
 * our widget ids from a backup with new ids.
 */
class WidgetRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AppWidgetManager.ACTION_APPWIDGET_HOST_RESTORED) return
        if (intent.getIntExtra(AppWidgetManager.EXTRA_HOST_ID, -1) != LauncherWidgetHost.HOST_ID) return
        val map = WidgetIdRemapper.pairs(
            intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_OLD_IDS),
            intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS),
        )
        if (map.isEmpty()) return
        val pending = goAsync()
        val appContext = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            try {
                WidgetRestore.remapWidgetIds(appContext, map)
            } finally {
                pending.finish()
            }
        }
    }
}
