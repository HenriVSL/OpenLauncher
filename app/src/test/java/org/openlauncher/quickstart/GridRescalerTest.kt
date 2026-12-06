package org.openlauncher.quickstart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.quickstart.importer.GridRescaler
import org.openlauncher.quickstart.importer.GridRescaler.Box
import org.openlauncher.quickstart.importer.GridSize

class GridRescalerTest {

    private fun assertNoOverlap(r: GridRescaler.Result, target: GridSize) {
        val seen = HashSet<Triple<Int, Int, Int>>()
        for (p in r.placed) {
            assertTrue("in bounds: $p", p.x >= 0 && p.y >= 0 && p.x + p.w <= target.columns && p.y + p.h <= target.rows)
            for (x in p.x until p.x + p.w) for (y in p.y until p.y + p.h) assertTrue("overlap at $p", seen.add(Triple(p.page, x, y)))
        }
    }

    @Test fun sameGridKeepsPositions() {
        val boxes = listOf(Box(0, 0, 0), Box(1, 4, 5), Box(2, 2, 3))
        val r = GridRescaler.layout(listOf(boxes), GridSize(5, 6), GridSize(5, 6))
        assertEquals(0, r.moved)
        assertEquals(1, r.pageCount)
        for (b in boxes) {
            val p = r.placed.single { it.key == b.key }
            assertEquals(b.x, p.x); assertEquals(b.y, p.y); assertEquals(0, p.page)
        }
    }

    @Test fun smallerSourceStaysTopLeftAligned() {
        val r = GridRescaler.layout(listOf(listOf(Box(0, 3, 3))), GridSize(4, 4), GridSize(5, 6))
        val p = r.placed.single()
        assertEquals(3, p.x); assertEquals(3, p.y)
    }

    @Test fun widerSourceScalesColumnsOnly() {
        // 6 columns onto 5: the last column maps inside the grid, rows are untouched.
        val r = GridRescaler.layout(listOf(listOf(Box(0, 5, 2), Box(1, 0, 4))), GridSize(6, 6), GridSize(5, 6))
        val a = r.placed.single { it.key == 0 }
        val b = r.placed.single { it.key == 1 }
        assertEquals(4, a.x); assertEquals(2, a.y)
        assertEquals(0, b.x); assertEquals(4, b.y)
    }

    @Test fun collisionsMoveToNearestFreeCell() {
        // A full 6-wide row squeezed into 5 columns: one icon has to move, none overlap or vanish.
        val row = (0 until 6).map { Box(it, it, 0) }
        val target = GridSize(5, 5)
        val r = GridRescaler.layout(listOf(row), GridSize(6, 5), target)
        assertEquals(6, r.placed.size)
        assertEquals(1, r.pageCount)
        assertTrue(r.moved >= 1)
        assertNoOverlap(r, target)
        // The displaced icon lands next to its row rather than at the far end of the page.
        assertTrue(r.placed.all { it.y <= 1 })
    }

    @Test fun fullPageOverflowsOntoNewPage() {
        val full = (0 until 36).map { Box(it, it % 6, it / 6) }
        val target = GridSize(5, 5)
        val r = GridRescaler.layout(listOf(full), GridSize(6, 6), target)
        assertEquals(36, r.placed.size)
        assertEquals(2, r.pageCount)
        assertEquals(25, r.placed.count { it.page == 0 })
        assertEquals(11, r.placed.count { it.page == 1 })
        assertNoOverlap(r, target)
    }

    @Test fun overflowGoesAfterTheLastSourcePage() {
        val p0 = (0 until 4).map { Box(it, it, 0) }
        val p1 = listOf(Box(10, 0, 0))
        val r = GridRescaler.layout(listOf(p0, p1), GridSize(4, 1), GridSize(3, 1))
        assertEquals(5, r.placed.size)
        assertEquals(3, r.pageCount)
        assertEquals(1, r.placed.count { it.page == 1 })
        assertEquals(1, r.placed.count { it.page == 2 }) // the icon that no longer fit page 0
        assertNoOverlap(r, GridSize(3, 1))
    }

    @Test fun extraItemsFillFreeCellsFirst() {
        val r = GridRescaler.layout(listOf(listOf(Box(0, 0, 0))), GridSize(2, 1), GridSize(2, 1), extra = listOf(Box(1, 0, 0), Box(2, 0, 0)))
        assertEquals(1, r.placed.single { it.key == 1 }.x)
        assertEquals(0, r.placed.single { it.key == 1 }.page)
        assertEquals(1, r.placed.single { it.key == 2 }.page)
    }

    @Test fun spansAreScaledAndClamped() {
        assertEquals(4, GridRescaler.scaleSpan(5, 6, 5))
        assertEquals(1, GridRescaler.scaleSpan(1, 8, 4))
        assertEquals(4, GridRescaler.scaleSpan(4, 4, 5))
        assertEquals(3, GridRescaler.scaleCoord(4, 2, 6, 5))
    }

    @Test fun extentUsesDeclaredGridAndPositions() {
        assertEquals(GridSize(6, 7), GridRescaler.extentOf(listOf(Box(0, 5, 6)), GridSize(4, 4)))
        assertEquals(GridSize(5, 6), GridRescaler.extentOf(listOf(Box(0, 1, 1)), GridSize(5, 6)))
    }
}
