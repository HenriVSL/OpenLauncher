package org.openlauncher.widgets

import org.openlauncher.theme.ColorScience
import org.openlauncher.theme.CorePalette
import org.openlauncher.theme.GeneratedPalette
import org.openlauncher.theme.TonalPalette

/** The five Material You tonal palettes a widget can read (android.R.color.system_<key>_<shade>). */
enum class WidgetColorSlot(val key: String) {
    ACCENT1("accent1"), ACCENT2("accent2"), ACCENT3("accent3"), NEUTRAL1("neutral1"), NEUTRAL2("neutral2");

    fun of(p: CorePalette): TonalPalette = when (this) {
        ACCENT1 -> p.primary
        ACCENT2 -> p.secondary
        ACCENT3 -> p.tertiary
        NEUTRAL1 -> p.neutral
        NEUTRAL2 -> p.neutralVariant
    }
}

/**
 * Widget popup → Custom color, stored per widget in its extras ([WidgetExtras.colorSpec]).
 *
 * - [managed]: the widget's dynamic colours come from the launcher theme (Style → Palette).
 * - otherwise [seed] (the common accent colour) generates all five palettes, and [slots] override
 *   single palettes (the advanced options). 0 / absent = unset. With nothing set the widget keeps
 *   the system palette untouched.
 */
data class WidgetColorSpec(
    val managed: Boolean = false,
    val seed: Int = 0,
    val slots: Map<WidgetColorSlot, Int> = emptyMap(),
) {
    val hasOverrides: Boolean get() = seed != 0 || slots.values.any { it != 0 }

    fun withSlot(slot: WidgetColorSlot, color: Int): WidgetColorSpec =
        copy(slots = if (color == 0) slots - slot else slots + (slot to color))
}

/** Pure part of widget colouring: which tonal palettes a widget gets. */
object WidgetColorLogic {

    /**
     * Palettes to hand the widget, or null to leave it on the system palette.
     * [theme] = the launcher's current palettes, [system] = the device's Material You palettes
     * (the base that advanced overrides modify when no common accent is set).
     */
    fun palettes(spec: WidgetColorSpec, theme: CorePalette, system: CorePalette?): CorePalette? {
        if (spec.managed) return theme
        if (!spec.hasOverrides) return null
        val base = when {
            spec.seed != 0 -> CorePalette.fromSeed(spec.seed)
            system != null -> system
            else -> theme
        }
        fun slot(s: WidgetColorSlot): TonalPalette = spec.slots[s]?.takeIf { it != 0 }?.let { palette(it) } ?: s.of(base)
        return CorePalette(
            primary = slot(WidgetColorSlot.ACCENT1),
            secondary = slot(WidgetColorSlot.ACCENT2),
            tertiary = slot(WidgetColorSlot.ACCENT3),
            neutral = slot(WidgetColorSlot.NEUTRAL1),
            neutralVariant = slot(WidgetColorSlot.NEUTRAL2),
        )
    }

    /** A palette with the picked colour's own hue and chroma, so the colour shows at its tone. */
    fun palette(color: Int): TonalPalette {
        val (hue, chroma) = ColorScience.hueChroma(ColorScience.opaque(color))
        return GeneratedPalette(hue, chroma)
    }

    /** The 13 published shades of [p], in [CorePalette.SYSTEM_TONES] order (shade 0, 10, 50 … 1000). */
    fun shades(p: TonalPalette): IntArray = IntArray(CorePalette.SYSTEM_TONES.size) { p.tone(CorePalette.SYSTEM_TONES[it]) }
}
