package org.openlauncher.feed

import android.content.Context
import android.content.SharedPreferences
import org.openlauncher.data.get
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.theme.ColorScience
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.theme.ThemeModeLogic
import org.openlauncher.theme.ThemeSurface

/** Colours of the feed page from the theming engine (Style → Feed and Style → Feed search bar). */
data class FeedColors(
    /** Page background with Style → Feed transparency applied. */
    val background: Int,
    val text: Int,
    val textSecondary: Int,
    val accent: Int,
    /** Fill of the Add widget button. */
    val buttonBackground: Int,
    val searchBarSurface: Int,
    val searchBarText: Int,
    val searchBarIcon: Int,
    /** Whether status-bar icons should be dark over the feed. */
    val wantsLightBars: Boolean = false,
) {
    companion object {
        /** Feed colours from the theming engine; Feed → Theme is already applied to [themed]. */
        fun resolve(themed: Context): FeedColors {
            val state = LauncherTheme.get(themed).current()
            val c = state.colors(ThemeSurface.FEED)
            val bar = state.colors(ThemeSurface.SEARCHBAR_FEED)
            return FeedColors(
                background = c.background,
                text = c.text,
                textSecondary = c.secondaryText,
                accent = c.accent,
                // Stays readable over a see-through page.
                buttonBackground = ColorScience.withAlpha(c.container, maxOf(c.alpha, BUTTON_MIN_ALPHA)),
                searchBarSurface = bar.background,
                searchBarText = bar.secondaryText,
                searchBarIcon = bar.secondaryText,
                wantsLightBars = c.darkSystemBarIcons(state.wallpaperLight),
            )
        }

        private const val BUTTON_MIN_ALPHA = 0xD9
    }
}

object FeedTheming {

    /** Feed → Theme resolved by the theming engine (follow Style → Mode, or fixed light/dark). True for dark. */
    fun isNight(context: Context, prefs: SharedPreferences): Boolean =
        ThemeModeLogic.feedDark(prefs[SettingsExtraPrefs.FEED_THEME], LauncherTheme.get(context).current().isDark)

    /**
     * A Material3 context for [night] with the Style palette, still backed by [base] (the Launcher
     * activity) so views can start activities and anchor popups.
     */
    fun themedContext(base: Context, night: Boolean): Context = ThemeContexts.wrap(base, dark = night)
}
