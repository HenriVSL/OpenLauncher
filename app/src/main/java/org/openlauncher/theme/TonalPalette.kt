package org.openlauncher.theme

import kotlin.math.PI

/** Colours of one hue at every tone 0 (black) … 100 (white). */
interface TonalPalette {
    fun tone(t: Int): Int
}

/** A palette generated from an OKLCh hue and a target chroma (see [ColorScience.solve]). */
class GeneratedPalette(val hueRad: Double, val chroma: Double) : TonalPalette {
    private val cache = arrayOfNulls<Int>(101)

    override fun tone(t: Int): Int {
        val k = t.coerceIn(0, 100)
        return cache[k] ?: ColorScience.solve(k.toDouble(), hueRad, chroma).also { cache[k] = it }
    }
}

/**
 * A palette given as a few known tones (Android's system_accent1_0…1000 resources). Missing tones
 * take hue and chroma interpolated between the neighbouring known tones, with the exact L*.
 */
class KeyedPalette(known: Map<Int, Int>) : TonalPalette {
    private val keys = known.toSortedMap()
    private val cache = arrayOfNulls<Int>(101)

    init { require(keys.isNotEmpty()) }

    override fun tone(t: Int): Int {
        val k = t.coerceIn(0, 100)
        cache[k]?.let { return it }
        val value = keys[k] ?: interpolate(k)
        cache[k] = value
        return value
    }

    private fun interpolate(t: Int): Int {
        val head = keys.headMap(t)
        val tail = keys.tailMap(t)
        val lo = if (head.isEmpty()) tail.firstKey() else head.lastKey()
        val hi = if (tail.isEmpty()) head.lastKey() else tail.firstKey()
        val a = ColorScience.toOklab(keys.getValue(lo))
        val b = ColorScience.toOklab(keys.getValue(hi))
        val f = if (hi == lo) 0.0 else (t - lo).toDouble() / (hi - lo)
        val (hue, chroma) = ColorScience.hueChromaOfLab(a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f)
        return ColorScience.solve(t.toDouble(), hue, chroma)
    }
}

/** The five key palettes of a Material 3 scheme, plus a fixed error palette. */
data class CorePalette(
    val primary: TonalPalette,
    val secondary: TonalPalette,
    val tertiary: TonalPalette,
    val neutral: TonalPalette,
    val neutralVariant: TonalPalette,
    val error: TonalPalette = ERROR,
) {
    companion object {
        /** Default seed below Android 12 and when the wallpaper has no colours: Material 3 baseline. */
        const val DEFAULT_SEED = 0xFF6750A4.toInt()

        /** Seeds with less OKLCh chroma than this make a grey (monochrome) scheme. */
        const val GREY_CHROMA = 0.02

        // Material 3 "tonal spot" chroma targets (CAM16 36 / 16 / 24 / 6 / 8) mapped to OKLCh.
        const val PRIMARY_CHROMA = 0.085
        const val SECONDARY_CHROMA = 0.037
        const val TERTIARY_CHROMA = 0.055
        const val NEUTRAL_CHROMA = 0.012
        const val NEUTRAL_VARIANT_CHROMA = 0.018

        private val ERROR: TonalPalette by lazy {
            val (h, c) = ColorScience.hueChroma(0xFFB3261E.toInt())
            GeneratedPalette(h, c)
        }

        /**
         * Tonal-spot palettes from a seed: primary keeps the seed hue (and its chroma if it is
         * more vivid than the default), tertiary is rotated 60°. A near-grey seed gives a grey
         * scheme instead of an arbitrary tint.
         */
        fun fromSeed(seed: Int): CorePalette {
            val (hue, seedChroma) = ColorScience.hueChroma(ColorScience.opaque(seed))
            if (seedChroma < GREY_CHROMA) return grey(hue, seedChroma)
            return fromHue(hue, maxOf(seedChroma, PRIMARY_CHROMA))
        }

        /** Tonal-spot palettes for an OKLCh hue (radians); see [fromSeed]. */
        fun fromHue(hueRad: Double, primaryChroma: Double = PRIMARY_CHROMA) = CorePalette(
            primary = GeneratedPalette(hueRad, primaryChroma),
            secondary = GeneratedPalette(hueRad, SECONDARY_CHROMA),
            tertiary = GeneratedPalette(hueRad + PI / 3, TERTIARY_CHROMA),
            neutral = GeneratedPalette(hueRad, NEUTRAL_CHROMA),
            neutralVariant = GeneratedPalette(hueRad, NEUTRAL_VARIANT_CHROMA),
        )

        /** Grey (monochrome) palettes, used for near-grey seeds. */
        fun grey(hueRad: Double = 0.0, chroma: Double = 0.0): CorePalette {
            val c = chroma.coerceAtMost(NEUTRAL_CHROMA)
            return CorePalette(
                GeneratedPalette(hueRad, chroma), GeneratedPalette(hueRad, c), GeneratedPalette(hueRad, c),
                GeneratedPalette(hueRad, c * 0.5), GeneratedPalette(hueRad, c),
            )
        }

        /** Tones Android publishes as system_<palette>_<shade> (shade = (100 - tone) * 10). */
        val SYSTEM_TONES = intArrayOf(100, 99, 95, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0)
        fun systemShadeForTone(tone: Int): Int = (100 - tone) * 10
    }
}
