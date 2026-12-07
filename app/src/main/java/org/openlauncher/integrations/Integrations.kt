package org.openlauncher.integrations

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * State of the shortcut integrations, in its own SharedPreferences file [FILE] (include it in
 * full backups; the calendar index can be rebuilt with Refresh). Everything stays on the device.
 */
class IntegrationStore private constructor(context: Context) {
    val sp: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var calendarConnected: Boolean
        get() = sp.getBoolean(KEY_CALENDAR, false)
        set(v) { sp.edit().putBoolean(KEY_CALENDAR, v).apply() }

    var sesameEnabled: Boolean
        get() = sp.getBoolean(KEY_SESAME, false)
        set(v) { sp.edit().putBoolean(KEY_SESAME, v).apply() }

    companion object {
        const val FILE = "openlauncher_integrations"
        const val KEY_CALENDAR = "calendar_connected"
        const val KEY_CALENDAR_INDEX = "calendar_index"
        const val KEY_CALENDAR_REFRESHED = "calendar_refreshed_at"
        const val KEY_SESAME = "sesame_enabled"

        @Volatile private var instance: IntegrationStore? = null
        fun get(context: Context): IntegrationStore =
            instance ?: synchronized(this) { instance ?: IntegrationStore(context).also { instance = it } }
    }
}

/**
 * Calendar integration: upcoming events of the next [CalendarSearch.WINDOW_DAYS] days, read on the
 * device through CalendarContract (READ_CALENDAR, requested when the user connects it) and kept
 * as a local index. Blocking methods must run off the main thread.
 */
class CalendarIntegration private constructor(context: Context) {
    private val ctx = context.applicationContext
    private val store = IntegrationStore.get(ctx)
    @Volatile private var events: List<CalendarEvent> = CalendarIndexJson.decode(store.sp.getString(IntegrationStore.KEY_CALENDAR_INDEX, null))

    private val _refreshedAt = MutableStateFlow(store.sp.getLong(IntegrationStore.KEY_CALENDAR_REFRESHED, 0L))
    /** Time of the last Refresh (0 = never). */
    val refreshedAt: StateFlow<Long> = _refreshedAt

    fun hasPermission(): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    val isConnected: Boolean get() = store.calendarConnected && hasPermission()

    val eventCount: Int get() = events.size

    /** Call after READ_CALENDAR was granted. Blocking (indexes right away). */
    fun connect(): Int {
        store.calendarConnected = true
        return refresh()
    }

    fun disconnect() {
        store.calendarConnected = false
        events = emptyList()
        store.sp.edit()
            .remove(IntegrationStore.KEY_CALENDAR_INDEX)
            .remove(IntegrationStore.KEY_CALENDAR_REFRESHED)
            .apply()
        _refreshedAt.value = 0L
    }

    /** Re-reads upcoming events into the index. Returns the event count (0 without access). */
    fun refresh(now: Long = System.currentTimeMillis()): Int {
        if (!isConnected) return 0
        val list = queryInstances(now, now + CalendarSearch.WINDOW_MS) ?: return events.size
        events = list
        store.sp.edit()
            .putString(IntegrationStore.KEY_CALENDAR_INDEX, CalendarIndexJson.encode(list))
            .putLong(IntegrationStore.KEY_CALENDAR_REFRESHED, now)
            .apply()
        _refreshedAt.value = now
        return list.size
    }

    /** Index search; refreshes first when the index is older than [STALE_MS]. */
    fun search(query: String, limit: Int, now: Long = System.currentTimeMillis()): List<Pair<CalendarEvent, Int>> {
        if (!isConnected || query.isBlank()) return emptyList()
        if (now - _refreshedAt.value > STALE_MS) refresh(now)
        return CalendarSearch.search(events, query, now, limit)
    }

    fun intentFor(e: CalendarEvent): Intent =
        Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.eventId))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end)

    private fun queryInstances(begin: Long, end: Long): List<CalendarEvent>? {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DISPLAY_COLOR,
        )
        return try {
            ctx.contentResolver.query(uri, projection, "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")
                ?.use { c -> read(c) }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun read(c: Cursor): List<CalendarEvent> {
        val out = ArrayList<CalendarEvent>()
        while (c.moveToNext() && out.size < MAX_EVENTS) {
            val title = c.getString(1)?.trim().orEmpty()
            if (title.isEmpty()) continue
            out += CalendarEvent(
                eventId = c.getLong(0),
                title = title,
                begin = c.getLong(2),
                end = c.getLong(3),
                allDay = c.getInt(4) != 0,
                location = c.getString(5)?.trim()?.takeIf { it.isNotEmpty() },
                color = if (c.isNull(6)) 0 else c.getInt(6),
            )
        }
        return out
    }

    companion object {
        private const val STALE_MS = 60 * 60 * 1000L
        private const val MAX_EVENTS = 1000

        @Volatile private var instance: CalendarIntegration? = null
        fun get(context: Context): CalendarIntegration =
            instance ?: synchronized(this) { instance ?: CalendarIntegration(context).also { instance = it } }
    }
}

