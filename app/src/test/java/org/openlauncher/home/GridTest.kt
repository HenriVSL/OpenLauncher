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
}
