package org.openlauncher.theme

import org.openlauncher.data.PaletteSource
import org.openlauncher.data.ThemeMode
import org.openlauncher.data.TriState
import org.openlauncher.settings.FeedTheme

/** Everything the engine reads, gathered so [ThemeState.compute] stays pure and testable. */
data class ThemeInputs(
    val source: PaletteSource,
    /** Seed actually used (custom colour, wallpaper colour or the default); informative for SYSTEM on 31+. */
    val seed: Int,
    val palettes: CorePalette,
    val mode: ThemeMode,
    val systemDark: Boolean,
    /** null = unknown (no WallpaperColors before API 27, live wallpaper without colours…). */
    val wallpaperLight: Boolean?,
    val nowMinutes: Int,
    val darkStart: Int,
    val darkEnd: Int,
    val feedTheme: FeedTheme,
    val darkIconsChoice: TriState,
    val overrides: Map<ThemeSurface, SurfaceOverrides>,
)

/** A resolved theme. Immutable; [LauncherTheme] publishes a new one whenever an input changes. */
data class ThemeState(
    val source: PaletteSource,
    val seed: Int,
    /** Launcher-wide dark mode after Style → Mode. */
    val isDark: Boolean,
    val wallpaperLight: Boolean?,
    /** Look & feel → Dark icons resolved for the home screen (true = dark status/nav bar icons). */
    val darkStatusBarIcons: Boolean,
    val light: ColorScheme,
    val dark: ColorScheme,
    private val surfaces: Map<ThemeSurface, SurfaceColors>,
) {
    /** The launcher-wide scheme for the current mode. */
    val scheme: ColorScheme get() = if (isDark) dark else light

    fun colors(surface: ThemeSurface): SurfaceColors = surfaces.getValue(surface)

    companion object {
        fun compute(i: ThemeInputs): ThemeState {
            val dark = ThemeModeLogic.isDark(i.mode, i.systemDark, i.wallpaperLight, i.nowMinutes, i.darkStart, i.darkEnd)
            val feedDark = ThemeModeLogic.feedDark(i.feedTheme, dark)
            val light = ColorScheme.from(i.palettes, dark = false)
            val darkScheme = ColorScheme.from(i.palettes, dark = true)
            val surfaces = ThemeSurface.entries.associateWith { s ->
                val surfaceDark = when (s) {
                    ThemeSurface.FEED, ThemeSurface.SEARCHBAR_FEED -> feedDark
                    else -> dark
                }
                SurfaceResolver.resolve(s, if (surfaceDark) darkScheme else light, i.overrides[s] ?: SurfaceOverrides())
            }
            return ThemeState(
                source = i.source,
                seed = i.seed,
                isDark = dark,
                wallpaperLight = i.wallpaperLight,
                darkStatusBarIcons = ThemeModeLogic.darkStatusBarIcons(i.darkIconsChoice, i.wallpaperLight),
                light = light,
                dark = darkScheme,
                surfaces = surfaces,
            )
        }
    }
}
