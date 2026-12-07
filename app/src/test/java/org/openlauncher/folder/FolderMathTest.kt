package org.openlauncher.folder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.FolderIconLayout

class FolderMathTest {

    @Test
    fun autoGridPicksSquarestFit() {
        assertEquals(FolderGrid(1, 1, 1, 1), FolderMath.grid(1, 0, 0, 4, 4, paged = true))
        assertEquals(FolderGrid(2, 1, 1, 1), FolderMath.grid(2, 0, 0, 4, 4, paged = true))
        assertEquals(FolderGrid(2, 2, 1, 2), FolderMath.grid(3, 0, 0, 4, 4, paged = true))
        assertEquals(FolderGrid(2, 2, 1, 2), FolderMath.grid(4, 0, 0, 4, 4, paged = true))
        assertEquals(FolderGrid(3, 2, 1, 2), FolderMath.grid(5, 0, 0, 4, 4, paged = true))
        assertEquals(FolderGrid(3, 3, 1, 3), FolderMath.grid(9, 0, 0, 4, 4, paged = true))
        assertEquals(FolderGrid(4, 3, 1, 3), FolderMath.grid(10, 0, 0, 4, 4, paged = true))
    }

    @Test
    fun autoGridOverflowsToPagesWhenPaged() {
        val g = FolderMath.grid(20, 0, 0, 4, 4, paged = true)
        assertEquals(4, g.columns); assertEquals(4, g.visibleRows); assertEquals(2, g.pages)
        assertEquals(5, g.totalRows)
    }

    @Test
    fun autoGridScrollsVerticallyWhenNotPaged() {
        val g = FolderMath.grid(20, 0, 0, 4, 4, paged = false)
        assertEquals(4, g.columns); assertEquals(4, g.visibleRows); assertEquals(1, g.pages); assertEquals(5, g.totalRows)
        // Fewer rows than the cap: viewport shrinks to content.
        val h = FolderMath.grid(3, 0, 0, 4, 4, paged = false)
        assertEquals(2, h.visibleRows)
    }

    @Test
    fun fixedGridIsHonoured() {
        val g = FolderMath.grid(7, 3, 2, 4, 4, paged = true)
        assertEquals(3, g.columns); assertEquals(2, g.visibleRows); assertEquals(2, g.pages)
        val onlyCols = FolderMath.grid(7, 2, 0, 4, 4, paged = true)
        assertEquals(2, onlyCols.columns); assertEquals(4, onlyCols.visibleRows); assertEquals(1, onlyCols.pages)
    }

    @Test
    fun emptyFolderStillHasOneCell() {
        assertEquals(FolderGrid(1, 1, 1, 1), FolderMath.grid(0, 0, 0, 4, 4, paged = true))
    }

    @Test
    fun normalizeOrdersByRankThenId() {
        assertEquals(listOf(5L, 3L, 9L, 1L), FolderMath.normalize(listOf(1L to 7, 3L to 2, 5L to 0, 9L to 2)))
    }

    @Test
    fun moveReordersAndClamps() {
        assertEquals(listOf("b", "c", "a"), FolderMath.move(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("c", "a", "b"), FolderMath.move(listOf("a", "b", "c"), 2, 0))
        assertEquals(listOf("b", "c", "a"), FolderMath.move(listOf("a", "b", "c"), 0, 99))
        assertEquals(listOf("a", "b", "c"), FolderMath.move(listOf("a", "b", "c"), 5, 0))
    }

    @Test
    fun sortAlphabeticalUsesComparatorThenId() {
        data class It(val id: Long, val label: String)
        val items = listOf(It(3, "beta"), It(1, "Alpha"), It(2, "beta"), It(4, "alpha"))
        val sorted = FolderMath.sortAlphabetical(items, { it.label }, { it.id }) { a, b -> a.compareTo(b, ignoreCase = true) }
        assertEquals(listOf(1L, 4L, 2L, 3L), sorted.map { it.id })
    }

    @Test
    fun previewSlotsStayInsideTheIcon() {
        for (layout in FolderIconLayout.entries) {
            for (n in 0..6) for (square in listOf(false, true)) {
                val slots = FolderMath.previewSlots(layout, n, square)
                assertTrue("$layout $n count", slots.size <= minOf(n, FolderMath.MAX_PREVIEW))
                if (n > 0) assertTrue("$layout $n non-empty", slots.isNotEmpty())
                for (s in slots) {
                    val half = s.size / 2
                    assertTrue("$layout $n $s left", s.cx - half >= -0.001f)
                    assertTrue("$layout $n $s right", s.cx + half <= 1.001f)
                    assertTrue("$layout $n $s top", s.cy - half >= -0.001f)
                    assertTrue("$layout $n $s bottom", s.cy + half <= 1.001f)
                }
            }
        }
    }

    @Test
    fun gridPreviewDoesNotOverlap() {
        for (n in 2..4) for (square in listOf(false, true)) {
            val s = FolderMath.previewSlots(FolderIconLayout.GRID, n, square)
            for (i in s.indices) for (j in i + 1 until s.size) {
                val dx = kotlin.math.abs(s[i].cx - s[j].cx); val dy = kotlin.math.abs(s[i].cy - s[j].cy)
                assertTrue("$n $square", dx >= s[i].size || dy >= s[i].size)
            }
        }
    }

    @Test
    fun gridPreviewFillsSmallFoldersAndSquareShapes() {
        // Two items sit on the middle line, not in an otherwise empty top half.
        val two = FolderMath.previewSlots(FolderIconLayout.GRID, 2)
        assertTrue(two.all { it.cy == 0.5f })
        // A lone item is centred and larger than a grid quarter.
        val one = FolderMath.previewSlots(FolderIconLayout.GRID, 1).single()
        assertEquals(0.5f, one.cx, 0f); assertEquals(0.5f, one.cy, 0f)
        assertTrue(one.size > two[0].size)
        // Square backgrounds use their corners: bigger previews than on a circle.
        val round = FolderMath.previewSlots(FolderIconLayout.GRID, 4)
        val square = FolderMath.previewSlots(FolderIconLayout.GRID, 4, squareShape = true)
        assertTrue(square[0].size > round[0].size)
    }

    @Test
    fun drawOrderCoversEverySlotOnce() {
        for (layout in FolderIconLayout.entries) {
            for (n in 0..6) {
                val slots = FolderMath.previewSlots(layout, n)
                val order = FolderMath.drawOrder(layout, n)
                assertEquals("$layout $n", slots.indices.toSet(), order.toSet())
                assertEquals("$layout $n", slots.size, order.size)
            }
        }
        // Stack: first item drawn last (on top).
        assertEquals(0, FolderMath.drawOrder(FolderIconLayout.STACK, 3).last())
    }
}
