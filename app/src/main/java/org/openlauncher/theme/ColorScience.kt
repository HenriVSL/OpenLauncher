package org.openlauncher.theme

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Colour maths for the theming engine, in plain Kotlin (no android.graphics) so it is unit-tested.
 * Colours are ARGB ints.
 *
 * "Tone" follows Material 3: tone == CIE L* (0 black … 100 white). Because WCAG contrast depends
 * only on relative luminance, and L* is a function of luminance alone, two tones always give the
 * same contrast ratio whatever their hue. That is what makes the scheme's text/surface pairs
 * provably readable. Hue and chroma are taken from OKLCh, which keeps hues steadier across
 * lightness than CIELAB (no blue → purple drift) at a fraction of CAM16's code size.
 */
object ColorScience {

    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()

    fun alpha(c: Int) = (c ushr 24) and 0xFF
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF
    fun rgb(r: Int, g: Int, b: Int) = BLACK or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    fun opaque(c: Int) = c or BLACK

    /** Straight sRGB blend, like ColorUtils.blendARGB: [ratio] 0 = [a], 1 = [b]. */
    fun blend(a: Int, b: Int, ratio: Float): Int {
        val r = ratio.coerceIn(0f, 1f)
        fun mix(x: Int, y: Int) = (x + (y - x) * r).roundToInt()
        return (mix(alpha(a), alpha(b)) shl 24) or (mix(red(a), red(b)) shl 16) or (mix(green(a), green(b)) shl 8) or mix(blue(a), blue(b))
    }

    // ---- luminance, L*, contrast ----

    fun linearize(channel: Int): Double {
        val v = channel / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    fun delinearize(linear: Double): Int {
        val l = linear.coerceIn(0.0, 1.0)
        val v = if (l <= 0.0031308) l * 12.92 else 1.055 * l.pow(1 / 2.4) - 0.055
        return (v * 255.0).roundToInt().coerceIn(0, 255)
    }

    /** WCAG relative luminance 0..1 (alpha ignored). */
    fun luminance(c: Int): Double = 0.2126 * linearize(red(c)) + 0.7152 * linearize(green(c)) + 0.0722 * linearize(blue(c))

    /** WCAG contrast ratio 1..21 between two opaque colours. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private const val EPSILON = 216.0 / 24389.0
    private const val KAPPA = 24389.0 / 27.0

    fun lstarFromY(y: Double): Double = if (y <= EPSILON) y * KAPPA else 116.0 * cbrt(y) - 16.0
    fun yFromLstar(lstar: Double): Double {
        val f = (lstar + 16.0) / 116.0
        return if (lstar > 8.0) f * f * f else lstar / KAPPA
    }

    /** The colour's tone (CIE L*, 0..100). */
    fun tone(c: Int): Double = lstarFromY(luminance(c))

    // ---- OKLab ----

    /** [L, a, b] in OKLab. */
    fun toOklab(c: Int): DoubleArray = linearToOklab(linearize(red(c)), linearize(green(c)), linearize(blue(c)))

    private fun linearToOklab(r: Double, g: Double, b: Double): DoubleArray {
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    /** Linear sRGB (unclamped) for an OKLab colour, written into [out]. */
    private fun oklabToLinear(lightness: Double, a: Double, b: Double, out: DoubleArray) {
        val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).let { it * it * it }
        val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).let { it * it * it }
        val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).let { it * it * it }
        out[0] = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        out[1] = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        out[2] = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
    }

    /** OKLCh hue in radians and chroma of [c]. */
    fun hueChroma(c: Int): Pair<Double, Double> {
        val lab = toOklab(c)
        return atan2(lab[2], lab[1]) to hypot(lab[1], lab[2])
    }

    fun hueChromaOfLab(a: Double, b: Double): Pair<Double, Double> = atan2(b, a) to hypot(a, b)

    /**
     * The most colourful sRGB colour with tone (L*) exactly [tone], OKLCh hue [hueRad] and chroma at
     * most [chroma]. Chroma is reduced until the colour fits the sRGB gamut, so the tone (and with
     * it every contrast ratio) is never compromised.
     */
    fun solve(tone: Double, hueRad: Double, chroma: Double): Int {
        if (tone <= 0.0) return BLACK
        if (tone >= 100.0) return WHITE
        val y = yFromLstar(tone)
        val grey = delinearize(y).let { rgb(it, it, it) }
        if (chroma < 1e-4) return grey
        val buf = DoubleArray(3)
        if (linearForY(y, hueRad, chroma, buf) && inGamut(buf)) return fromLinear(buf)
        var lo = 0.0
        var hi = chroma
        var best = grey
        repeat(18) {
            val mid = (lo + hi) / 2
            if (linearForY(y, hueRad, mid, buf) && inGamut(buf)) {
                lo = mid
                best = fromLinear(buf)
            } else {
                hi = mid
            }
        }
        return best
    }

    /** Finds the OKLab lightness whose luminance is [y] at the given hue/chroma (bisection). */
    private fun linearForY(y: Double, hueRad: Double, chroma: Double, out: DoubleArray): Boolean {
        val a = chroma * cos(hueRad)
        val b = chroma * sin(hueRad)
        var lo = 0.0
        var hi = 1.5
        repeat(40) {
            val mid = (lo + hi) / 2
            oklabToLinear(mid, a, b, out)
            val yy = 0.2126 * out[0] + 0.7152 * out[1] + 0.0722 * out[2]
            if (yy < y) lo = mid else hi = mid
        }
        oklabToLinear((lo + hi) / 2, a, b, out)
        val yy = 0.2126 * out[0] + 0.7152 * out[1] + 0.0722 * out[2]
        return kotlin.math.abs(yy - y) < 1e-4
    }

    private fun inGamut(rgb: DoubleArray): Boolean = rgb.all { it >= -1e-6 && it <= 1.0 + 1e-6 }

    private fun fromLinear(rgb: DoubleArray) = rgb(delinearize(rgb[0]), delinearize(rgb[1]), delinearize(rgb[2]))
}
