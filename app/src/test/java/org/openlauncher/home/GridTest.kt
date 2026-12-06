package org.openlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

class GridTest {

    private fun app(id: Long, x: Int, y: Int, screen: Int = 0, sx: Int = 1, sy: Int = 1, subX: Int = 0, type: ItemType = ItemType.APP) =
        LayoutItem(id = id, type = type, container = Container.DESKTOP, screen = screen, cellX = x, cellY = y, spanX = sx, spanY = sy, subX = subX)

    @Test fun rectUnitsAndCells() {
        val r = GridRect.of(2, 1, 1, 0, 2, 1)
        assertEquals(5, r.ux); assertEquals(2, r.uy)
        assertEquals(2, r.cellX); assertEquals(1, r.subX); assertEquals(0, r.subY)
        assertEquals(4, r.uw)
    }

    @Test fun markAndFree() {
        val occ = GridOccupancy(4, 4)
        occ.mark(GridRect.of(1, 1, 0, 0, 2, 2), 7)
        assertFalse(occ.isFree(GridRect.of(2, 2, 0, 0, 1, 1)))
        assertTrue(occ.isFree(GridRect.of(2, 2, 0, 0, 1, 1), setOf(7L)))
        assertTrue(occ.isFree(GridRect.of(3, 0, 0, 0, 1, 4)))
        assertFalse("outside grid", occ.isFree(GridRect.of(3, 0, 0, 0, 2, 1)))
        assertEquals(setOf(7L), occ.ownersIn(GridRect.of(0, 0, 0, 0, 4, 4)))
    }

    @Test fun firstFreeReadingOrder() {
        val occ = GridOccupancy(3, 2)
        occ.mark(GridRect.of(0, 0, 0, 0, 1, 1), 1)
        occ.mark(GridRect.of(1, 0, 0, 0, 1, 1), 2)
        assertEquals(GridRect.of(2, 0, 0, 0, 1, 1), occ.findFirstFree(1, 1))
        assertEquals(GridRect.of(0, 1, 0, 0, 2, 1), occ.findFirstFree(2, 1))
        assertNull(occ.findFirstFree(2, 2))
    }

    @Test fun subgridFallsBackToHalfCells() {
        val occ = GridOccupancy(3, 1, subgrid = true)
        occ.mark(GridRect(0, 0, 1, 1), 1)          // cell 0
        occ.mark(GridRect(4, 0, 1, 1), 2)          // cell 2
        // Only cell 1 is free: a 1x1 fits at whole cell 1.
        assertEquals(GridRect(2, 0, 1, 1), occ.findFirstFree(1, 1))
        val occ2 = GridOccupancy(3, 1, subgrid = true)
        occ2.mark(GridRect(1, 0, 1, 1), 1)          // half-shifted item covers units 1-2
        // Whole cells 1 (units 2-3) is taken by unit 2; cell 2 (units 4-5) free.
        assertEquals(GridRect(4, 0, 1, 1), occ2.findFirstFree(1, 1))
        val occ3 = GridOccupancy(2, 1, subgrid = true)
        occ3.mark(GridRect(1, 0, 1, 1), 1)          // units 1-2: no whole cell free
        assertNull(GridOccupancy(2, 1, false).also { it.mark(GridRect(1, 0, 1, 1), 1) }.findFirstFree(1, 1))
        assertNull(occ3.findFirstFree(1, 1))        // only unit 0 and 3 free, never two adjacent
    }

    @Test fun nearestFree() {
        val occ = GridOccupancy(4, 4)
        occ.mark(GridRect.of(1, 1, 0, 0, 1, 1), 1)
        assertEquals(GridRect.of(0, 1, 0, 0, 1, 1).let { setOf(it, GridRect.of(2, 1, 0, 0, 1, 1), GridRect.of(1, 0, 0, 0, 1, 1), GridRect.of(1, 2, 0, 0, 1, 1)) }
            .contains(occ.findNearestFree(2, 2, 1, 1)), true)
    }

    @Test fun snapClampsAndRounds() {
        val occ = GridOccupancy(4, 4, subgrid = false)
        assertEquals(GridRect(2, 0, 1, 1), occ.snap(1, -3, 1, 1))
        assertEquals(GridRect(4, 6, 2, 1), occ.snap(7, 7, 2, 1))
        val sub = GridOccupancy(4, 4, subgrid = true)
        assertEquals(GridRect(1, 3, 1, 1), sub.snap(1, 3, 1, 1))
    }

    @Test fun findOnDesktopCurrentThenLaterThenNewPage() {
        val full = (0 until 2).flatMap { x -> (0 until 2).map { y -> app((x * 2 + y + 1).toLong(), x, y, screen = 1) } }
        val items = full + app(10, 0, 0, screen = 0)
        // Page 1 is full, page 2 empty: from page 1 go to page 2.
        val f = Placement.findOnDesktop(items, 3, 1, 2, 2, false, 1, 1)
        assertEquals(2, f.screen); assertFalse(f.addsPage)
        // From page 0, free cell on page 0 itself.
        val g = Placement.findOnDesktop(items, 3, 0, 2, 2, false, 1, 1)
        assertEquals(0, g.screen); assertEquals(GridRect(2, 0, 1, 1), g.rect)
        // All pages full from current onward: new page.
        val h = Placement.findOnDesktop(full, 2, 1, 2, 2, false, 1, 1)
        assertEquals(2, h.screen); assertTrue(h.addsPage)
    }

