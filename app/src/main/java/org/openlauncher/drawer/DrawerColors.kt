package org.openlauncher.drawer

import android.content.Context
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors

/**
 * Drawer colours from the Material You theme (DESIGN.md Style tab: System palette by default)
 * with the drawer transparency applied to the background only. Per-surface custom colours from
 * the Style tab can plug in here once the settings package stores them.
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
) {
    /** Whether system bar icons should be dark over this background. */
    val wantsLightBars: Boolean
        get() = Color.alpha(background) > 128 && ColorUtils.calculateLuminance(surfaceOpaque) > 0.5

    companion object {
        fun resolve(context: Context, transparencyPercent: Int): DrawerColors {
            val surface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)
            val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
            val onVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY)
            val primary = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0xFF3F6FD8.toInt())
            val container = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, ColorUtils.blendARGB(surface, onSurface, 0.08f))
            val outline = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutlineVariant, ColorUtils.setAlphaComponent(onSurface, 0x33))
            val alpha = (255 * (100 - transparencyPercent.coerceIn(0, 100)) / 100f).toInt()
            return DrawerColors(
                background = ColorUtils.setAlphaComponent(surface, alpha),
                surfaceOpaque = surface,
                text = onSurface,
                textSecondary = onVariant,
                accent = primary,
                field = container,
                divider = outline,
            )
        }
    }
}
