package org.openlauncher.drawer

import android.content.Context
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.SurfaceColors
import org.openlauncher.theme.ThemeSurface

/**
 * Drawer colours from the theming engine (DESIGN.md Style tab → App drawer and Drawer search bar):
 * palette or custom surface/text/accent, with the drawer transparency applied to [background].
 */
data class DrawerColors(
    /** Panel background including transparency. */
    val background: Int,
    val surfaceOpaque: Int,
    val text: Int,
    val textSecondary: Int,
    val accent: Int,
    /** Search field / chip fill. */
    val field: Int,
    val divider: Int,
    /** Text and glyphs on [accent] (fast-scroller bubble). */
    val onAccent: Int = surfaceOpaque,
    /** Search field fill, text and glyphs (Style → Drawer search bar). */
    val searchField: Int = field,
    val fieldText: Int = text,
    val fieldTextSecondary: Int = textSecondary,
    val fieldAccent: Int = accent,
    /** Whether system bar icons should be dark over this background. */
    val wantsLightBars: Boolean = false,
) {
    companion object {
        /** [transparencyPercent] is unused: the engine applies Style → App drawer → Transparency. */
        fun resolve(context: Context, @Suppress("UNUSED_PARAMETER") transparencyPercent: Int): DrawerColors {
            val state = LauncherTheme.get(context).current()
            val c = state.colors(ThemeSurface.DRAWER)
            return from(c, state.colors(ThemeSurface.SEARCHBAR_DRAWER), c.darkSystemBarIcons(state.wallpaperLight))
        }

        /** Colours for drawer folder windows (DESIGN.md: drawer folders use the folder window styling). */
        fun resolveFolder(context: Context): DrawerColors {
            val c = LauncherTheme.get(context).colors(ThemeSurface.FOLDER)
            return from(c, null, !c.isDark)
        }

        private fun from(c: SurfaceColors, bar: SurfaceColors?, darkBars: Boolean) = DrawerColors(
            background = c.background,
            surfaceOpaque = c.surface,
            text = c.text,
            textSecondary = c.secondaryText,
            accent = c.accent,
            // Chips and folder previews sit on the panel; the search field has its own bar colours.
            field = c.container,
            divider = c.divider,
            onAccent = c.onAccent,
            searchField = bar?.background ?: c.container,
            fieldText = bar?.text ?: c.text,
            fieldTextSecondary = bar?.secondaryText ?: c.secondaryText,
            fieldAccent = bar?.accent ?: c.accent,
            wantsLightBars = darkBars,
        )
    }
}
