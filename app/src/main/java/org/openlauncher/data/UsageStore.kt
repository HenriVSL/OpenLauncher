package org.openlauncher.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.openlauncher.model.AppKey
import kotlin.math.pow

/**
 * Hidden-app set (Settings → App drawer → Hide apps). Stored in the settings file so it is part of
 * settings export.
 */
class HiddenApps(private val sp: SharedPreferences) {
    private val _hidden = MutableStateFlow(read())
    val hidden: StateFlow<Set<AppKey>> = _hidden

    private fun read(): Set<AppKey> =
        sp.getStringSet(Prefs.DRAWER_HIDDEN_APPS_KEY, emptySet()).orEmpty().mapNotNull { AppKey.unflatten(it) }.toSet()

    fun isHidden(key: AppKey) = key in _hidden.value

    fun setHidden(key: AppKey, hidden: Boolean) {
        val next = if (hidden) _hidden.value + key else _hidden.value - key
        setAll(next)
    }

    fun setAll(keys: Set<AppKey>) {
        sp.edit().putStringSet(Prefs.DRAWER_HIDDEN_APPS_KEY, keys.map { it.flatten() }.toSet()).apply()
        _hidden.value = keys
    }
}

/**
 * Deterministic usage ranking: a launch counter with exponential recency decay. No prediction
 * model. Used for "Frequently used apps/shortcuts" rows in the drawer, feed and search ranking.
 *
 * Each entry stores a decayed score and the time it was last updated. On every launch the score is
 * decayed to now and incremented by 1. [HALF_LIFE_MS] controls how fast old launches fade.
 * Keys are arbitrary strings: app keys use [AppKey.flatten], shortcuts use "sc:<pkg>/<id>".
 */
class UsageStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val entries = HashMap<String, Entry>()
    private val _version = MutableStateFlow(0)
    /** Increments on every recorded launch so UIs can refresh ranked rows. */
    val version: StateFlow<Int> = _version

    data class Entry(val score: Double, val updatedAt: Long)

    init {
        for ((k, v) in sp.all) {
            val s = v as? String ?: continue
            runCatching { JSONObject(s) }.getOrNull()?.let { entries[k] = Entry(it.getDouble("s"), it.getLong("t")) }
        }
    }

    fun recordLaunch(key: String, now: Long = System.currentTimeMillis()) {
        val e = bump(entries[key], now)
        entries[key] = e
        sp.edit().putString(key, JSONObject().put("s", e.score).put("t", e.updatedAt).toString()).apply()
        _version.value++
    }

    fun recordLaunch(key: AppKey) = recordLaunch(key.flatten())

    fun score(key: String, now: Long = System.currentTimeMillis()): Double =
        entries[key]?.let { decayed(it, now) } ?: 0.0

    /** Keys sorted by current score, highest first, filtered to those matching [prefixFilter]. */
    fun top(limit: Int, now: Long = System.currentTimeMillis(), prefixFilter: (String) -> Boolean = { true }): List<String> =
        rank(entries, now, limit, prefixFilter)

    fun clear() {
        entries.clear()
        sp.edit().clear().apply()
        _version.value++
    }

    companion object {
        const val FILE = "openlauncher_usage"
        const val HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000 // one week

        fun decayed(e: Entry, now: Long): Double {
            val dt = (now - e.updatedAt).coerceAtLeast(0)
            return e.score * 0.5.pow(dt.toDouble() / HALF_LIFE_MS)
        }

        fun bump(prev: Entry?, now: Long): Entry =
            Entry((prev?.let { decayed(it, now) } ?: 0.0) + 1.0, now)

        fun rank(entries: Map<String, Entry>, now: Long, limit: Int, filter: (String) -> Boolean = { true }): List<String> =
            entries.entries.asSequence()
                .filter { filter(it.key) }
                .map { it.key to decayed(it.value, now) }
                .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
                .take(limit)
                .map { it.first }
                .toList()
    }
}
