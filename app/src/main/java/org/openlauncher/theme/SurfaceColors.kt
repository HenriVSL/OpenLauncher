package org.openlauncher.theme

import org.openlauncher.settings.ColorMath
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.settings.StyleSurface

/**
 * Surfaces with their own Style colour page. Alias of the settings enum so pref keys
 * (`style_<surface.key>_…`) have a single source of truth.
 */
typealias ThemeSurface = StyleSurface

/**
 * Resolved colours for one surface. All colours are ARGB ints and, except [background], opaque.
 *
 * - [surface]: the surface colour without transparency (use for contrast decisions and icons drawn
 *   on top of it).
 * - [background]: [surface] with the surface's Transparency pref (and any alpha in a custom colour)
 *   applied: paint this as the panel/card/pill background.
 * - [container]: a raised fill on the surface (search field inside the drawer, chips, inner cards).
 */
data class SurfaceColors(
    val surface: Int,
    val background: Int,
    val container: Int,
    val text: Int,
    val secondaryText: Int,
    val accent: Int,
    val onAccent: Int,
    val divider: Int,
    /** Transparency % that was applied to [background]. */
    val transparency: Int,
    /** Whether the surface is dark (L* < 50): pick light glyphs over it. */
    val isDark: Boolean,
    /** True when the user set this colour on the Style page (false = palette). */
    val customSurface: Boolean,
    val customText: Boolean,
    val customAccent: Boolean,
) {
    val onSurface: Int get() = text
    val alpha: Int get() = ColorScience.alpha(background)

    /** Press/ripple colour: text at 12 %. */
    val ripple: Int get() = ColorScience.withAlpha(text, 0x1F)

    /**
     * Whether system-bar icons over this surface should be dark. A see-through surface (the feed is
     * 50 % by default) is judged by its blend with the wallpaper ([overWallpaperLight], null = unknown).
     */
    fun darkSystemBarIcons(overWallpaperLight: Boolean? = null): Boolean =
        SystemBarLogic.darkIconsOver(ColorScience.tone(surface), alpha, overWallpaperLight)
}

/** The user's Style-page values for one surface; 0 colour = palette ([SettingsExtraPrefs.SYSTEM_COLOR]). */
data class SurfaceOverrides(
    val surface: Int = SettingsExtraPrefs.SYSTEM_COLOR,
    val text: Int = SettingsExtraPrefs.SYSTEM_COLOR,
    val accent: Int = SettingsExtraPrefs.SYSTEM_COLOR,
    val transparency: Int = 0,
)

/** Pure per-surface resolution: palette roles, then custom overrides, with contrast fallbacks. */
object SurfaceResolver {

    const val TEXT_CONTRAST = 4.5
    const val ACCENT_CONTRAST = 3.0

    private data class Roles(val surface: Int, val container: Int)

    private fun roles(s: ThemeSurface, c: ColorScheme): Roles = when (s) {
        // Full-screen panels sit on the base surface (Material's colorSurface, as DrawerColors did).
        StyleSurface.SETTINGS, StyleSurface.DRAWER, StyleSurface.FEED -> Roles(c.surface, c.surfaceContainerHigh)
        // Floating cards (PopupStyle.surface / FolderStyle.windowColor used colorSurfaceContainer).
        StyleSurface.HOME, StyleSurface.FOLDER, StyleSurface.POPUP -> Roles(c.surfaceContainer, c.surfaceContainerHigh)
        StyleSurface.SEARCHBAR_DESKTOP, StyleSurface.SEARCHBAR_DRAWER, StyleSurface.SEARCHBAR_FEED ->
            Roles(c.surfaceContainerHigh, c.surfaceContainerHighest)
    }

    fun resolve(s: ThemeSurface, scheme: ColorScheme, o: SurfaceOverrides): SurfaceColors {
        val p = scheme.palettes
        val r = roles(s, scheme)
        val customSurface = o.surface != SettingsExtraPrefs.SYSTEM_COLOR
        val customText = o.text != SettingsExtraPrefs.SYSTEM_COLOR
        val customAccent = o.accent != SettingsExtraPrefs.SYSTEM_COLOR

        val surface = if (customSurface) ColorScience.opaque(o.surface) else r.surface
        val overrideAlpha = if (customSurface) ColorScience.alpha(o.surface) else 255
        val transparency = o.transparency.coerceIn(0, 100)
        val bgAlpha = ColorMath.alphaForTransparency(transparency) * overrideAlpha / 255
        val background = ColorScience.withAlpha(surface, bgAlpha)

        val text = when {
            customText -> ColorScience.opaque(o.text)
            customSurface -> readable(surface, TEXT_CONTRAST, scheme.onSurface, p.neutral.tone(10), p.neutral.tone(95))
            else -> scheme.onSurface
        }
        val secondaryText = when {
            customText -> ColorScience.blend(text, surface, 0.25f).takeIf { ColorScience.contrast(it, surface) >= TEXT_CONTRAST } ?: text
            customSurface -> readable(surface, TEXT_CONTRAST, scheme.onSurfaceVariant, p.neutralVariant.tone(30), p.neutralVariant.tone(80), text)
            else -> scheme.onSurfaceVariant
        }
        val accent = when {
            customAccent -> ColorScience.opaque(o.accent)
            customSurface -> readable(surface, ACCENT_CONTRAST, scheme.primary, p.primary.tone(40), p.primary.tone(80), p.primary.tone(30), p.primary.tone(90))
            else -> scheme.primary
        }
        val onAccent = if (accent == scheme.primary) scheme.onPrimary
        else readable(accent, TEXT_CONTRAST, scheme.onPrimary, p.primary.tone(100), p.primary.tone(10), ColorScience.WHITE, ColorScience.BLACK)

        val tinted = customSurface || customText
        return SurfaceColors(
            surface = surface,
            background = background,
            container = if (customSurface) ColorScience.blend(surface, text, 0.08f) else r.container,
            text = text,
            secondaryText = secondaryText,
            accent = accent,
            onAccent = onAccent,
            divider = if (tinted) ColorScience.blend(surface, text, 0.16f) else scheme.outlineVariant,
            transparency = transparency,
            isDark = ColorScience.tone(surface) < 50.0,
            customSurface = customSurface,
            customText = customText,
            customAccent = customAccent,
        )
    }

    /** [preferred] if it reaches [min] contrast on [bg], else the candidate with the most contrast. */
    fun readable(bg: Int, min: Double, preferred: Int, vararg candidates: Int): Int {
        if (ColorScience.contrast(preferred, bg) >= min) return preferred
        val best = candidates.maxByOrNull { ColorScience.contrast(it, bg) } ?: preferred
        if (ColorScience.contrast(best, bg) >= min) return best
        // Mid-tone backgrounds: pure black or white is the last resort.
        return listOf(best, ColorScience.BLACK, ColorScience.WHITE).maxBy { ColorScience.contrast(it, bg) }
    }
}
