package org.openlauncher.notifications

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.folder.FolderBadges
import org.openlauncher.popup.PopupHooks

/**
 * Wires the notifications package into the rest of the launcher at process start: fills
 * [PopupHooks.notificationSection] and [FolderBadges.countFor], and turns store/settings/icon
 * changes into [BadgeBinder.changes] and [FolderBadges.version] bumps.
 *
 * Runs from [NotificationsInitProvider] so no shared file needs editing; calling [init] again
 * (e.g. from LauncherApp.onCreate) is harmless.
 */
object Notifications {

    @Volatile private var initialized = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val badgeKeys = setOf(Prefs.BADGES_ENABLED.key, Prefs.BADGES_STYLE.key, Prefs.BADGES_SIZE.key, Prefs.BADGES_IN_POPUP.key)

    // Held strongly: SharedPreferences keeps listeners in a weak map.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in badgeKeys) changed()
    }

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val ctx = context.applicationContext

        PopupHooks.notificationSection = { launcher, pkg, user -> NotificationSectionView.create(launcher, pkg, user) }
        FolderBadges.countFor = { _, contents -> BadgeBinder.countForFolder(ctx, contents) }

        // Deferred to the main loop so LauncherApp.onCreate has run (providers start before it).
        Handler(Looper.getMainLooper()).post {
            val app = ctx.app
            app.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
            scope.launch {
                NotificationStore.snapshot.map { it.badges }.distinctUntilChanged().drop(1).collect { changed() }
            }
            scope.launch {
                app.icons.version.drop(1).collect {
                    BadgeBinder.clearColorCache()
                    changed()
                }
            }
        }
    }

    private fun changed() {
        BadgeBinder.bump()
        FolderBadges.version.value++
    }
}

/** Starts [Notifications.init] at process start (declared in the manifest's notifications block). */
class NotificationsInitProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let { Notifications.init(it) }
        return true
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
