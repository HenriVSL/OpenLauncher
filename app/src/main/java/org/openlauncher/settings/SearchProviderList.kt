package org.openlauncher.settings

import org.openlauncher.search.logic.SearchProviders

/**
 * Editing model for Prefs.SEARCH_PROVIDERS: an ordered, comma-separated list of enabled provider
 * ids. Built-in ids are in [BUILT_IN]; custom providers use the search package's scheme
 * ("custom_<n>" ids whose name and URL template live in SearchExtraPrefs.CUSTOM_PROVIDERS), so a
 * provider added here is the same one the search window shows.
 */
object SearchProviderList {
    val BUILT_IN = listOf(
        "google", "play_store", "wikipedia", "google_maps", "spotify", "youtube",
        "google_web", "duckduckgo", "youtube_music",
    )

    data class Entry(val id: String, val enabled: Boolean) {
        val isCustom get() = id.startsWith(SearchProviders.CUSTOM_PREFIX)
    }

    /** Enabled ids, in order, without duplicates or blanks. */
    fun parse(pref: String): List<String> = SearchProviders.parseIds(pref)

    fun format(ids: List<String>): String = SearchProviders.joinIds(ids)

    /**
     * Rows for the editor: enabled entries in their order, then disabled built-ins, then disabled
     * custom providers ([customIds] are every defined custom provider). Enabled ids that are
     * neither built in nor defined are dropped.
     */
    fun editorEntries(pref: String, customIds: List<String> = emptyList()): List<Entry> {
        val known = (BUILT_IN + customIds).toSet()
        val enabled = parse(pref).filter { it in known }
        return enabled.map { Entry(it, true) } +
            BUILT_IN.filter { it !in enabled }.map { Entry(it, false) } +
            customIds.filter { it !in enabled }.map { Entry(it, false) }
    }

    fun toPref(entries: List<Entry>): String = format(entries.filter { it.enabled }.map { it.id })

    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        val m = list.toMutableList()
        m.add(to, m.removeAt(from))
        return m
    }

    fun isValidTemplate(t: String): Boolean = SearchProviders.isValidTemplate(t) && !t.trim().contains(' ')
}
