package org.openlauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.PaletteSource
import org.openlauncher.data.ThemeMode
import org.openlauncher.data.TriState
import org.openlauncher.settings.FeedTheme

class ThemeLogicTest {

    private fun dark(mode: ThemeMode, system: Boolean = false, wallpaperLight: Boolean? = null, now: Int = 12 * 60) =
        ThemeModeLogic.isDark(mode, system, wallpaperLight, now, 19 * 60, 7 * 60)

    @Test
    fun modes() {
        assertTrue(dark(ThemeMode.FOLLOW_SYSTEM, system = true))
        assertFalse(dark(ThemeMode.FOLLOW_SYSTEM, system = false))
        assertFalse(dark(ThemeMode.LIGHT, system = true))
        assertTrue(dark(ThemeMode.DARK))
        assertTrue(dark(ThemeMode.AUTO, wallpaperLight = false))
        assertFalse(dark(ThemeMode.AUTO, system = true, wallpaperLight = true))
        assertTrue(dark(ThemeMode.AUTO, system = true, wallpaperLight = null))
        assertFalse(dark(ThemeMode.SCHEDULE, now = 12 * 60))
        assertTrue(dark(ThemeMode.SCHEDULE, now = 23 * 60))
        assertTrue(dark(ThemeMode.SCHEDULE, now = 19 * 60))
        assertFalse(dark(ThemeMode.SCHEDULE, now = 7 * 60))
    }

    @Test
    fun darkWindow() {
        assertTrue(ThemeModeLogic.inDarkWindow(600, 540, 1020))
        assertFalse(ThemeModeLogic.inDarkWindow(1020, 540, 1020))
        assertTrue(ThemeModeLogic.inDarkWindow(30, 1200, 60))
        assertFalse(ThemeModeLogic.inDarkWindow(500, 500, 500))
    }

    @Test
    fun nextBoundary() {
        val min = 60_000L
        assertEquals(7 * 60 * min, ThemeModeLogic.millisToNextBoundary(12 * 60 * min, 19 * 60, 7 * 60))
        assertEquals(8 * 60 * min, ThemeModeLogic.millisToNextBoundary(23 * 60 * min, 19 * 60, 7 * 60))
        assertEquals(30_000L, ThemeModeLogic.millisToNextBoundary(19 * 60 * min - 30_000, 19 * 60, 7 * 60))
        // Exactly on a boundary: the other one is next.
        assertEquals(12 * 60 * min, ThemeModeLogic.millisToNextBoundary(7 * 60 * min, 19 * 60, 7 * 60))
        assertNull(ThemeModeLogic.millisToNextBoundary(0, 300, 300))
    }

    @Test
    fun feedAndStatusBar() {
        assertTrue(ThemeModeLogic.feedDark(FeedTheme.FOLLOW_LAUNCHER, true))
        assertFalse(ThemeModeLogic.feedDark(FeedTheme.LIGHT, true))
        assertTrue(ThemeModeLogic.feedDark(FeedTheme.DARK, false))
        assertTrue(ThemeModeLogic.darkStatusBarIcons(TriState.AUTO, true))
        assertFalse(ThemeModeLogic.darkStatusBarIcons(TriState.AUTO, false))
        assertFalse(ThemeModeLogic.darkStatusBarIcons(TriState.AUTO, null))
        assertTrue(ThemeModeLogic.darkStatusBarIcons(TriState.ON, false))
        assertFalse(ThemeModeLogic.darkStatusBarIcons(TriState.OFF, true))
    }

    private val palettes = CorePalette.fromSeed(0xFF3F6FD8.toInt())

    private fun state(
        mode: ThemeMode = ThemeMode.LIGHT,
        feed: FeedTheme = FeedTheme.FOLLOW_LAUNCHER,
        overrides: Map<ThemeSurface, SurfaceOverrides> = emptyMap(),
    ) = ThemeState.compute(
        ThemeInputs(PaletteSource.CUSTOM, 0xFF3F6FD8.toInt(), palettes, mode, false, null, 600, 1140, 420, feed, TriState.AUTO, overrides),
    )

