package org.openlauncher.notifications

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.openlauncher.R
import org.openlauncher.settings.SettingsActivity

/**
 * Settings → Notification badges → Test notification badge: posts a notification from OpenLauncher
 * itself, so a badge appears on the Launcher settings icon (and in its popup).
 */
object TestNotification {

    const val CHANNEL_ID = "notifications_test"
    private const val NOTIFICATION_ID = 0x0B_AD_6E
    /** Request code used when [post] asks for POST_NOTIFICATIONS through an activity. */
    const val PERMISSION_REQUEST_CODE = 0x0B_AD

    /** True on Android 13+ while POST_NOTIFICATIONS hasn't been granted. */
    fun needsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /**
     * Posts the test notification. When the permission is missing and [context] is an activity,
     * requests it (request code [PERMISSION_REQUEST_CODE]) and returns false; call again once it is
     * granted. Callers with their own permission flow should check [needsPermission] first.
     */
    fun post(context: Context): Boolean {
        if (needsPermission(context)) {
            if (context is Activity && Build.VERSION.SDK_INT >= 33) {
                context.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), PERMISSION_REQUEST_CODE)
            }
            return false
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.notifications_test_channel), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { setShowBadge(true) },
        )
        val open = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.notifications_test_title))
            .setContentText(context.getString(R.string.notifications_test_text))
            .setNumber(1)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        return runCatching { nm.notify(NOTIFICATION_ID, n) }.isSuccess
    }
}

/** Shorthand for [TestNotification.post]. */
fun postTestNotification(context: Context): Boolean = TestNotification.post(context)
