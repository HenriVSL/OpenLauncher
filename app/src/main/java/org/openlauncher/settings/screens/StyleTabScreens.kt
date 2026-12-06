package org.openlauncher.settings.screens

import org.openlauncher.R
import org.openlauncher.data.PaletteSource
import org.openlauncher.data.Prefs
import org.openlauncher.data.ThemeMode
import org.openlauncher.data.get
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.settings.StyleSurface
import org.openlauncher.settings.framework.ScreenScope
import org.openlauncher.settings.framework.visibleWhen
import org.openlauncher.settings.screens.SettingsScreens as S

/** The Style (appearance) tab: palette, light/dark mode and per-surface colour pages. */
object StyleTabScreens {

    fun root(s: ScreenScope) = with(s) {
        header(R.string.settings_palette_header)
        choice(Prefs.STYLE_PALETTE, R.string.settings_palette, R.array.settings_palette_entries)
        color(Prefs.STYLE_SEED_COLOR, R.string.settings_seed_color, allowSystem = false)
            .visibleWhen { prefs[Prefs.STYLE_PALETTE] == PaletteSource.CUSTOM }
        choice(Prefs.STYLE_MODE, R.string.settings_theme_mode, R.array.settings_theme_mode_entries)
        val scheduled = { prefs[Prefs.STYLE_MODE] == ThemeMode.SCHEDULE }
        time(SettingsExtraPrefs.STYLE_SCHEDULE_DARK_START, R.string.settings_schedule_start).visibleWhen(scheduled)
        time(SettingsExtraPrefs.STYLE_SCHEDULE_DARK_END, R.string.settings_schedule_end).visibleWhen(scheduled)

        header(R.string.settings_colors)
        for (surface in StyleSurface.entries) nav(titleOf(surface), S.STYLE_PREFIX + surface.key)
    }

    fun titleOf(s: StyleSurface): Int = when (s) {
        StyleSurface.SETTINGS -> R.string.settings_surface_settings
        StyleSurface.HOME -> R.string.settings_home_screen
        StyleSurface.DRAWER -> R.string.settings_app_drawer
        StyleSurface.FOLDER -> R.string.settings_folders
        StyleSurface.POPUP -> R.string.settings_popup_menu
        StyleSurface.FEED -> R.string.settings_feed
        StyleSurface.SEARCHBAR_DESKTOP -> R.string.settings_searchbar_desktop
        StyleSurface.SEARCHBAR_DRAWER -> R.string.settings_searchbar_drawer
        StyleSurface.SEARCHBAR_FEED -> R.string.settings_searchbar_feed
    }

    val all: List<Screen> = StyleSurface.entries.map { surface ->
        Screen(S.STYLE_PREFIX + surface.key, titleOf(surface), build = { surfacePage(surface) })
    }

    private fun ScreenScope.surfacePage(surface: StyleSurface) {
        add(SurfacePreviewRow(surface))
        color(SettingsExtraPrefs.surfaceColor(surface), R.string.settings_color_surface)
        color(SettingsExtraPrefs.textColor(surface), R.string.settings_color_text)
        color(SettingsExtraPrefs.accentColor(surface), R.string.settings_color_accent)
        percent(SettingsExtraPrefs.transparency(surface), R.string.settings_transparency)
        if (surface == StyleSurface.HOME) {
            info(R.string.settings_home_colors_info)
        }
        info(R.string.settings_colors_info)
    }
}
