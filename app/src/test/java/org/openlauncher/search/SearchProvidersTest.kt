package org.openlauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.Prefs
import org.openlauncher.search.logic.SearchProviders

class SearchProvidersTest {
    @Test fun defaultIdsMatchPrefsAndResolve() {
        assertEquals(Prefs.SEARCH_PROVIDERS.default, SearchProviders.DEFAULT_IDS)
        val enabled = SearchProviders.enabled(SearchProviders.DEFAULT_IDS, emptyList())
        assertEquals(listOf("Google", "Play Store", "Wikipedia", "Google Maps", "Spotify", "YouTube"), enabled.map { it.name })
    }

    @Test fun builtInsHaveUniqueIdsAndTemplates() {
        val ids = SearchProviders.BUILT_IN.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(SearchProviders.BUILT_IN.all { it.webUrl.contains("%s") })
        for (id in listOf("google_web", "duckduckgo", "youtube_music")) assertNotNull(SearchProviders.builtIn(id))
    }

    @Test fun orderUnknownAndDuplicates() {
        val enabled = SearchProviders.enabled("youtube, nope ,google,youtube,", emptyList())
        assertEquals(listOf("youtube", "google"), enabled.map { it.id })
    }

    @Test fun fillEncodesQuery() {
        assertEquals("https://www.google.com/search?q=hello+world%26more", SearchProviders.fill("https://www.google.com/search?q=%s", "hello world&more"))
        assertEquals("https://open.spotify.com/search/daft%20punk", SearchProviders.fill("https://open.spotify.com/search/%s", "daft punk"))
        assertEquals("spotify:search:daft%20punk", SearchProviders.fill("spotify:search:%s", " daft punk "))
        assertEquals("https://fi.wikipedia.org/w/index.php?search=%C3%A4", SearchProviders.builtIn("wikipedia")!!.webUrlFor("ä", "fi"))
    }

    @Test fun customProviders() {
        assertTrue(SearchProviders.isValidTemplate("https://example.com/?q=%s"))
        assertFalse(SearchProviders.isValidTemplate("https://example.com/"))
        assertFalse(SearchProviders.isValidTemplate("javascript:%s"))
        val a = SearchProviders.newCustom(emptyList(), "Ex", "https://example.com/?q=%s")!!
        assertEquals("custom_1", a.id)
        val b = SearchProviders.newCustom(listOf(a), "Ex2", "https://ex2.com/s/%s")!!
        assertEquals("custom_2", b.id)
        assertNull(SearchProviders.newCustom(listOf(a), "", "https://ex2.com/s/%s"))
        val decoded = SearchProviders.decodeCustom(SearchProviders.encodeCustom(listOf(a, b)))
        assertEquals(listOf(a, b), decoded)
        assertEquals(listOf("custom_2", "google"), SearchProviders.enabled("custom_2,google", decoded).map { it.id })
        assertTrue(SearchProviders.decodeCustom("garbage\nx\ty").isEmpty())
    }
}
