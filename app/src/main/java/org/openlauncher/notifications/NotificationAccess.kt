package org.openlauncher.notifications

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** Notification-listener access: checking it and sending the user to grant it. */
object NotificationAccess {

    fun component(context: Context) = ComponentName(context, LauncherNotificationListener::class.java)

    /** True when the user enabled OpenLauncher's notification listener. */
    fun isAccessGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 27) {
            runCatching {
                return context.getSystemService(NotificationManager::class.java)
                    .isNotificationListenerAccessGranted(component(context))
            }
        }
        return NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }

    /**
     * The settings screen where the user grants access: OpenLauncher's own detail page on API 30+,
     * else the list of notification listeners.
     */
    fun settingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }

    /** Opens [settingsIntent], falling back to the listener list where the detail page is missing (some OEMs). */
    fun openSettings(context: Context): Boolean {
        val flags = if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK
        val primary = settingsIntent(context).addFlags(flags)
        if (runCatching { context.startActivity(primary) }.isSuccess) return true
        return runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(flags)) }.isSuccess
    }
}
