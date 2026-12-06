package org.openlauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.search.logic.Matcher
import org.openlauncher.search.logic.Matcher.Quality

class MatcherTest {
    private fun q(query: String, label: String) = Matcher.match(query, label)?.quality

    @Test fun exactAndPrefix() {
        assertEquals(Quality.EXACT, q("calculator", "Calculator"))
        assertEquals(Quality.PREFIX, q("cal", "Calculator"))
        assertEquals(listOf(0, 1, 2), Matcher.match("cal", "Calculator")!!.indices)
    }

    @Test fun wordPrefixAndCamelCase() {
        assertEquals(Quality.WORD_PREFIX, q("maps", "Google Maps"))
        assertEquals(listOf(7, 8, 9, 10), Matcher.match("maps", "Google Maps")!!.indices)
        assertEquals(Quality.WORD_PREFIX, q("app", "WhatsApp"))
        assertEquals(Quality.WORD_PREFIX, q("store", "Play-Store"))
    }

    @Test fun multiWordQuery() {
        val m = Matcher.match("goo ma", "Google Maps")!!
        assertEquals(Quality.WORD_PREFIX, m.quality)
        assertEquals(listOf(0, 1, 2, 7, 8), m.indices)
        assertNull(Matcher.match("maps goo", "Google Maps"))
    }

    @Test fun initials() {
        assertEquals(Quality.INITIALS, q("gm", "Google Maps"))
        assertEquals(listOf(0, 7), Matcher.match("gm", "Google Maps")!!.indices)
        assertEquals(Quality.INITIALS, q("ytm", "YouTube Music"))
    }

    @Test fun substringAndSubsequence() {
        assertEquals(Quality.SUBSTRING, q("lend", "Calendar"))
        assertEquals(Quality.SUBSEQUENCE, q("gml", "Gmail"))
        assertEquals(listOf(0, 1, 4), Matcher.match("gml", "Gmail")!!.indices)
        // A subsequence must start at a word start.
        assertNull(q("ml", "Gmail"))
        assertNull(q("xyz", "Calculator"))
    }

    @Test fun caseAndDiacriticsInsensitive() {
        assertEquals(Quality.EXACT, q("CAFE", "Café"))
        assertEquals(Quality.PREFIX, q("kas", "Kässä"))
        assertEquals(Quality.PREFIX, q("Kä", "kassa"))
    }

    @Test fun blankQueryMatchesNothing() {
        assertNull(Matcher.match("", "Calculator"))
        assertNull(Matcher.match("   ", "Calculator"))
        assertTrue(Matcher.rank("  ", listOf("a"), { it }).isEmpty())
    }

    @Test fun rankByQualityThenUsageThenLength() {
        val apps = listOf("Calendar", "Calculator", "Local Cal", "Decal", "Call Recorder")
        val usage = mapOf("Calendar" to 1.0, "Calculator" to 5.0)
        val ranked = Matcher.rank("cal", apps, { it }, { usage[it] ?: 0.0 }).map { it.item }
        // Prefix matches first (by usage, then shorter), then word prefix, then substring.
        assertEquals(listOf("Calculator", "Calendar", "Call Recorder", "Local Cal", "Decal"), ranked)
    }

    @Test fun rankTiesAlphabetical() {
        val ranked = Matcher.rank("c", listOf("Cb", "Ca"), { it }).map { it.item }
        assertEquals(listOf("Ca", "Cb"), ranked)
    }

    @Test fun completion() {
        assertEquals("culator", Matcher.completion("cal", "Calculator"))
        assertEquals("culator", Matcher.completion("CAL", "Calculator"))
        assertNull(Matcher.completion("maps", "Google Maps"))
        assertNull(Matcher.completion("", "Calculator"))
        assertNull(Matcher.completion("calculator", "Calculator"))
    }

    @Test fun wordStarts() {
        assertEquals(listOf(0, 7), Matcher.wordStarts("Google Maps"))
        assertEquals(listOf(0, 5), Matcher.wordStarts("WhatsApp"))
        assertEquals(listOf(0, 4), Matcher.wordStarts("Fit 2"))
    }
}
