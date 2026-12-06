package org.openlauncher.notifications

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.UserHandle
import android.view.View
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Identity of an app's notifications: package plus the profile that posted them. */
data class PackageUserKey(val packageName: String, val user: UserHandle)

/** One active notification, as shown in the popup's notification section. */
data class NotificationEntry(
    /** StatusBarNotification key; pass to [NotificationStore.dismiss]. */
    val key: String,
    val packageName: String,
    val user: UserHandle,
    val postTime: Long,
    val title: CharSequence?,
    val text: CharSequence?,
    /** The notification's small (monochrome) icon. */
    val smallIcon: Icon?,
    /** Notification.color, or 0 when unset. */
    val color: Int,
    /** Sender avatar (MessagingStyle person icon) or large icon, rendered square; null when neither exists. */
    val avatar: Bitmap?,
    val contentIntent: PendingIntent?,
    val autoCancel: Boolean,
    /** False for notifications the user can't swipe away (FLAG_NO_CLEAR). */
    val clearable: Boolean,
    val facts: NotificationFacts,
) {
    val appKey: PackageUserKey get() = PackageUserKey(packageName, user)
    val counts: Boolean get() = BadgeRules.countsTowardBadge(facts)
}

/** Badge data for one app: total count and the newest counted notification (for Dynamic badges). */
data class BadgeInfo(val count: Int, val latest: NotificationEntry)

/**
 * Process-wide notification state, filled by [LauncherNotificationListener]. Holds every active
 * notification and derives per-(package, user) badge info. Readable from any thread; empty while
 * the listener isn't connected (no access, or access revoked).
 *
 * The store ignores [org.openlauncher.data.Prefs.BADGES_ENABLED]: that is applied by [BadgeBinder]
 * and the popup section, so turning badges on shows current notifications immediately.
 */
object NotificationStore {

    data class Snapshot(
        /** Every active notification by key (including ones that don't badge). */
        val all: Map<String, NotificationEntry>,
        /** Counted notifications per app, newest first. Apps without any are absent. */
        val byApp: Map<PackageUserKey, List<NotificationEntry>>,
        val badges: Map<PackageUserKey, BadgeInfo>,
    ) {
        companion object {
            val EMPTY = Snapshot(emptyMap(), emptyMap(), emptyMap())

            fun of(all: Map<String, NotificationEntry>): Snapshot {
                val byApp = all.values.filter { it.counts }
                    .groupBy { it.appKey }
                    .mapValues { (_, list) -> list.sortedByDescending { it.postTime } }
                val badges = byApp.mapValues { (_, list) -> BadgeInfo(BadgeRules.count(list.map { it.facts }), list.first()) }
                return Snapshot(all, byApp, badges)
            }
        }
    }

    private val lock = Any()
    private val entries = LinkedHashMap<String, NotificationEntry>()

    private val _snapshot = MutableStateFlow(Snapshot.EMPTY)
    /** Current notifications and badges; emits on every change. */
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private val _connected = MutableStateFlow(false)
    /** True while the listener is bound (access granted and the system connected it). */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    @Volatile private var listener: LauncherNotificationListener? = null

    fun badgeInfo(packageName: String, user: UserHandle): BadgeInfo? =
        _snapshot.value.badges[PackageUserKey(packageName, user)]

    fun countFor(packageName: String, user: UserHandle): Int = badgeInfo(packageName, user)?.count ?: 0

    /** Notifications for the popup's section, newest first (same filter as badges). */
    fun notificationsFor(packageName: String, user: UserHandle): List<NotificationEntry> =
        _snapshot.value.byApp[PackageUserKey(packageName, user)].orEmpty()

    /** Swipe-to-dismiss: cancels the notification in the system (and drops it here right away). */
    fun dismiss(key: String) {
        val l = listener
        runCatching { l?.cancelNotification(key) }
        remove(key)
    }

    /**
     * Tap: sends the notification's content intent (opening its app) and, for auto-cancel
     * notifications, dismisses it like the shade would. Returns false when there is nothing to send.
     */
    fun open(context: Context, entry: NotificationEntry, source: View? = null): Boolean {
        val pi = entry.contentIntent ?: return false
        val sent = sendPendingIntent(context, pi, source)
        if (sent && entry.autoCancel) dismiss(entry.key)
        return sent
    }

    // ---- Listener side (called on the listener's worker thread) ----

    internal fun attach(l: LauncherNotificationListener) {
        listener = l
        _connected.value = true
    }

    internal fun detach(l: LauncherNotificationListener) {
        if (listener === l) listener = null
        _connected.value = false
        replaceAll(emptyList())
    }

    internal fun replaceAll(list: List<NotificationEntry>) = mutate {
        entries.clear()
        list.forEach { entries[it.key] = it }
    }

    internal fun put(e: NotificationEntry) = mutate { entries[e.key] = e }

    internal fun remove(key: String) = mutate { entries.remove(key) }

    /** Re-applies Ranking.canShowBadge after channel/app badge settings change. */
    internal fun updateChannelBadges(canShowBadge: (key: String) -> Boolean?) = mutate {
        for ((k, e) in entries.entries.toList()) {
            val now = canShowBadge(k) ?: continue
            if (now != e.facts.channelShowsBadge) entries[k] = e.copy(facts = e.facts.copy(channelShowsBadge = now))
        }
    }

    private inline fun mutate(block: () -> Unit) {
        synchronized(lock) {
            block()
            val next = Snapshot.of(LinkedHashMap(entries))
            if (next != _snapshot.value) _snapshot.value = next
        }
    }
}

/**
 * Sends a PendingIntent owned by another app (notification content, media session activity) with
 * the launcher's foreground activity-start privilege, which apps targeting 34+ must opt into
 * explicitly because the owning app is usually in the background.
 */
internal fun sendPendingIntent(context: Context, pi: PendingIntent, source: View? = null): Boolean {
    val opts = if (source != null && source.width > 0) {
        ActivityOptions.makeClipRevealAnimation(source, 0, 0, source.width, source.height)
    } else ActivityOptions.makeBasic()
    if (Build.VERSION.SDK_INT >= 36) {
        opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
    } else if (Build.VERSION.SDK_INT >= 34) {
        @Suppress("DEPRECATION")
        opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
    }
    return runCatching { pi.send(context, 0, null, null, null, null, opts.toBundle()) }.isSuccess
}
