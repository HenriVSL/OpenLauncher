package org.openlauncher.settings

/**
 * Editing model for Prefs.SEARCH_PROVIDERS: an ordered, comma-separated list of enabled provider
 * ids. Built-in ids are in [BUILT_IN]; custom providers are "custom:<name>|<urlTemplate>" where the
 * template contains "%s" for the query. Commas inside a custom entry are written as "%2C" so the
 * list stays comma-separated (decode with [decodeEntry]).
 */
object SearchProviderList {
    val BUILT_IN = listOf(
        "google", "play_store", "wikipedia", "google_maps", "spotify", "youtube",
        "google_web", "duckduckgo", "youtube_music",
    )
    const val CUSTOM_PREFIX = "custom:"

    data class Entry(val id: String, val enabled: Boolean) {
        val isCustom get() = id.startsWith(CUSTOM_PREFIX)
    }

    data class Custom(val name: String, val urlTemplate: String)

    /** Decoded enabled ids, in order, without duplicates or blanks. */
    fun parse(pref: String): List<String> =
        pref.split(',').map { decodeEntry(it.trim()) }.filter { it.isNotEmpty() }.distinct()

    fun format(ids: List<String>): String = ids.joinToString(",") { encodeEntry(it) }

    fun encodeEntry(id: String) = id.replace(",", "%2C")
    fun decodeEntry(raw: String) = raw.replace("%2C", ",").replace("%2c", ",")

    /** Rows for the editor: enabled entries in their order, then disabled built-ins. */
    fun editorEntries(pref: String): List<Entry> {
        val enabled = parse(pref)
        return enabled.map { Entry(it, true) } + BUILT_IN.filter { it !in enabled }.map { Entry(it, false) }
    }

    fun toPref(entries: List<Entry>): String = format(entries.filter { it.enabled }.map { it.id })

    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        val m = list.toMutableList()
        m.add(to, m.removeAt(from))
        return m
    }

    fun custom(name: String, urlTemplate: String) = "$CUSTOM_PREFIX${name.trim().replace("|", "/")}|${urlTemplate.trim()}"

    fun parseCustom(id: String): Custom? {
        if (!id.startsWith(CUSTOM_PREFIX)) return null
        val body = id.substring(CUSTOM_PREFIX.length)
        val bar = body.indexOf('|')
        if (bar <= 0 || bar == body.length - 1) return null
        return Custom(body.substring(0, bar), body.substring(bar + 1))
    }

    fun isValidTemplate(t: String): Boolean {
        val s = t.trim()
        return s.contains("%s") && (s.startsWith("https://") || s.startsWith("http://")) && !s.contains(' ')
    }
}