    @Test
    fun paletteDefaultsPerSurface() {
        val s = state()
        val light = s.light
        assertEquals(light.surface, s.colors(ThemeSurface.DRAWER).surface)
        assertEquals(light.surfaceContainer, s.colors(ThemeSurface.POPUP).surface)
        assertEquals(light.surfaceContainerHigh, s.colors(ThemeSurface.SEARCHBAR_DESKTOP).surface)
        assertEquals(light.primary, s.colors(ThemeSurface.FOLDER).accent)
        assertEquals(light.onPrimary, s.colors(ThemeSurface.FOLDER).onAccent)
        assertEquals(255, s.colors(ThemeSurface.DRAWER).alpha)
        for (surface in ThemeSurface.entries) assertFalse(s.colors(surface).isDark)
        assertTrue(state(mode = ThemeMode.DARK).colors(ThemeSurface.DRAWER).isDark)
    }

    @Test
    fun feedThemeOverridesLauncherMode() {
        val s = state(mode = ThemeMode.LIGHT, feed = FeedTheme.DARK)
        assertTrue(s.colors(ThemeSurface.FEED).isDark)
        assertTrue(s.colors(ThemeSurface.SEARCHBAR_FEED).isDark)
        assertFalse(s.colors(ThemeSurface.DRAWER).isDark)
    }

    @Test
    fun transparencyAppliesToBackgroundOnly() {
        val s = state(overrides = mapOf(ThemeSurface.FEED to SurfaceOverrides(transparency = 50)))
        val c = s.colors(ThemeSurface.FEED)
        assertEquals(128, c.alpha)
        assertEquals(c.surface and 0xFFFFFF, c.background and 0xFFFFFF)
        assertEquals(255, ColorScience.alpha(c.surface))
        // A custom colour's own alpha multiplies with the transparency.
        val half = SurfaceOverrides(surface = 0x80FF0000.toInt(), transparency = 50)
        assertEquals(64, state(overrides = mapOf(ThemeSurface.POPUP to half)).colors(ThemeSurface.POPUP).alpha)
    }

    @Test
    fun customColoursWinAndStayReadable() {
        val red = 0xFFD32F2F.toInt()
        val c = state(overrides = mapOf(ThemeSurface.DRAWER to SurfaceOverrides(surface = 0xFF101010.toInt(), accent = red))).colors(ThemeSurface.DRAWER)
        assertEquals(0xFF101010.toInt(), c.surface)
        assertEquals(red, c.accent)
        assertTrue(c.customSurface && c.customAccent && !c.customText)
        assertTrue(c.isDark)
        assertTrue(ColorScience.contrast(c.text, c.surface) >= 4.5)
        assertTrue(ColorScience.contrast(c.secondaryText, c.surface) >= 4.5)
        assertTrue(ColorScience.contrast(c.onAccent, c.accent) >= 4.5)

        val text = state(overrides = mapOf(ThemeSurface.POPUP to SurfaceOverrides(text = 0xFF00FF00.toInt()))).colors(ThemeSurface.POPUP)
        assertEquals(0xFF00FF00.toInt(), text.text)
    }

    @Test
    fun midToneCustomSurfaceStillReadable() {
        for (bg in listOf(0xFF777777, 0xFF3F6FD8, 0xFFFF9800, 0xFF00897B, 0xFFE91E63).map { it.toInt() }) {
            val c = state(overrides = mapOf(ThemeSurface.HOME to SurfaceOverrides(surface = bg))).colors(ThemeSurface.HOME)
            assertTrue(ColorScience.contrast(c.text, c.surface) >= 4.5)
            assertTrue(ColorScience.contrast(c.accent, c.surface) >= 3.0)
        }
    }
}
