package org.openlauncher.drawer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppMatcherTest {
    private val m = AppMatcher()

    @Test fun caseInsensitivePrefix() {
        assertEquals(AppMatcher.TIER_PREFIX, m.tier("Calendar", "CAL"))
    }

    @Test fun diacriticInsensitive() {
        assertEquals(AppMatcher.TIER_PREFIX, m.tier("Café Bazaar", "cafe"))
        assertEquals(AppMatcher.TIER_PREFIX, m.tier("Cafe", "café"))
        assertEquals(AppMatcher.TIER_PREFIX, m.tier("Ääniraita", "aani"))
        assertEquals(AppMatcher.TIER_PREFIX, m.tier("Straße", "strasse"))
        assertEquals(AppMatcher.TIER_PREFIX, m.tier("Øresund", "ores"))
    }

    @Test fun wordStartTier() {
        assertEquals(AppMatcher.TIER_WORD, m.tier("Google Maps", "maps"))
        assertEquals(AppMatcher.TIER_WORD, m.tier("WhatsApp", "app"))
        assertEquals(AppMatcher.TIER_WORD, m.tier("my-files", "fil"))
        assertEquals(AppMatcher.TIER_WORD, m.tier("Google Play Store", "pla sto"))
    }

    @Test fun substringTier() {
        assertEquals(AppMatcher.TIER_SUBSTRING, m.tier("Calculator", "cul"))
    }

    @Test fun compactPrefixIgnoresSpaces() {
        assertEquals(AppMatcher.TIER_PREFIX, m.tier("Play Store", "playstore"))
    }

    @Test fun noMatch() {
        assertNull(m.tier("Camera", "xyz"))
        assertNull(m.tier("Google Maps", "maps google"))
    }

    @Test fun rankingPrefixThenWordThenSubstringKeepingOrder() {
        val labels = listOf("Amazon Music", "Calculator", "Camera", "Maps", "Music", "YouTube Music", "Simulator")
        val out = m.filter(labels, "mu") { it }
        assertEquals(listOf("Music", "Amazon Music", "YouTube Music", "Simulator"), out)
    }

    @Test fun blankQueryReturnsAll() {
        val labels = listOf("b", "a")
        assertEquals(labels, m.filter(labels, "  ") { it })
    }

    @Test fun splitWordsCamelCaseAndPunctuation() {
        assertEquals(listOf("Whats", "App"), AppMatcher.splitWords("WhatsApp"))
        assertEquals(listOf("K", "9", "Mail"), AppMatcher.splitWords("K-9 Mail"))
        assertEquals(listOf("You", "Tube"), AppMatcher.splitWords("YouTube"))
        assertEquals(listOf("GMAIL"), AppMatcher.splitWords("GMAIL"))
    }
}
