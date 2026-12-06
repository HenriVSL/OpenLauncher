package org.openlauncher.widgets

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.openlauncher.app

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
