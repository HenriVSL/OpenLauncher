package org.openlauncher.widgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import org.openlauncher.Launcher
import org.openlauncher.R

/** Starts activities for a result from whichever activity runs the flow (Launcher or PinItemActivity). */
interface ResultStarter {
    val activity: Activity
    fun startForResult(intent: Intent, onResult: (Int, Intent?) -> Unit)
    /** Registers a callback for an API that starts the activity itself; returns the request code. */
    fun allocateRequestCode(onResult: (Int, Intent?) -> Unit): Int
}

class LauncherResultStarter(private val launcher: Launcher) : ResultStarter {
    override val activity: Activity get() = launcher
    override fun startForResult(intent: Intent, onResult: (Int, Intent?) -> Unit) = launcher.startForResult(intent, onResult)
    override fun allocateRequestCode(onResult: (Int, Intent?) -> Unit) = launcher.allocateRequestCode(onResult)
}

/**
 * Allocating, binding and configuring a widget id: bindAppWidgetIdIfAllowed, falling back to the
 * system "Create widget and allow access?" dialog, then the provider's configure activity.
 */
class WidgetBindFlow(private val host: LauncherWidgetHost, private val starter: ResultStarter) {

    private val activity get() = starter.activity
    private val awm: AppWidgetManager get() = AppWidgetManager.getInstance(activity)

    /** Allocates and binds an id for [info]; [onDone] gets the bound id or null (id already freed). */
    fun bind(info: AppWidgetProviderInfo, options: Bundle?, onDone: (Int?) -> Unit) {
        val id = host.allocateAppWidgetId()
        val allowed = runCatching { awm.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, options) }.getOrDefault(false)
        if (allowed) {
            onDone(id)
            return
        }
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        if (options != null) intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, options)
        try {
            starter.startForResult(intent) { code, _ ->
                if (code == Activity.RESULT_OK) onDone(id) else { host.deleteAppWidgetId(id); onDone(null) }
            }
        } catch (e: ActivityNotFoundException) {
            host.deleteAppWidgetId(id)
            onDone(null)
        }
    }

    /**
     * Runs the configure activity when the provider has one (and doesn't mark it optional).
     * [onDone] gets true when the widget should be kept; on cancel the id is deleted.
     */
    fun configure(info: AppWidgetProviderInfo, id: Int, onDone: (Boolean) -> Unit) {
        if (!needsConfigure(info)) {
            onDone(true)
            return
        }
        val code = starter.allocateRequestCode { result, _ ->
            if (result == Activity.RESULT_OK) onDone(true) else { host.deleteAppWidgetId(id); onDone(false) }
        }
        try {
            host.startAppWidgetConfigureActivityForResult(activity, id, 0, code, null)
        } catch (e: ActivityNotFoundException) {
            configureFailed(onDone)
        } catch (e: SecurityException) {
            configureFailed(onDone)
        }
    }

    /**
     * Widget popup → Reconfigure: the provider's configure activity for an id that is already
     * placed. Unlike [configure], a cancel leaves the widget as it was.
     */
    fun reconfigure(id: Int) {
        val code = starter.allocateRequestCode { _, _ -> }
        try {
            host.startAppWidgetConfigureActivityForResult(activity, id, 0, code, null)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.widgets_configure_failed, Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(activity, R.string.widgets_configure_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // The widget stays: many providers work unconfigured, and the user can still remove it.
    private fun configureFailed(onDone: (Boolean) -> Unit) {
        Toast.makeText(activity, R.string.widgets_configure_failed, Toast.LENGTH_SHORT).show()
        onDone(true)
    }

    /** bind + configure; [onDone] gets the ready id or null when the user cancelled. */
    fun bindAndConfigure(info: AppWidgetProviderInfo, options: Bundle?, onDone: (Int?) -> Unit) {
        bind(info, options) { id ->
            if (id == null) onDone(null) else configure(info, id) { ok -> onDone(if (ok) id else null) }
        }
    }

    companion object {
        fun needsConfigure(info: AppWidgetProviderInfo): Boolean {
            if (info.configure == null) return false
            if (Build.VERSION.SDK_INT >= 31) {
                val f = info.widgetFeatures
                val optional = f and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 &&
                    f and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
                if (optional) return false
            }
            return true
        }
    }
}
