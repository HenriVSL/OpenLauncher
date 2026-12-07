package org.openlauncher.feed

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import org.openlauncher.R
import org.openlauncher.data.Prefs
import org.openlauncher.data.ThemeMode
import org.openlauncher.data.get
import org.openlauncher.settings.FeedTheme
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.settings.SettingsTheme
import org.openlauncher.settings.StyleSurface
import org.openlauncher.settings.ThemeModeResolver
import java.util.Calendar

/**
 * Colours of the feed page and of cards on any surface. Defaults come from the Material You theme;
 * Style → Feed colours (surface / text / accent, 0 = system) and transparency override them.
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
) {
    /** Whether status-bar icons should be dark over the feed. */
    val wantsLightBars: Boolean
        get() = Color.alpha(background) > 128 && ColorUtils.calculateLuminance(surfaceOpaque) > 0.5

    companion object {
        fun resolve(themed: Context, prefs: SharedPreferences): FeedColors {
            fun attr(a: Int, fallback: Int) = MaterialColors.getColor(themed, a, fallback)
            val sysSurface = attr(com.google.android.material.R.attr.colorSurface, Color.WHITE)
            val sysOnSurface = attr(com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
            val sysVariant = attr(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY)
            val sysPrimary = attr(androidx.appcompat.R.attr.colorPrimary, 0xFF3F6FD8.toInt())
            val sysContainer = attr(com.google.android.material.R.attr.colorSurfaceContainerHigh, ColorUtils.blendARGB(sysSurface, sysOnSurface, 0.08f))
            val sysBar = attr(com.google.android.material.R.attr.colorSurfaceContainerHighest, ColorUtils.blendARGB(sysSurface, sysOnSurface, 0.12f))

            fun custom(p: org.openlauncher.data.IntPref, fallback: Int) =
                prefs[p].let { if (it == SettingsExtraPrefs.SYSTEM_COLOR) fallback else it }

            val surface = custom(SettingsExtraPrefs.surfaceColor(StyleSurface.FEED), sysSurface)
            val text = custom(SettingsExtraPrefs.textColor(StyleSurface.FEED), sysOnSurface)
            val secondary = if (prefs[SettingsExtraPrefs.textColor(StyleSurface.FEED)] == SettingsExtraPrefs.SYSTEM_COLOR) sysVariant
            else ColorUtils.setAlphaComponent(text, 0xB3)
            val accent = custom(SettingsExtraPrefs.accentColor(StyleSurface.FEED), sysPrimary)
            val alpha = (255 * (100 - prefs[Prefs.FEED_TRANSPARENCY].coerceIn(0, 100)) / 100f).toInt()
            val cardFill = if (prefs[SettingsExtraPrefs.surfaceColor(StyleSurface.FEED)] == SettingsExtraPrefs.SYSTEM_COLOR) sysContainer
            else ColorUtils.blendARGB(surface, text, 0.08f)
            // Cards stay readable over a see-through page.
            val cardAlpha = maxOf(alpha, 0xD9)

            val barSurface = custom(SettingsExtraPrefs.surfaceColor(StyleSurface.SEARCHBAR_FEED), sysBar)
            val barText = custom(SettingsExtraPrefs.textColor(StyleSurface.SEARCHBAR_FEED), sysVariant)
            val barAlpha = 255 * (100 - prefs[SettingsExtraPrefs.transparency(StyleSurface.SEARCHBAR_FEED)].coerceIn(0, 100)) / 100
            return FeedColors(
                background = ColorUtils.setAlphaComponent(surface, alpha),
                surfaceOpaque = surface,
                card = CardStyle(text, secondary, accent, ColorUtils.setAlphaComponent(cardFill, cardAlpha)),
                searchBarSurface = ColorUtils.setAlphaComponent(barSurface, barAlpha),
                searchBarText = barText,
                searchBarIcon = barText,
            )
        }

        /** Card colours for another surface (drawer, search) from its themed context. */
        fun cardStyleFor(themed: Context): CardStyle {
            val surface = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSurface, Color.WHITE)
            val on = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
            return CardStyle(
                text = on,
                textSecondary = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY),
                accent = MaterialColors.getColor(themed, androidx.appcompat.R.attr.colorPrimary, 0xFF3F6FD8.toInt()),
                cardBackground = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSurfaceContainerHigh, ColorUtils.blendARGB(surface, on, 0.08f)),
            )
        }
    }
}

object FeedTheming {

    /**
     * Feed → Theme: follow the launcher's Style → Mode, or a fixed light or dark theme. Returns
     * true for dark.
     */
    fun isNight(context: Context, prefs: SharedPreferences): Boolean {
        val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return when (prefs[SettingsExtraPrefs.FEED_THEME]) {
            FeedTheme.LIGHT -> false
            FeedTheme.DARK -> true
            FeedTheme.FOLLOW_LAUNCHER -> {
                val mode = prefs[Prefs.STYLE_MODE]
                val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
                when (ThemeModeResolver.resolve(
                    mode,
                    if (mode == ThemeMode.AUTO) SettingsTheme.wallpaperIsLight(context) else null,
                    now,
                    prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_START],
                    prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_END],
                )) {
                    ThemeModeResolver.Night.FOLLOW_SYSTEM -> systemNight
                    ThemeModeResolver.Night.LIGHT -> false
                    ThemeModeResolver.Night.DARK -> true
                }
            }
        }
    }

    /**
     * A Material3 DayNight context for [night], still backed by [base] (the Launcher activity) so
     * views can start activities and anchor popups.
     */
    fun themedContext(base: Context, night: Boolean): Context {
        val conf = Configuration(base.resources.configuration)
        conf.uiMode = (conf.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        return ContextThemeWrapper(base, R.style.Theme_OpenLauncher).apply { applyOverrideConfiguration(conf) }
    }
}
