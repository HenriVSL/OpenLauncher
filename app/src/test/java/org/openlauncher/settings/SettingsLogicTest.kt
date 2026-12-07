package org.openlauncher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.Prefs

class SearchProviderListTest {
    @Test fun defaultPrefParsesToBuiltIns() {
        val ids = SearchProviderList.parse(Prefs.SEARCH_PROVIDERS.default)
        assertEquals(6, ids.size)
        assertTrue(SearchProviderList.BUILT_IN.containsAll(ids))
    }

    @Test fun editorShowsDisabledBuiltInsAfterEnabled() {
        val e = SearchProviderList.editorEntries("youtube,google")
        assertEquals(listOf("youtube", "google"), e.take(2).map { it.id })
        assertTrue(e.take(2).all { it.enabled })
        assertEquals(SearchProviderList.BUILT_IN.size, e.size)
        assertFalse(e.drop(2).any { it.enabled })
    }

    @Test fun customProvidersUseSearchIds() {
        // Enabled custom ids keep their place; disabled ones follow the built-ins; unknown ids drop.
        val e = SearchProviderList.editorEntries("custom_2,google,custom_9", listOf("custom_1", "custom_2"))
        assertEquals(listOf("custom_2", "google"), e.take(2).map { it.id })
        assertTrue(e[0].isCustom)
        assertEquals(SearchProviderList.Entry("custom_1", false), e.last())
        assertFalse(e.any { it.id == "custom_9" })
        assertEquals("custom_2,google", SearchProviderList.toPref(e))
    }

    @Test fun toPrefKeepsOnlyEnabledInOrder() {
        val entries = listOf(
            SearchProviderList.Entry("wikipedia", true),
            SearchProviderList.Entry("google", false),
            SearchProviderList.Entry("duckduckgo", true),
        )
        assertEquals("wikipedia,duckduckgo", SearchProviderList.toPref(entries))
    }

    @Test fun move() {
        assertEquals(listOf("b", "c", "a"), SearchProviderList.move(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("a", "b"), SearchProviderList.move(listOf("a", "b"), 0, 5))
    }

    @Test fun templateValidation() {
        assertTrue(SearchProviderList.isValidTemplate("https://e.com/?q=%s"))
        assertFalse(SearchProviderList.isValidTemplate("https://e.com/"))
        assertFalse(SearchProviderList.isValidTemplate("ftp://e.com/%s"))
    }

    @Test fun duplicatesAndBlanksDropped() {
        assertEquals(listOf("google"), SearchProviderList.parse("google,,google, "))
    }
}

class ColorMathTest {
    @Test fun hexRoundTrip() {
        assertEquals(0xFF3F6FD8.toInt(), ColorMath.parseHex("#3F6FD8"))
        assertEquals(0x803F6FD8.toInt(), ColorMath.parseHex("803f6fd8"))
        assertEquals(0xFFFFAA00.toInt(), ColorMath.parseHex("#fa0"))
        assertNull(ColorMath.parseHex("#12345"))
        assertNull(ColorMath.parseHex("zzzzzz"))
        assertEquals("#3F6FD8", ColorMath.toHex(0xFF3F6FD8.toInt(), false))
        assertEquals("#663F6FD8", ColorMath.toHex(0x663F6FD8, true))
    }

    @Test fun hsvRoundTrip() {
        for (c in listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF3F6FD8.toInt(), 0xFF808080.toInt(), 0xFF000000.toInt())) {
            val hsv = ColorMath.toHsv(c)
            assertEquals(c, ColorMath.fromHsv(hsv[0], hsv[1], hsv[2]))
        }
    }

    @Test fun transparency() {
        assertEquals(0, ColorMath.transparencyOf(0xFF000000.toInt()))
        assertEquals(100, ColorMath.transparencyOf(0x00000000))
        assertEquals(255, ColorMath.alphaForTransparency(0))
        assertEquals(0, ColorMath.alphaForTransparency(100))
        assertEquals(60, ColorMath.transparencyOf(ColorMath.withAlpha(0, ColorMath.alphaForTransparency(60))))
    }

    @Test fun swatchGridIsSixWide() {
        val rows = ColorMath.swatches()
        assertTrue(rows.size > 6)
        assertTrue(rows.all { it.size == 6 })
        assertTrue(rows.flatten().all { ColorMath.alpha(it) == 255 })
    }
}
