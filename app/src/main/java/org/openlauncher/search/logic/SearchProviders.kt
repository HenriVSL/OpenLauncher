package org.openlauncher.search.logic

import java.net.URLEncoder

/**
 * "Search with" providers. [Prefs.SEARCH_PROVIDERS][org.openlauncher.data.Prefs.SEARCH_PROVIDERS]
 * stores an ordered, comma-separated list of enabled provider ids; the ids are the [BUILT_IN]
 * table below plus "custom_<n>" ids for user-added URL templates (stored in
 * [org.openlauncher.search.SearchExtraPrefs.CUSTOM_PROVIDERS]).
 */
data class SearchProvider(
    val id: String,
    val name: String,
    /** Web URL template; %s is the encoded query, {lang} the device language ("en"). */
    val webUrl: String,
    /** Package of the provider's own app, used in preference to the web when installed. */
    val appPackage: String? = null,
    val appIntent: AppIntent = AppIntent.NONE,
    /** Deep-link template for [AppIntent.VIEW_APP_URL]. */
    val appUrl: String? = null,
    val builtIn: Boolean = true,
) {
    /** How the provider's app receives a query. */
    enum class AppIntent {
        /** No app; always open [webUrl]. */
        NONE,
        /** ACTION_VIEW of [webUrl], restricted to [appPackage] (the app handles its own links). */
        VIEW_WEB_URL,
        /** ACTION_VIEW of [appUrl] (market://, spotify:, geo:), restricted to [appPackage]. */
        VIEW_APP_URL,
        /** ACTION_WEB_SEARCH with SearchManager.QUERY, restricted to [appPackage]. */
        WEB_SEARCH,
        /** ACTION_SEARCH with SearchManager.QUERY ("query"), restricted to [appPackage]. */
        SEARCH,
    }

    fun webUrlFor(query: String, lang: String = "en"): String = SearchProviders.fill(webUrl, query, lang)
    fun appUrlFor(query: String, lang: String = "en"): String? = appUrl?.let { SearchProviders.fill(it, query, lang) }
}

object SearchProviders {
    const val DEFAULT_IDS = "google,play_store,wikipedia,google_maps,spotify,youtube"
    const val CUSTOM_PREFIX = "custom_"

    val BUILT_IN: List<SearchProvider> = listOf(
        SearchProvider(
            "google", "Google", "https://www.google.com/search?q=%s",
            "com.google.android.googlequicksearchbox", SearchProvider.AppIntent.WEB_SEARCH,
        ),
        SearchProvider(
            "play_store", "Play Store", "https://play.google.com/store/search?q=%s&c=apps",
            "com.android.vending", SearchProvider.AppIntent.VIEW_APP_URL, "market://search?q=%s&c=apps",
        ),
        SearchProvider(
            "wikipedia", "Wikipedia", "https://{lang}.wikipedia.org/w/index.php?search=%s",
            "org.wikipedia", SearchProvider.AppIntent.VIEW_WEB_URL,
        ),
        SearchProvider(
            "google_maps", "Google Maps", "https://www.google.com/maps/search/?api=1&query=%s",
            "com.google.android.apps.maps", SearchProvider.AppIntent.VIEW_APP_URL, "geo:0,0?q=%s",
        ),
        SearchProvider(
            "spotify", "Spotify", "https://open.spotify.com/search/%s",
            "com.spotify.music", SearchProvider.AppIntent.VIEW_APP_URL, "spotify:search:%s",
        ),
        SearchProvider(
            "youtube", "YouTube", "https://www.youtube.com/results?search_query=%s",
            "com.google.android.youtube", SearchProvider.AppIntent.SEARCH,
        ),
        SearchProvider("google_web", "Google (web)", "https://www.google.com/search?q=%s"),
        SearchProvider(
            "duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s",
            "com.duckduckgo.mobile.android", SearchProvider.AppIntent.VIEW_WEB_URL,
        ),
        SearchProvider(
            "youtube_music", "YouTube Music", "https://music.youtube.com/search?q=%s",
            "com.google.android.apps.youtube.music", SearchProvider.AppIntent.VIEW_WEB_URL,
        ),
    )

    fun builtIn(id: String): SearchProvider? = BUILT_IN.firstOrNull { it.id == id }

    /** Every provider (built-in then custom), for a settings list. */
    fun all(custom: List<SearchProvider>): List<SearchProvider> = BUILT_IN + custom

    /** Enabled providers in the stored order; unknown ids and duplicates are skipped. */
    fun enabled(ids: String, custom: List<SearchProvider>): List<SearchProvider> {
        val byId = all(custom).associateBy { it.id }
        return parseIds(ids).mapNotNull { byId[it] }
    }

    fun parseIds(ids: String): List<String> =
        ids.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun joinIds(ids: List<String>): String = ids.distinct().joinToString(",")

    /**
     * Substitutes the query into a template. Query strings get form encoding ("a+b"); when %s sits
     * in the path or a non-http deep link, spaces become %20 so the path stays valid.
     */
    fun fill(template: String, query: String, lang: String = "en"): String {
        val q = query.trim()
        val i = template.indexOf("%s")
        val queryPart = template.indexOf('?')
        val inQueryString = template.startsWith("http") && queryPart in 0 until i
        var enc = URLEncoder.encode(q, "UTF-8")
        if (!inQueryString) enc = enc.replace("+", "%20")
        return template.replace("{lang}", lang).replace("%s", enc)
    }

    // ---- custom providers ----

    /** A user template must be http(s) and contain the %s placeholder. */
    fun isValidTemplate(url: String): Boolean {
        val u = url.trim()
        return (u.startsWith("https://") || u.startsWith("http://")) && u.contains("%s") && !u.contains('\t') && !u.contains('\n')
    }

    /** Creates a custom provider with the next free id. */
    fun newCustom(existing: List<SearchProvider>, name: String, url: String): SearchProvider? {
        if (!isValidTemplate(url) || name.isBlank()) return null
        val used = existing.mapNotNull { it.id.removePrefix(CUSTOM_PREFIX).toIntOrNull() }.toSet()
        var n = 1
        while (n in used) n++
        return SearchProvider("$CUSTOM_PREFIX$n", name.trim().replace(Regex("[\\t\\n]"), " "), url.trim(), builtIn = false)
    }

    /** One provider per line: id TAB name TAB url. */
    fun encodeCustom(list: List<SearchProvider>): String =
        list.joinToString("\n") { "${it.id}\t${it.name}\t${it.webUrl}" }

    fun decodeCustom(s: String): List<SearchProvider> = s.lines().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size != 3 || !parts[0].startsWith(CUSTOM_PREFIX) || !isValidTemplate(parts[2])) return@mapNotNull null
        SearchProvider(parts[0], parts[1], parts[2], builtIn = false)
    }
}
