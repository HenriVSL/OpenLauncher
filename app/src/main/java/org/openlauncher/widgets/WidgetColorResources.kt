package org.openlauncher.widgets

import android.content.Context
import android.os.Build
import android.util.SparseIntArray
import androidx.annotation.RequiresApi
import org.openlauncher.theme.CorePalette
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.PaletteSources

/**
 * Applies a widget's Custom color ([WidgetColorSpec]) with AppWidgetHostView.setColorResources
 * (Android 12+), which swaps the system_accent1/2/3 and system_neutral1/2 tonal palettes the
 * widget's RemoteViews resolve. Widgets that hard-code their colours are unaffected.
 */
object WidgetColorResources {

    val supported: Boolean get() = Build.VERSION.SDK_INT >= 31

    /** Sets (or resets) [view]'s colour resources for the widget extras [extras]. Main thread. */
    fun apply(context: Context, view: LauncherWidgetHostView, extras: String?) {
        if (Build.VERSION.SDK_INT < 31) return
        runCatching {
            val palettes = palettesFor(context, WidgetExtras.colorSpec(extras))
            if (palettes == null) view.resetColorResources() else view.setColorResources(mapping(palettes))
        }
    }

    private fun palettesFor(context: Context, spec: WidgetColorSpec): CorePalette? {
        if (!spec.managed && !spec.hasOverrides) return null
        val theme = LauncherTheme.get(context).current().scheme.palettes
        val system = if (!spec.managed && spec.seed == 0) PaletteSources.systemPalettes(context) else null
        return WidgetColorLogic.palettes(spec, theme, system)
    }

    @RequiresApi(31)
    private fun mapping(p: CorePalette): SparseIntArray {
        val out = SparseIntArray(WidgetColorSlot.entries.size * CorePalette.SYSTEM_TONES.size)
        for (slot in WidgetColorSlot.entries) {
            val ids = Ids.of(slot)
            val colors = WidgetColorLogic.shades(slot.of(p))
            for (i in ids.indices) out.put(ids[i], colors[i])
        }
        return out
    }

    /** Shade order matches [CorePalette.SYSTEM_TONES] (shades 0, 10, 50, 100 … 1000). */
    @RequiresApi(31)
    private object Ids {
        fun of(slot: WidgetColorSlot): IntArray = when (slot) {
            WidgetColorSlot.ACCENT1 -> ACCENT1
            WidgetColorSlot.ACCENT2 -> ACCENT2
            WidgetColorSlot.ACCENT3 -> ACCENT3
            WidgetColorSlot.NEUTRAL1 -> NEUTRAL1
            WidgetColorSlot.NEUTRAL2 -> NEUTRAL2
        }

        val ACCENT1 = intArrayOf(android.R.color.system_accent1_0, android.R.color.system_accent1_10, android.R.color.system_accent1_50, android.R.color.system_accent1_100, android.R.color.system_accent1_200, android.R.color.system_accent1_300, android.R.color.system_accent1_400, android.R.color.system_accent1_500, android.R.color.system_accent1_600, android.R.color.system_accent1_700, android.R.color.system_accent1_800, android.R.color.system_accent1_900, android.R.color.system_accent1_1000)
        val ACCENT2 = intArrayOf(android.R.color.system_accent2_0, android.R.color.system_accent2_10, android.R.color.system_accent2_50, android.R.color.system_accent2_100, android.R.color.system_accent2_200, android.R.color.system_accent2_300, android.R.color.system_accent2_400, android.R.color.system_accent2_500, android.R.color.system_accent2_600, android.R.color.system_accent2_700, android.R.color.system_accent2_800, android.R.color.system_accent2_900, android.R.color.system_accent2_1000)
        val ACCENT3 = intArrayOf(android.R.color.system_accent3_0, android.R.color.system_accent3_10, android.R.color.system_accent3_50, android.R.color.system_accent3_100, android.R.color.system_accent3_200, android.R.color.system_accent3_300, android.R.color.system_accent3_400, android.R.color.system_accent3_500, android.R.color.system_accent3_600, android.R.color.system_accent3_700, android.R.color.system_accent3_800, android.R.color.system_accent3_900, android.R.color.system_accent3_1000)
        val NEUTRAL1 = intArrayOf(android.R.color.system_neutral1_0, android.R.color.system_neutral1_10, android.R.color.system_neutral1_50, android.R.color.system_neutral1_100, android.R.color.system_neutral1_200, android.R.color.system_neutral1_300, android.R.color.system_neutral1_400, android.R.color.system_neutral1_500, android.R.color.system_neutral1_600, android.R.color.system_neutral1_700, android.R.color.system_neutral1_800, android.R.color.system_neutral1_900, android.R.color.system_neutral1_1000)
        val NEUTRAL2 = intArrayOf(android.R.color.system_neutral2_0, android.R.color.system_neutral2_10, android.R.color.system_neutral2_50, android.R.color.system_neutral2_100, android.R.color.system_neutral2_200, android.R.color.system_neutral2_300, android.R.color.system_neutral2_400, android.R.color.system_neutral2_500, android.R.color.system_neutral2_600, android.R.color.system_neutral2_700, android.R.color.system_neutral2_800, android.R.color.system_neutral2_900, android.R.color.system_neutral2_1000)
    }
}
