package org.openlauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.PaletteSource
import org.openlauncher.data.ThemeMode
import org.openlauncher.data.TriState
import org.openlauncher.settings.FeedTheme

/** Pure helpers used when applying the engine to launcher surfaces. */
class ThemeIntegrationTest {

    private val palettes = CorePalette.fromSeed(0xFF3F6FD8.toInt())

    private fun state(mode: ThemeMode, overrides: Map<ThemeSurface, SurfaceOverrides> = emptyMap()) = ThemeState.compute(
        ThemeInputs(PaletteSource.CUSTOM, 0xFF3F6FD8.toInt(), palettes, mode, false, null, 600, 1140, 420, FeedTheme.FOLLOW_LAUNCHER, TriState.AUTO, overrides),
    )

    @Test
    fun homeBarsFollowDarkIconsWhenTransparent() {
        assertEquals(BarIcons(true, true), SystemBarLogic.barIcons(null, homeDarkIcons = true, transparentStatus = true, transparentNav = true))
        assertEquals(BarIcons(false, false), SystemBarLogic.barIcons(null, homeDarkIcons = false, transparentStatus = true, transparentNav = true))
    }

    @Test
    fun blackHomeBarsGetLightIcons() {
        assertEquals(BarIcons(false, true), SystemBarLogic.barIcons(null, homeDarkIcons = true, transparentStatus = false, transparentNav = true))
        assertEquals(BarIcons(true, false), SystemBarLogic.barIcons(null, homeDarkIcons = true, transparentStatus = true, transparentNav = false))
    }

    @Test
    fun surfaceOnTopDecidesBothBars() {
        // The black bars sit under the drawer/search/folder layers, so only the surface counts.
        assertEquals(BarIcons(true, true), SystemBarLogic.barIcons(true, homeDarkIcons = false, transparentStatus = false, transparentNav = false))
        assertEquals(BarIcons(false, false), SystemBarLogic.barIcons(false, homeDarkIcons = true, transparentStatus = true, transparentNav = true))
    }

    @Test
    fun folderScrimIsTheFolderSurfaceAndOpaqueEnoughForBarTint() {
        val folder = state(ThemeMode.LIGHT).colors(ThemeSurface.FOLDER)
        val scrim = SystemBarLogic.folderScrim(folder)
        assertEquals(ColorScience.opaque(folder.surface), ColorScience.opaque(scrim))
        assertTrue(ColorScience.alpha(scrim) > 128)
        // Light surface → dark icons over the scrim, as SystemBars picks (!isDark).
        assertFalse(folder.isDark)
    }

    @Test
    fun settingsThemeFollowsModeOrCustomSurface() {
        assertFalse(ThemeContexts.settingsDark(state(ThemeMode.LIGHT)))
        assertTrue(ThemeContexts.settingsDark(state(ThemeMode.DARK)))
        // A dark custom Settings surface switches the settings app to its dark theme (light text) ...
        val darkSurface = mapOf(ThemeSurface.SETTINGS to SurfaceOverrides(surface = 0xFF101418.toInt()))
        assertTrue(ThemeContexts.settingsDark(state(ThemeMode.LIGHT, darkSurface)))
        // ... and a light one to the light theme, whatever Style → Mode says.
        val lightSurface = mapOf(ThemeSurface.SETTINGS to SurfaceOverrides(surface = 0xFFF5F0E6.toInt()))
        assertFalse(ThemeContexts.settingsDark(state(ThemeMode.DARK, lightSurface)))
    }

    @Test
    fun translucentSurfaceBlendsWithWallpaperForBarIcons() {
        // Opaque: the surface alone decides.
        assertTrue(SystemBarLogic.darkIconsOver(98.0, 255, false))
        assertFalse(SystemBarLogic.darkIconsOver(6.0, 255, true))
        // Fully transparent: the wallpaper decides; unknown → light icons.
        assertTrue(SystemBarLogic.darkIconsOver(6.0, 0, true))
        assertFalse(SystemBarLogic.darkIconsOver(98.0, 0, null))
        // Feed default (50 %): a light feed stays light even over a dark or unknown wallpaper,
        // a dark feed stays dark over a light one.
        assertTrue(SystemBarLogic.darkIconsOver(98.0, 128, false))
        assertTrue(SystemBarLogic.darkIconsOver(98.0, 128, null))
        assertFalse(SystemBarLogic.darkIconsOver(6.0, 128, true))
    }

    @Test
    fun formatMinutes() {
        assertEquals("07:05", ThemeModeLogic.formatMinutes(425))
        assertEquals("00:00", ThemeModeLogic.formatMinutes(24 * 60))
    }
}
