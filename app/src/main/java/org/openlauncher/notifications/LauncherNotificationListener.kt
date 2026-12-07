package org.openlauncher.notifications

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.HandlerThread
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.graphics.createBitmap
import kotlin.math.max

/**
 * Notification listener for badges, the popup's notification section and (through
 * MediaSessionManager.getActiveSessions, which requires an enabled listener component) the media
 * card. Feeds [NotificationStore]; all processing happens on one worker thread so events stay
 * ordered and icon loading never blocks the main thread.
 */
class LauncherNotificationListener : NotificationListenerService() {

    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("notifications").apply { start() }
        worker = Handler(thread.looper)
    }

    override fun onDestroy() {
        NotificationStore.detach(this)
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationStore.attach(this)
        worker.post {
            val active = runCatching { activeNotifications }.getOrNull().orEmpty()
            val ranking = runCatching { currentRanking }.getOrNull()
            NotificationStore.replaceAll(active.mapNotNull { toEntry(it, ranking) })
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        worker.post { NotificationStore.detach(this) }
        // Disconnected while still allowed (e.g. after a crash or update): ask to be bound again.
        // When the user revoked access this does nothing.
        if (NotificationAccess.isAccessGranted(this)) {
            runCatching { requestRebind(ComponentName(this, LauncherNotificationListener::class.java)) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        worker.post { toEntry(sbn, rankingMap)?.let(NotificationStore::put) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        val key = sbn.key
        worker.post { NotificationStore.remove(key) }
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        worker.post {
            val r = Ranking()
            NotificationStore.updateChannelBadges { key -> if (rankingMap.getRanking(key, r)) r.canShowBadge() else null }
        }
    }

    private fun toEntry(sbn: StatusBarNotification, rankingMap: RankingMap?): NotificationEntry? {
        val n = sbn.notification ?: return null
        val extras = n.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)
            ?: extras?.getCharSequence(Notification.EXTRA_TITLE_BIG)
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)
        val ranking = Ranking()
        val canShowBadge = rankingMap?.getRanking(sbn.key, ranking) != true || ranking.canShowBadge()
        val facts = NotificationFacts(
            isGroupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            isOngoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0,
            isForegroundService = (n.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            channelShowsBadge = canShowBadge,
            badgeIconNone = n.badgeIconType == Notification.BADGE_ICON_NONE,
            number = n.number,
            isEmpty = title.isNullOrBlank() && text.isNullOrBlank(),
        )
        // Avatars are only drawn for notifications that can badge; skip the work otherwise.
        val avatar = if (BadgeRules.countsTowardBadge(facts)) loadAvatar(this, n) else null
        return NotificationEntry(
            key = sbn.key,
            packageName = sbn.packageName,
            user = sbn.user,
            postTime = sbn.postTime,
            title = title,
            text = text,
            smallIcon = n.smallIcon,
            color = n.color,
            avatar = avatar,
            contentIntent = n.contentIntent,
            autoCancel = (n.flags and Notification.FLAG_AUTO_CANCEL) != 0,
            clearable = sbn.isClearable,
            facts = facts,
        )
    }

    private companion object {
        const val AVATAR_PX = 144

        /** Sender of the newest message (MessagingStyle), else the large icon. */
        fun loadAvatar(context: Context, n: Notification): Bitmap? {
            val person = runCatching {
                NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
                    ?.messages?.lastOrNull { it.person?.icon != null }?.person?.icon?.loadDrawable(context)
            }.getOrNull()
            val d = person ?: runCatching { n.getLargeIcon()?.loadDrawable(context) }.getOrNull() ?: return null
            return squareBitmap(d)
        }

        /** Centre-crops [d] into a small square bitmap so badges don't keep large images alive. */
        fun squareBitmap(d: Drawable): Bitmap? {
            if (d is BitmapDrawable) {
                val src = d.bitmap ?: return null
                val side = minOf(src.width, src.height)
                if (side <= 0) return null
                val x = (src.width - side) / 2
                val y = (src.height - side) / 2
                val cropped = Bitmap.createBitmap(src, x, y, side, side)
                return if (side > AVATAR_PX) Bitmap.createScaledBitmap(cropped, AVATAR_PX, AVATAR_PX, true) else cropped
            }
            val w = max(1, d.intrinsicWidth.takeIf { it > 0 } ?: AVATAR_PX)
            val h = max(1, d.intrinsicHeight.takeIf { it > 0 } ?: AVATAR_PX)
            val scale = AVATAR_PX.toFloat() / minOf(w, h)
            val out = createBitmap(AVATAR_PX, AVATAR_PX)
            val c = Canvas(out)
            val dw = (w * scale).toInt(); val dh = (h * scale).toInt()
            val left = (AVATAR_PX - dw) / 2; val top = (AVATAR_PX - dh) / 2
            d.setBounds(left, top, left + dw, top + dh)
            d.draw(c)
            return out
        }
    }
}