/**
 * Sesame-protocol shortcuts, best effort. Sesame publishes its shortcuts through a content
 * provider in its own app; when that app is installed and exposes a readable provider, its rows
 * are queried for the search text. When anything is missing (app absent, provider not exported,
 * permission denied, unknown columns) this is a silent no-op.
 */
class SesameIntegration private constructor(context: Context) {
    private val ctx = context.applicationContext
    private val store = IntegrationStore.get(ctx)

    class Shortcut(val title: String, val subtitle: String?, val intent: Intent)

    val isInstalled: Boolean
        get() = try {
            ctx.packageManager.getPackageInfo(PACKAGE, 0); true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

    val isEnabled: Boolean get() = store.sesameEnabled && isInstalled

    /** Blocking. */
    fun query(query: String, limit: Int): List<Shortcut> {
        if (!isEnabled || query.isBlank() || limit <= 0) return emptyList()
        val out = ArrayList<Shortcut>()
        for (authority in authorities()) {
            val uri = Uri.parse("content://$authority/shortcuts").buildUpon().appendQueryParameter("q", query).build()
            try {
                ctx.contentResolver.query(uri, null, null, arrayOf(query), null)?.use { c ->
                    val title = column(c, "title", "label", "name", "display_name") ?: return@use
                    val subtitle = column(c, "subtitle", "description", "summary", "app_name")
                    val target = column(c, "intent", "uri", "data", "action_uri") ?: return@use
                    while (c.moveToNext() && out.size < limit) {
                        val t = c.getString(title)?.takeIf { it.isNotBlank() } ?: continue
                        val intent = parseIntent(c.getString(target)) ?: continue
                        // Rows that ignore the query filter still get matched locally.
                        if (IntegrationMatcher.score(query, t) == 0) continue
                        out += Shortcut(t, subtitle?.let { c.getString(it) }, intent)
                    }
                }
            } catch (e: SecurityException) {
                // provider not readable by us
            } catch (e: RuntimeException) {
                // unknown schema / provider error
            }
            if (out.size >= limit) break
        }
        return out
    }

    private val appCache = HashMap<String, Pair<Long, List<Shortcut>>>()

    /**
     * Sesame shortcuts that belong to app [pkg] (the app's long-press popup). Blocking but short
     * (one provider query, cached for [APP_CACHE_MS]); empty when the integration is off.
     */
    fun forPackage(pkg: String, limit: Int): List<Shortcut> {
        if (!isEnabled || limit <= 0) return emptyList()
        val now = android.os.SystemClock.uptimeMillis()
        synchronized(appCache) {
            appCache[pkg]?.takeIf { now - it.first < APP_CACHE_MS }?.let { return it.second.take(limit) }
        }
        val out = ArrayList<Shortcut>()
        for (authority in authorities()) {
            val uri = Uri.parse("content://$authority/shortcuts").buildUpon().appendQueryParameter("package", pkg).build()
            try {
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val title = column(c, "title", "label", "name", "display_name") ?: return@use
                    val subtitle = column(c, "subtitle", "description", "summary")
                    val target = column(c, "intent", "uri", "data", "action_uri") ?: return@use
                    val pkgCol = column(c, "package", "package_name", "packageName", "app_package", "pkg")
                    while (c.moveToNext() && out.size < MAX_PER_APP) {
                        val t = c.getString(title)?.takeIf { it.isNotBlank() } ?: continue
                        val intent = parseIntent(c.getString(target)) ?: continue
                        val rowPkg = pkgCol?.let { c.getString(it) }
                        if (!SesameRows.belongsTo(pkg, rowPkg, intent.`package` ?: intent.component?.packageName)) continue
                        out += Shortcut(t, subtitle?.let { c.getString(it) }, intent)
                    }
                }
            } catch (e: SecurityException) {
                // provider not readable by us
            } catch (e: RuntimeException) {
                // unknown schema / provider error
            }
            if (out.size >= MAX_PER_APP) break
        }
        synchronized(appCache) { appCache[pkg] = now to out }
        return out.take(limit)
    }

    private fun authorities(): List<String> = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(PACKAGE, PackageManager.GET_PROVIDERS).providers.orEmpty()
            .filter { it.exported }
            .flatMap { it.authority.orEmpty().split(';') }
            .filter { it.isNotBlank() }
    } catch (e: Exception) {
        emptyList()
    }

    private fun column(c: Cursor, vararg names: String): Int? =
        names.firstNotNullOfOrNull { n -> c.getColumnIndex(n).takeIf { it >= 0 } }

    private fun parseIntent(s: String?): Intent? {
        if (s.isNullOrBlank()) return null
        return try {
            if (s.startsWith("intent:") || s.startsWith("#Intent")) {
                Intent.parseUri(s, Intent.URI_INTENT_SCHEME).apply {
                    // Never let a provider row reach our own private components.
                    selector = null
                    component?.let { if (it.packageName == ctx.packageName) return null }
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(s))
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val PACKAGE = "ninja.sesame.app.edge"
        private const val APP_CACHE_MS = 30_000L
        private const val MAX_PER_APP = 10

        @Volatile private var instance: SesameIntegration? = null
        fun get(context: Context): SesameIntegration =
            instance ?: synchronized(this) { instance ?: SesameIntegration(context).also { instance = it } }
    }
}
