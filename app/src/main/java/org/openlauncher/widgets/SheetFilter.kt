package org.openlauncher.widgets

import java.util.Locale

/**
 * Search filtering for the widget sheet: a group (app) whose name matches keeps all its entries;
 * otherwise only entries whose own name matches are kept, and groups left empty are dropped.
 */
object SheetFilter {
    fun <G, E> filter(
        groups: List<G>,
        query: String,
        groupLabel: (G) -> String,
        entries: (G) -> List<E>,
        entryLabel: (E) -> String,
    ): List<Pair<G, List<E>>> {
        val q = normalize(query)
        if (q.isEmpty()) return groups.map { it to entries(it) }
        return groups.mapNotNull { g ->
            val all = entries(g)
            if (normalize(groupLabel(g)).contains(q)) return@mapNotNull g to all
            val hits = all.filter { normalize(entryLabel(it)).contains(q) }
            if (hits.isEmpty()) null else g to hits
        }
    }

    private fun normalize(s: String) = s.trim().lowercase(Locale.ROOT)
}
