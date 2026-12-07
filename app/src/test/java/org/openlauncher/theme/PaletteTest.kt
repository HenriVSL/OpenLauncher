package org.openlauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PaletteTest {

    private val seeds = listOf(
        0xFF3F6FD8, 0xFF6750A4, 0xFFE53935, 0xFFFFEB3B, 0xFF00C853, 0xFF00BCD4, 0xFF795548,
        0xFFFF9800, 0xFFE91E63, 0xFF0000FF, 0xFF00FF00, 0xFF808080, 0xFF000000, 0xFFFFFFFF, 0xFF102030,
    ).map { it.toInt() }

    @Test
    fun lstarRoundTrip() {
        for (l in 0..100) assertEquals(l.toDouble(), ColorScience.lstarFromY(ColorScience.yFromLstar(l.toDouble())), 1e-9)
    }

    @Test
    fun contrastExtremes() {
        assertEquals(21.0, ColorScience.contrast(ColorScience.BLACK, ColorScience.WHITE), 1e-6)
        assertEquals(1.0, ColorScience.contrast(0xFF336699.toInt(), 0xFF336699.toInt()), 1e-9)
    }

    @Test
    fun tonesHaveTheirLstarAndAreMonotonic() {
        for (seed in seeds) {
            val p = CorePalette.fromSeed(seed)
            for (palette in listOf(p.primary, p.secondary, p.tertiary, p.neutral, p.neutralVariant, p.error)) {
                var last = -1.0
                for (t in 0..100) {
                    val l = ColorScience.tone(palette.tone(t))
                    assertTrue("seed ${Integer.toHexString(seed)} tone $t has L* $l", abs(l - t) < 0.75)
                    assertTrue("seed ${Integer.toHexString(seed)} tone $t not lighter than ${t - 1}", l > last)
                    last = l
                }
            }
        }
    }

    @Test
    fun primaryKeepsSeedHue() {
        for (seed in listOf(0xFF3F6FD8, 0xFFE53935, 0xFF00C853).map { it.toInt() }) {
            val (seedHue, _) = ColorScience.hueChroma(seed)
            val (hue, chroma) = ColorScience.hueChroma(CorePalette.fromSeed(seed).primary.tone(50))
            assertTrue(chroma > 0.05)
            val d = abs(Math.IEEEremainder(hue - seedHue, 2 * Math.PI))
            assertTrue("hue drift $d", d < 0.15)
        }
    }

    @Test
    fun greySeedGivesGreyPalette() {
        val (_, chroma) = ColorScience.hueChroma(CorePalette.fromSeed(0xFF808080.toInt()).primary.tone(40))
        assertTrue(chroma < CorePalette.GREY_CHROMA)
    }

    @Test
    fun keyedPaletteKeepsKeysAndInterpolatesTone() {
        val src = CorePalette.fromSeed(0xFF3F6FD8.toInt()).primary
        val keyed = KeyedPalette(CorePalette.SYSTEM_TONES.associateWith { src.tone(it) })
        for (t in CorePalette.SYSTEM_TONES) assertEquals(src.tone(t), keyed.tone(t))
        for (t in listOf(4, 6, 12, 17, 22, 24, 87, 92, 94, 96, 98)) {
            assertEquals(t.toDouble(), ColorScience.tone(keyed.tone(t)), 0.75)
        }
    }

    @Test
    fun schemeTextRolesReachContrast() {
        for (seed in seeds) for (dark in listOf(false, true)) {
            val s = ColorScheme.from(CorePalette.fromSeed(seed), dark)
            val surfaces = listOf(s.surface, s.background, s.surfaceContainerLowest, s.surfaceContainerLow, s.surfaceContainer, s.surfaceContainerHigh, s.surfaceContainerHighest, s.surfaceDim, s.surfaceBright)
            for (bg in surfaces) {
                assertAtLeast(4.5, s.onSurface, bg, "onSurface", seed, dark)
                assertAtLeast(4.5, s.onSurfaceVariant, bg, "onSurfaceVariant", seed, dark)
                assertAtLeast(3.0, s.primary, bg, "primary", seed, dark)
            }
            assertAtLeast(4.5, s.onPrimary, s.primary, "onPrimary", seed, dark)
            assertAtLeast(4.5, s.onPrimaryContainer, s.primaryContainer, "onPrimaryContainer", seed, dark)
            assertAtLeast(4.5, s.onSecondaryContainer, s.secondaryContainer, "onSecondaryContainer", seed, dark)
            assertAtLeast(4.5, s.onTertiary, s.tertiary, "onTertiary", seed, dark)
            assertAtLeast(4.5, s.inverseOnSurface, s.inverseSurface, "inverseOnSurface", seed, dark)
            assertAtLeast(4.5, s.onError, s.error, "onError", seed, dark)
        }
    }

    @Test
    fun overlayIndexPicksNearestHueOrGrey() {
        assertEquals(ThemeOverlays.GREY, ThemeOverlays.index(0xFF777777.toInt()))
        for (i in 0 until ThemeOverlays.HUES) {
            val seed = ThemeOverlays.palettes(i).primary.tone(50)
            assertEquals(i, ThemeOverlays.index(seed))
        }
    }

    private fun assertAtLeast(min: Double, fg: Int, bg: Int, role: String, seed: Int, dark: Boolean) {
        val c = ColorScience.contrast(fg, bg)
        assertTrue("$role on ${Integer.toHexString(bg)} = $c (seed ${Integer.toHexString(seed)}, dark=$dark)", c >= min)
    }
}
