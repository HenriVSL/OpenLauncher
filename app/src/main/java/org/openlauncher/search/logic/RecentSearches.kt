package org.openlauncher.search.logic

/**
 * "Make shortcuts from my recent searches": past provider searches, newest first, offered as
 * reusable rows. Stored as lines of "providerId TAB query".
 */
object RecentSearches {
    const val MAX = 12

    data class Entry(val providerId: String, val query: String)

    fun add(list: List<Entry>, entry: Entry, max: Int = MAX): List<Entry> {
        val q = entry.query.trim()
        if (q.isEmpty()) return list
        val e = entry.copy(query = q.replace(Regex("[\\t\\n]"), " "))
        return (listOf(e) + list.filterNot { it.providerId == e.providerId && it.query.equals(e.query, ignoreCase = true) }).take(max)
    }

    /** Entries whose query matches what is typed; everything (newest first) for an empty query. */
    fun matching(list: List<Entry>, typed: String, limit: Int = 3): List<Entry> {
        if (typed.isBlank()) return list.take(limit)
        return list.filter { Matcher.match(typed, it.query)?.quality?.let { q -> q >= Matcher.Quality.SUBSTRING } == true }
            .take(limit)
    }

    fun encode(list: List<Entry>): String = list.joinToString("\n") { "${it.providerId}\t${it.query}" }

    fun decode(s: String): List<Entry> = s.lines().mapNotNull { line ->
        val i = line.indexOf('\t')
        if (i <= 0 || i == line.length - 1) null else Entry(line.substring(0, i), line.substring(i + 1))
    }
}