    @Test fun pagesNeededCoversItems() {
        assertEquals(3, Placement.pagesNeeded(listOf(app(1, 0, 0, screen = 2)), 1))
        assertEquals(2, Placement.pagesNeeded(emptyList(), 2))
        assertEquals(1, Placement.pagesNeeded(emptyList(), 0))
    }

    private val types = mapOf(1L to ItemType.APP, 2L to ItemType.FOLDER, 3L to ItemType.WIDGET)

    @Test fun dropOnIconMakesFolder() {
        val occ = GridOccupancy(4, 4)
        occ.mark(GridRect.of(0, 0, 0, 0, 1, 1), 1)
        val d = DropPlanner.decide(occ, GridRect.of(0, 0, 0, 0, 1, 1), true, 9, 1, types::get, false)
        assertEquals(DropDecision.CreateFolder(1), d)
    }

    @Test fun dropOnFolderAdds() {
        val occ = GridOccupancy(4, 4)
        occ.mark(GridRect.of(0, 0, 0, 0, 1, 1), 2)
        assertEquals(DropDecision.AddToFolder(2), DropPlanner.decide(occ, GridRect.of(0, 0, 0, 0, 1, 1), true, 9, 2, types::get, false))
    }

    @Test fun dropOnOccupiedGoesToNearestFree() {
        val occ = GridOccupancy(2, 1)
        occ.mark(GridRect.of(0, 0, 0, 0, 1, 1), 3)
        val d = DropPlanner.decide(occ, GridRect.of(0, 0, 0, 0, 1, 1), true, 9, 0, types::get, false)
        assertEquals(DropDecision.Place(GridRect.of(1, 0, 0, 0, 1, 1)), d)
    }

    @Test fun dropOverlapAllowed() {
        val occ = GridOccupancy(1, 1)
        occ.mark(GridRect(0, 0, 1, 1), 3)
        assertEquals(DropDecision.Reject, DropPlanner.decide(occ, GridRect(0, 0, 1, 1), false, 9, 0, types::get, false))
        assertEquals(DropDecision.Place(GridRect(0, 0, 1, 1)), DropPlanner.decide(occ, GridRect(0, 0, 1, 1), false, 9, 0, types::get, true))
    }

    @Test fun movingItemIgnoresItself() {
        val occ = GridOccupancy(2, 2)
        occ.mark(GridRect(0, 0, 2, 2), 5)
        assertEquals(DropDecision.Place(GridRect(0, 0, 2, 2)), DropPlanner.decide(occ, GridRect(0, 0, 2, 2), false, 5, 0, types::get, false))
    }

    @Test fun widgetNeverMakesFolder() {
        val occ = GridOccupancy(2, 2)
        occ.mark(GridRect(0, 0, 1, 1), 1)
        val d = DropPlanner.decide(occ, GridRect(0, 0, 1, 1), false, 9, 1, types::get, false)
        assertTrue(d is DropDecision.Place)
    }

    @Test
    fun fitToGridMovesItemsThatNoLongerFit() {
        fun icon(id: Long, x: Int, y: Int, screen: Int = 0) =
            LayoutItem(id = id, type = ItemType.APP, container = Container.DESKTOP, screen = screen, cellX = x, cellY = y)
        val items = listOf(
            icon(1, 0, 0),
            icon(2, 4, 5), // outside a 4×5 grid in both directions
            icon(3, 0, 4),
            LayoutItem(id = 4, type = ItemType.WIDGET, container = Container.DESKTOP, cellX = 2, cellY = 0, spanX = 5, spanY = 2),
        )
        val moved = Placement.fitToGrid(items, 1, columns = 4, rows = 5, subgrid = false).associateBy { it.id }
        assertEquals(setOf(2L, 4L), moved.keys)
        // Shifted into the last free cell nearest its old spot, same page.
        assertEquals(0, moved.getValue(2).screen)
        assertEquals(3 to 4, moved.getValue(2).cellX to moved.getValue(2).cellY)
        // Widget spans are clamped to the grid; its shifted spot overlaps item 1, so it takes the first free area.
        val w = moved.getValue(4)
        assertEquals(4 to 2, w.spanX to w.spanY)
        assertEquals(0 to 1, w.cellX to w.cellY)
    }

    @Test
    fun fitToGridAppendsAPageWhenFull() {
        val full = (0 until 4).map { i ->
            LayoutItem(id = i + 1L, type = ItemType.APP, container = Container.DESKTOP, cellX = i % 2, cellY = i / 2)
        }
        val extra = LayoutItem(id = 9, type = ItemType.APP, container = Container.DESKTOP, cellX = 3, cellY = 3)
        val moved = Placement.fitToGrid(full + extra, 1, columns = 2, rows = 2, subgrid = false)
        assertEquals(1, moved.size)
        assertEquals(1, moved[0].screen)
        assertEquals(0 to 0, moved[0].cellX to moved[0].cellY)
        assertTrue(Placement.fitToGrid(full, 1, 2, 2, false).isEmpty())
    }
}
