package org.openlauncher.settings

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Colour helpers for the picker, independent of android.graphics.Color so they are unit-tested.
 * Colours are ARGB ints.
 */
object ColorMath {

    fun alpha(c: Int) = (c ushr 24) and 0xFF
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF
    fun argb(a: Int, r: Int, g: Int, b: Int) = (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** Transparency 0–100 % ↔ alpha 255–0. */
    fun transparencyOf(c: Int): Int = ((255 - alpha(c)) * 100f / 255f).roundToInt()
    fun alphaForTransparency(pct: Int): Int = (255 - pct.coerceIn(0, 100) * 255f / 100f).roundToInt()

    /** "#RRGGBB" or "#AARRGGBB" (the latter only when [withAlpha] or alpha is not opaque). */
    fun toHex(c: Int, withAlpha: Boolean): String =
        if (withAlpha) String.format(java.util.Locale.US, "#%08X", c) else String.format(java.util.Locale.US, "#%06X", c and 0xFFFFFF)

    /** Parses #RGB, #RRGGBB or #AARRGGBB (the '#' optional); null on bad input. RGB forms are opaque. */
    fun parseHex(s: String): Int? {
        val h = s.trim().removePrefix("#")
        if (h.any { it.digitToIntOrNull(16) == null }) return null
        return when (h.length) {
            3 -> {
                val r = h[0].digitToInt(16); val g = h[1].digitToInt(16); val b = h[2].digitToInt(16)
                argb(255, r * 17, g * 17, b * 17)
            }
            6 -> (0xFF000000.toInt()) or h.toLong(16).toInt()
            8 -> h.toLong(16).toInt()
            else -> null
        }
    }

    /** Returns [h 0..360, s 0..1, v 0..1]. */
    fun toHsv(c: Int): FloatArray {
        val r = red(c) / 255f; val g = green(c) / 255f; val b = blue(c) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val d = max - min
        val h = when {
            d == 0f -> 0f
            max == r -> 60f * (((g - b) / d) % 6f)
            max == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }.let { if (it < 0) it + 360f else it }
        val s = if (max == 0f) 0f else d / max
        return floatArrayOf(h, s, max)
    }

    fun fromHsv(h: Float, s: Float, v: Float, alpha: Int = 255): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val c = v * s
        val x = c * (1 - abs((hh / 60f) % 2f - 1))
        val m = v - c
        val (r, g, b) = when {
            hh < 60 -> Triple(c, x, 0f)
            hh < 120 -> Triple(x, c, 0f)
            hh < 180 -> Triple(0f, c, x)
            hh < 240 -> Triple(0f, x, c)
            hh < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argb(alpha, ((r + m) * 255).roundToInt(), ((g + m) * 255).roundToInt(), ((b + m) * 255).roundToInt())
    }

    /** Fixed swatch grid: one row per hue, six shades per row (light → dark), then a grey row. */
    val SWATCH_HUES = floatArrayOf(0f, 330f, 290f, 260f, 230f, 205f, 185f, 165f, 130f, 90f, 55f, 40f, 25f, 15f)

    fun swatches(): List<List<Int>> {
        val shades = listOf(0.25f to 1f, 0.45f to 1f, 0.7f to 0.95f, 0.85f to 0.8f, 0.9f to 0.6f, 0.9f to 0.4f)
        val rows = SWATCH_HUES.map { h -> shades.map { (s, v) -> fromHsv(h, s, v) } }
        val greys = listOf(0xFFFFFFFF, 0xFFBDBDBD, 0xFF9E9E9E, 0xFF616161, 0xFF303030, 0xFF000000).map { it.toInt() }
        return rows + listOf(greys)
    }

    /** Relative luminance-ish check for choosing readable text on a swatch. */
    fun isLight(c: Int): Boolean = (0.299 * red(c) + 0.587 * green(c) + 0.114 * blue(c)) > 160
}
