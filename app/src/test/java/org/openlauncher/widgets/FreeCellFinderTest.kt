package org.openlauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeCellFinderTest {
    private val finder = FreeCellFinder(columns = 4, rows = 3)

    @Test fun emptyPageUsesTopLeft() {
        assertEquals(CellPlacement(0, 0, 0, false), finder.find(emptyMap(), 1, 0, 1, 1))
    }

    @Test fun scansRowByRow() {
        val occupied = mapOf(0 to listOf(CellRect(0, 0, 2, 1)))
        assertEquals(CellPlacement(0, 2, 0, false), finder.find(occupied, 1, 0, 1, 1))
        assertEquals(CellPlacement(0, 2, 0, false), finder.find(occupied, 1, 0, 2, 1))
        assertEquals(CellPlacement(0, 0, 1, false), finder.find(occupied, 1, 0, 3, 1))
    }

    @Test fun preferredPageFirstThenLaterThenEarlier() {
        val full = listOf(CellRect(0, 0, 4, 3))
        val occupied = mapOf(0 to emptyList(), 1 to full, 2 to emptyList<CellRect>())
        assertEquals(1 + 1, finder.find(occupied, 3, 1, 1, 1).screen)
        val occupied2 = mapOf(1 to full, 2 to full)
        assertEquals(0, finder.find(occupied2, 3, 1, 1, 1).screen)
    }

    @Test fun addsPageWhenEverythingIsFull() {
        val full = listOf(CellRect(0, 0, 4, 3))
        assertEquals(CellPlacement(2, 0, 0, true), finder.find(mapOf(0 to full, 1 to full), 2, 0, 1, 1))
    }

    @Test fun itemsOnPagesBeyondCountAreRespected() {
        val full = listOf(CellRect(0, 0, 4, 3))
        assertEquals(CellPlacement(2, 0, 0, true), finder.find(mapOf(0 to full, 1 to full), 1, 0, 1, 1))
    }

    @Test fun oversizedSpansAreClamped() {
        assertEquals(CellPlacement(0, 0, 0, false), finder.find(emptyMap(), 1, 0, 9, 9))
    }

    @Test fun subgridShiftOccupiesExtraCell() {
        assertEquals(CellRect(1, 1, 2, 1), FreeCellFinder.footprint(1, 1, 1, 1, subX = 1, subY = 0))
        val page = finder.Page(listOf(FreeCellFinder.footprint(0, 0, 1, 1, 1, 1)))
        assertFalse(page.isFree(1, 1, 1, 1))
        assertTrue(page.isFree(2, 0, 1, 1))
    }

    @Test fun pageReportsNoSpaceWhenFull() {
        assertNull(finder.Page(listOf(CellRect(0, 0, 4, 3))).findFree(1, 1))
    }
}
