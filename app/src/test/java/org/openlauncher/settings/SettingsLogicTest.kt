package org.openlauncher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.Prefs
import org.openlauncher.data.ThemeMode
import org.openlauncher.settings.ThemeModeResolver.Night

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

    @Test fun customEntriesSurviveCommas() {
        val c = SearchProviderList.custom("A, B", "https://x.org/s?q=%s&t=1,2")
        val pref = SearchProviderList.format(listOf("google", c))
        assertEquals(2, pref.split(',').size)
        val back = SearchProviderList.parse(pref)
        assertEquals(listOf("google", c), back)
        assertEquals(SearchProviderList.Custom("A, B", "https://x.org/s?q=%s&t=1,2"), SearchProviderList.parseCustom(back[1]))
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
        assertNull(SearchProviderList.parseCustom("google"))
        assertNull(SearchProviderList.parseCustom("custom:|x"))
    }

    @Test fun duplicatesAndBlanksDropped() {
        assertEquals(listOf("google"), SearchProviderList.parse("google,,google, "))
    }
}

class ThemeModeResolverTest {
    @Test fun fixedModes() {
        assertEquals(Night.FOLLOW_SYSTEM, ThemeModeResolver.resolve(ThemeMode.FOLLOW_SYSTEM, true, 0, 0, 0))
        assertEquals(Night.LIGHT, ThemeModeResolver.resolve(ThemeMode.LIGHT, false, 0, 0, 0))
        assertEquals(Night.DARK, ThemeModeResolver.resolve(ThemeMode.DARK, true, 0, 0, 0))
    }

    @Test fun autoFollowsWallpaper() {
        assertEquals(Night.LIGHT, ThemeModeResolver.resolve(ThemeMode.AUTO, true, 0, 0, 0))
        assertEquals(Night.DARK, ThemeModeResolver.resolve(ThemeMode.AUTO, false, 0, 0, 0))
        assertEquals(Night.FOLLOW_SYSTEM, ThemeModeResolver.resolve(ThemeMode.AUTO, null, 0, 0, 0))
    }

    @Test fun scheduleWrapsMidnight() {
        val start = 19 * 60; val end = 7 * 60
        assertEquals(Night.DARK, ThemeModeResolver.resolve(ThemeMode.SCHEDULE, null, 23 * 60, start, end))
        assertEquals(Night.DARK, ThemeModeResolver.resolve(ThemeMode.SCHEDULE, null, 3 * 60, start, end))
        assertEquals(Night.LIGHT, ThemeModeResolver.resolve(ThemeMode.SCHEDULE, null, 12 * 60, start, end))
        assertEquals(Night.LIGHT, ThemeModeResolver.resolve(ThemeMode.SCHEDULE, null, end, start, end))
        assertTrue(ThemeModeResolver.inWindow(600, 540, 720))
        assertFalse(ThemeModeResolver.inWindow(800, 540, 720))
        assertFalse(ThemeModeResolver.inWindow(5, 60, 60))
    }

    @Test fun formatMinutes() { assertEquals("07:05", ThemeModeResolver.formatMinutes(425)) }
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
