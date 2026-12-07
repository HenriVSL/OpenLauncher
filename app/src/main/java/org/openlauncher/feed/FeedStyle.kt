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

/**
 * Colours of the feed page and of cards on any surface, from the theming engine (Style → Feed:
 * palette or custom surface / text / accent, and transparency).
 */
data class CardStyle(
    val text: Int,
    val textSecondary: Int,
    val accent: Int,
    /** Card panel fill. */
    val cardBackground: Int,
    val cornerRadiusDp: Int = 20,
)

data class FeedColors(
    /** Page background with Style → Feed transparency applied. */
    val background: Int,
    val surfaceOpaque: Int,
    val card: CardStyle,
    val searchBarSurface: Int,
    val searchBarText: Int,
    val searchBarIcon: Int,
    /** Whether status-bar icons should be dark over the feed. */
    val wantsLightBars: Boolean = false,
) {
    companion object {
        /**
         * Feed colours from the theming engine (Style → Feed and Feed search bar; Feed → Theme is
         * already applied to both). [themed] and [prefs] are kept for callers; only the engine is read.
         */
        fun resolve(themed: Context, @Suppress("UNUSED_PARAMETER") prefs: SharedPreferences): FeedColors {
            val state = LauncherTheme.get(themed).current()
            val c = state.colors(ThemeSurface.FEED)
            val bar = state.colors(ThemeSurface.SEARCHBAR_FEED)
            // Cards stay readable over a see-through page.
            val cardAlpha = maxOf(c.alpha, CARD_MIN_ALPHA)
            return FeedColors(
                background = c.background,
                surfaceOpaque = c.surface,
                card = CardStyle(c.text, c.secondaryText, c.accent, ColorScience.withAlpha(c.container, cardAlpha)),
                searchBarSurface = bar.background,
                searchBarText = bar.secondaryText,
                searchBarIcon = bar.secondaryText,
                wantsLightBars = c.darkSystemBarIcons(state.wallpaperLight),
            )
        }

        /** Card colours for another surface (e.g. [ThemeSurface.DRAWER]); the context is only used to reach the engine. */
        fun cardStyleFor(context: Context, surface: ThemeSurface = ThemeSurface.DRAWER): CardStyle {
            val c = LauncherTheme.get(context).colors(surface)
            return CardStyle(text = c.text, textSecondary = c.secondaryText, accent = c.accent, cardBackground = c.container)
        }

        private const val CARD_MIN_ALPHA = 0xD9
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
