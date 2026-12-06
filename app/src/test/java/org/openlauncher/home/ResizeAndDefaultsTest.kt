package org.openlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Test
import org.openlauncher.home.ResizeMath.Edge

class ResizeAndDefaultsTest {

    @Test fun growRightSnapsToCells() {
        val occ = GridOccupancy(5, 6)
        val start = GridRect.of(0, 0, 0, 0, 2, 2)
        occ.mark(start, 1)
        assertEquals(GridRect.of(0, 0, 0, 0, 4, 2), ResizeMath.resize(occ, start, Edge.RIGHT, 1.6f, 1, false))
        assertEquals(GridRect.of(0, 0, 0, 0, 2, 2), ResizeMath.resize(occ, start, Edge.RIGHT, 0.4f, 1, false))
    }

    @Test fun clampedToGrid() {
        val occ = GridOccupancy(5, 6)
        val start = GridRect.of(3, 0, 0, 0, 2, 1)
        assertEquals(GridRect.of(3, 0, 0, 0, 2, 1), ResizeMath.resize(occ, start, Edge.RIGHT, 3f, 1, false))
        assertEquals(GridRect.of(0, 0, 0, 0, 5, 1), ResizeMath.resize(occ, start, Edge.LEFT, -5f, 1, false))
    }

    @Test fun leftAndTopKeepOppositeEdge() {
        val occ = GridOccupancy(5, 6)
        val start = GridRect.of(2, 2, 0, 0, 2, 2)
        assertEquals(GridRect.of(1, 2, 0, 0, 3, 2), ResizeMath.resize(occ, start, Edge.LEFT, -1f, 1, false))
        assertEquals(GridRect.of(2, 3, 0, 0, 2, 1), ResizeMath.resize(occ, start, Edge.TOP, 1f, 1, false))
        // Minimum one cell.
        assertEquals(GridRect.of(3, 2, 0, 0, 1, 2), ResizeMath.resize(occ, start, Edge.LEFT, 4f, 1, false))
    }

    @Test fun stopsBeforeOtherItemsUnlessOverlap() {
        val occ = GridOccupancy(5, 6)
        val start = GridRect.of(0, 0, 0, 0, 1, 1)
        occ.mark(start, 1)
        occ.mark(GridRect.of(3, 0, 0, 0, 1, 1), 2)
        assertEquals(GridRect.of(0, 0, 0, 0, 3, 1), ResizeMath.resize(occ, start, Edge.RIGHT, 4f, 1, false))
        assertEquals(GridRect.of(0, 0, 0, 0, 5, 1), ResizeMath.resize(occ, start, Edge.RIGHT, 4f, 1, true))
    }

    @Test fun defaultLayoutDockOrderAndFallback() {
        val plan = DefaultLayoutPlanner.plan(
            dockCandidates = listOf("phone", null, "browser", "phone", "camera"),
            pageCandidates = listOf("gallery", "browser", "maps"),
            allApps = listOf("alarm", "browser", "calc", "gallery"),
            dockSlots = 5, columns = 5, rows = 6,
        )
        // Missing messages role and duplicate phone are skipped, filled from allApps in order.
        assertEquals(listOf("phone", "browser", "camera", "alarm", "calc"), plan.dock)
        // Browser is already in the dock; page apps go to the bottom row.
        assertEquals(listOf("gallery" to DefaultLayoutPlanner.Cell(0, 5), "maps" to DefaultLayoutPlanner.Cell(1, 5)), plan.page)
    }

    @Test fun defaultLayoutWrapsRowsUpward() {
        val plan = DefaultLayoutPlanner.plan(
            dockCandidates = emptyList(), pageCandidates = listOf("a", "b", "c"),
            allApps = emptyList(), dockSlots = 0, columns = 2, rows = 4, maxPageApps = 3,
        )
        assertEquals(DefaultLayoutPlanner.Cell(0, 2), plan.page[2].second)
        assertEquals(emptyList<String>(), plan.dock)
    }
}
