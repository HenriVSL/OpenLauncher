package org.openlauncher.search

import android.content.SharedPreferences
import org.openlauncher.data.BoolPref
import org.openlauncher.data.StringPref
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.search.logic.RecentSearches
import org.openlauncher.search.logic.SearchProvider
import org.openlauncher.search.logic.SearchProviders

/**
 * Search settings beyond [org.openlauncher.data.Prefs]. They live in the same settings file, so
 * backup/export includes them.
 */
object SearchExtraPrefs {
    /** Custom "Search with" providers, see [SearchProviders.encodeCustom]. */
    val CUSTOM_PROVIDERS = StringPref("search_custom_providers", "")
    /** Past provider searches for "Make shortcuts from my recent searches", see [RecentSearches]. */
    val RECENT_SEARCHES = StringPref("search_recent_searches", "")
    /** True once the Contacts permission prompt has been shown from the search window. */
    val CONTACTS_ASKED = BoolPref("search_contacts_asked", false)

    fun customProviders(sp: SharedPreferences): List<SearchProvider> = SearchProviders.decodeCustom(sp[CUSTOM_PROVIDERS])

    /**
     * Adds a custom provider from a URL template containing %s, enables it at the end of the
     * provider list and returns it; null for an invalid template. For the settings screen's Add.
     */
    fun addCustomProvider(sp: SharedPreferences, name: String, urlTemplate: String): SearchProvider? {
        val existing = customProviders(sp)
        val p = SearchProviders.newCustom(existing, name, urlTemplate) ?: return null
        sp.set(CUSTOM_PROVIDERS, SearchProviders.encodeCustom(existing + p))
        val ids = SearchProviders.parseIds(sp[org.openlauncher.data.Prefs.SEARCH_PROVIDERS])
        sp.set(org.openlauncher.data.Prefs.SEARCH_PROVIDERS, SearchProviders.joinIds(ids + p.id))
        return p
    }

    fun removeCustomProvider(sp: SharedPreferences, id: String) {
        sp.set(CUSTOM_PROVIDERS, SearchProviders.encodeCustom(customProviders(sp).filterNot { it.id == id }))
        val ids = SearchProviders.parseIds(sp[org.openlauncher.data.Prefs.SEARCH_PROVIDERS])
        sp.set(org.openlauncher.data.Prefs.SEARCH_PROVIDERS, SearchProviders.joinIds(ids - id))
    }

    fun recentSearches(sp: SharedPreferences): List<RecentSearches.Entry> = RecentSearches.decode(sp[RECENT_SEARCHES])

    fun addRecentSearch(sp: SharedPreferences, entry: RecentSearches.Entry) {
        sp.set(RECENT_SEARCHES, RecentSearches.encode(RecentSearches.add(recentSearches(sp), entry)))
    }

    fun clearRecentSearches(sp: SharedPreferences) = sp.set(RECENT_SEARCHES, "")
}
