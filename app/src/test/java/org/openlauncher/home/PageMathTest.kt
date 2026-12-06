package org.openlauncher.home

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.openlauncher.data.PageTransition
import org.openlauncher.data.WallpaperScrolling

class PageMathTest {

    @Test fun wrap() {
        assertEquals(2, PageMath.wrap(-1, 3))
        assertEquals(0, PageMath.wrap(3, 3))
        assertEquals(0, PageMath.wrap(5, 0))
    }

    @Test fun offsetsWithoutInfinite() {
        assertEquals(-1f, PageMath.offsetOf(0, 1f, 3, false), 1e-6f)
        assertEquals(2f, PageMath.offsetOf(2, 0f, 3, false), 1e-6f)
    }

    @Test fun infiniteOffsetPutsFirstPageAfterLast() {
        // At the last page of 3, page 0 sits one page to the right.
        assertEquals(1f, PageMath.offsetOf(0, 2f, 3, true), 1e-6f)
        // Scrolled slightly before page 0: last page is coming from the left.
        assertEquals(-0.7f, PageMath.offsetOf(2, -0.3f, 3, true), 1e-5f)
        assertEquals(0.3f, PageMath.offsetOf(0, -0.3f, 3, true), 1e-5f)
    }

    @Test fun wallpaper() {
        assertEquals(0.5f, PageMath.wallpaperOffset(1f, 3, WallpaperScrolling.ON), 1e-6f)
        assertEquals(1f, PageMath.wallpaperOffset(2f, 3, WallpaperScrolling.ON), 1e-6f)
        assertEquals(0f, PageMath.wallpaperOffset(2f, 3, WallpaperScrolling.REVERSE), 1e-6f)
        assertEquals(0.5f, PageMath.wallpaperOffset(2f, 3, WallpaperScrolling.OFF), 1e-6f)
        assertEquals(0.5f, PageMath.wallpaperOffset(0f, 1, WallpaperScrolling.ON), 1e-6f)
    }

    @Test fun moveMapping() {
        // Move page 0 to the end of 3: old 0 -> 2, old 1 -> 0, old 2 -> 1.
        assertArrayEquals(intArrayOf(2, 0, 1), PageMath.moveMapping(0, 2, 3))
        assertArrayEquals(intArrayOf(1, 2, 0), PageMath.moveMapping(2, 0, 3))
        assertArrayEquals(intArrayOf(0, 1, 2), PageMath.moveMapping(1, 1, 3))
        assertEquals(0, PageMath.defaultAfterMove(1, 1, 0, 3))
        assertEquals(1, PageMath.defaultAfterMove(0, 1, 0, 3))
    }

    @Test fun removeMapping() {
        assertArrayEquals(intArrayOf(0, -1, 1), PageMath.removeMapping(1, 3))
        assertEquals(0, PageMath.defaultAfterRemove(1, 1, 3))
        assertEquals(1, PageMath.defaultAfterRemove(2, 1, 3))
        assertEquals(0, PageMath.defaultAfterRemove(0, 2, 3))
    }

    @Test fun settle() {
        assertEquals(2, PageMath.settlePage(1.2f, 1, 3, false))
        assertEquals(1, PageMath.settlePage(1.2f, 0, 3, false))
        assertEquals(1, PageMath.settlePage(1.2f, -1, 3, false))
        assertEquals(0, PageMath.settlePage(1.0f, -1, 3, false))
        assertEquals(2, PageMath.settlePage(2.0f, 1, 3, false))
        assertEquals(3, PageMath.settlePage(2.0f, 1, 3, true))
        assertEquals(-1, PageMath.settlePage(-0.2f, -1, 3, true))
    }

    @Test fun transformsCentredPageIsIdentity() {
        for (effect in PageTransition.entries) {
            val t = PageTransforms.of(effect, 0f, 1000f, 2000f)
            assertEquals("$effect alpha", 1f, t.alpha, 1e-6f)
            assertEquals("$effect scale", 1f, t.scaleX, 1e-6f)
            assertEquals("$effect rotY", 0f, t.rotationY, 1e-6f)
            assertEquals("$effect tx", 0f, t.translationX, 1e-3f)
        }
    }

    @Test fun cardStackKeepsIncomingPageInPlace() {
        val t = PageTransforms.of(PageTransition.CARD_STACK, 0.5f, 1000f, 2000f)
        assertEquals(-500f, t.translationX, 1e-3f)
        assertEquals(0.9f, t.scaleX, 1e-6f)
    }
}
