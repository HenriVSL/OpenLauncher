package org.openlauncher.integrations

import org.openlauncher.settings.backup.Json
import java.text.Normalizer
import java.util.Locale

/** One indexed calendar event instance. */
data class CalendarEvent(
    val eventId: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val location: String?,
    val color: Int,
)

/** Local calendar index <-> JSON (stored in [IntegrationStore.FILE]). Pure for tests. */
object CalendarIndexJson {
    fun encode(events: List<CalendarEvent>): String = Json.stringify(
        events.map {
            linkedMapOf<String, Any?>(
                "id" to it.eventId, "title" to it.title, "begin" to it.begin, "end" to it.end,
                "allDay" to it.allDay, "location" to it.location, "color" to it.color,
            )
        },
        pretty = false,
    )

    fun decode(text: String?): List<CalendarEvent> {
        if (text.isNullOrBlank()) return emptyList()
        val list = runCatching { Json.parse(text) }.getOrNull() as? List<*> ?: return emptyList()
        return list.mapNotNull { e ->
            val m = e as? Map<*, *> ?: return@mapNotNull null
            CalendarEvent(
                eventId = (m["id"] as? Number)?.toLong() ?: return@mapNotNull null,
                title = m["title"] as? String ?: return@mapNotNull null,
                begin = (m["begin"] as? Number)?.toLong() ?: return@mapNotNull null,
                end = (m["end"] as? Number)?.toLong() ?: return@mapNotNull null,
                allDay = m["allDay"] as? Boolean ?: false,
                location = m["location"] as? String,
                color = (m["color"] as? Number)?.toInt() ?: 0,
            )
        }
    }
}

/** Deterministic text matching for integration results. */
object IntegrationMatcher {
    private val MARKS = Regex("\\p{Mn}+")
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(s: String): String =
        MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT).trim()

    /**
     * 0 = no match. Title prefix 100, word prefix in title 80, title substring 50, word prefix in
     * [secondary] (e.g. location) 30, secondary substring 10. Every query word must match somewhere.
     */
    fun score(query: String, title: String, secondary: String? = null): Int {
        val q = normalize(query)
        if (q.isEmpty()) return 0
        val t = normalize(title)
        val s = secondary?.let(::normalize).orEmpty()
        val words = q.split(SEPARATORS).filter { it.isNotEmpty() }
        if (words.isEmpty()) return 0
        if (!words.all { w -> t.contains(w) || s.contains(w) }) return 0
        val tWords = t.split(SEPARATORS)
        val sWords = s.split(SEPARATORS)
        return when {
            t.startsWith(q) -> 100
            words.all { w -> tWords.any { it.startsWith(w) } } -> 80
            t.contains(q) -> 50
            words.all { w -> tWords.any { it.startsWith(w) } || sWords.any { it.startsWith(w) } } -> 30
            else -> 10
        }
    }
}

object CalendarSearch {
    /** Matching events that have not ended at [now], best match first, then soonest. */
    fun search(events: List<CalendarEvent>, query: String, now: Long, limit: Int): List<Pair<CalendarEvent, Int>> =
        events.asSequence()
            .filter { it.end >= now }
            .map { it to IntegrationMatcher.score(query, it.title, it.location) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<CalendarEvent, Int>> { it.second }.thenBy { it.first.begin }.thenBy { it.first.eventId })
            .take(limit)
            .toList()

    const val WINDOW_DAYS = 14
    const val WINDOW_MS = WINDOW_DAYS * 24L * 60 * 60 * 1000
}

/** Which Sesame rows belong to an app's long-press popup. */
object SesameRows {
    /**
     * A row belongs to [pkg] when its package column says so, or (no such column) when its intent
     * targets that package. Rows with neither are not attributed to any app.
     */
    fun belongsTo(pkg: String, rowPackage: String?, intentPackage: String?): Boolean =
        if (!rowPackage.isNullOrBlank()) rowPackage == pkg else intentPackage == pkg
}
