package org.openlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.home.ResizeMath.Edge
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

class ReorderTest {

    private fun cell(x: Int, y: Int, sx: Int = 1, sy: Int = 1) = GridRect(x * 2, y * 2, sx, sy)

    /** Applies [moves] and checks nothing overlaps [target] or each other, everything in the grid. */
    private fun assertValid(occ: GridOccupancy, target: GridRect, dragged: Long, moves: Map<Long, GridRect>) {
        val after = occ.rects.filterKeys { it != dragged }.toMutableMap()
        after.putAll(moves)
        for ((id, r) in after) {
            assertTrue("$id inside grid", occ.fits(r))
            assertFalse("$id clear of target", r.overlaps(target))
            for ((other, o) in after) if (other != id) assertFalse("$id vs $other", r.overlaps(o))
        }
    }

    @Test fun freeTargetNeedsNoMoves() {
        val occ = GridOccupancy(4, 4)
        occ.mark(cell(0, 0), 1)
        assertEquals(emptyMap<Long, GridRect>(), Reorder.solve(occ, cell(1, 0), 9))
    }

    @Test fun pushesRowAlongDragDirection() {
        // Row: [1][2][3][ ]  drop on cell 1 moving right: 2 and 3 shift right by one.
        val occ = GridOccupancy(4, 1)
        occ.mark(cell(0, 0), 1); occ.mark(cell(1, 0), 2); occ.mark(cell(2, 0), 3)
        val target = cell(1, 0)
        val moves = Reorder.solve(occ, target, 9, hintX = 1f)
        assertNotNull(moves)
        assertEquals(mapOf(2L to cell(2, 0), 3L to cell(3, 0)), moves)
        assertValid(occ, target, 9, moves!!)
    }

    @Test fun draggedItemsOldSpotIsFree() {
        // [9][1] dragging 9 onto 1: 1 simply takes 9's old cell.
        val occ = GridOccupancy(2, 1)
        occ.mark(cell(0, 0), 9); occ.mark(cell(1, 0), 1)
        val moves = Reorder.solve(occ, cell(1, 0), 9, hintX = 1f)
        assertEquals(mapOf(1L to cell(0, 0)), moves)
    }

    @Test fun fullGridHasNoSolution() {
        val occ = GridOccupancy(2, 1)
        occ.mark(cell(0, 0), 1); occ.mark(cell(1, 0), 2)
        assertNull(Reorder.solve(occ, cell(0, 0), 9))
    }

    @Test fun widgetsMoveWithTheirSpan() {
        // 2x2 widget at top-left of a 4x4 grid; drop a 1x1 on its corner: the widget moves as a whole.
        val occ = GridOccupancy(4, 4)
        occ.mark(cell(0, 0, 2, 2), 5)
        val target = cell(0, 0)
        val moves = Reorder.solve(occ, target, 9)!!
        val w = moves.getValue(5L)
        assertEquals(2, w.spanX); assertEquals(2, w.spanY)
        assertValid(occ, target, 9, moves)
    }

    @Test fun droppingAWidgetPushesSeveralIcons() {
        val occ = GridOccupancy(4, 3)
        occ.mark(cell(0, 0), 1); occ.mark(cell(1, 0), 2); occ.mark(cell(0, 1), 3)
        val target = cell(0, 0, 2, 2)
        val moves = Reorder.solve(occ, target, 9)!!
        assertEquals(setOf(1L, 2L, 3L), moves.keys)
        assertValid(occ, target, 9, moves)
    }

    @Test fun subgridPushMovesByHalfCells() {
        // Target half overlaps item 1 (units 3-4 vs 2-3): pushing right needs only half a cell.
        val occ = GridOccupancy(3, 1, subgrid = true)
        occ.mark(GridRect(2, 0, 1, 1), 1)
        val partial = GridRect(1, 0, 1, 1)
        val moves = Reorder.solve(occ, partial, 9, hintX = 1f)!!
        assertEquals(GridRect(3, 0, 1, 1), moves[1L])
        assertValid(occ, partial, 9, moves)
        assertEquals(emptyMap<Long, GridRect>(), Reorder.solve(occ, GridRect(4, 0, 1, 1), 9))
    }

    @Test fun plannerUsesReorderOnlyWhenAsked() {
        val occ = GridOccupancy(3, 1)
        occ.mark(cell(0, 0), 1)
        val types = mapOf(1L to ItemType.APP)
        val plain = DropPlanner.decide(occ, cell(0, 0), true, 9, 0, types::get, false)
        assertEquals(DropDecision.Place(cell(1, 0)), plain)
        val pushed = DropPlanner.decide(occ, cell(0, 0), true, 9, 0, types::get, false, reorder = true, hintX = 1f)
        assertEquals(DropDecision.Place(cell(0, 0), mapOf(1L to cell(1, 0))), pushed)
        // Overlap when placing bypasses the reorder.
        val overlap = DropPlanner.decide(occ, cell(0, 0), true, 9, 0, types::get, true, reorder = false)
        assertEquals(DropDecision.Place(cell(0, 0)), overlap)
        // The folder zone still wins over a push.
        assertEquals(DropDecision.CreateFolder(1), DropPlanner.decide(occ, cell(0, 0), true, 9, 1, types::get, false, reorder = true))
    }

    @Test fun plannerFallsBackToNearestFreeWithoutSolution() {
        // A 2x1 target in a grid where pushing cannot clear it, but a free spot exists elsewhere.
        val occ = GridOccupancy(2, 2)
        occ.mark(cell(0, 0), 1); occ.mark(cell(1, 0), 2); occ.mark(cell(0, 1), 3)
        val d = DropPlanner.decide(occ, cell(0, 0, 2, 1), false, 9, 0, { ItemType.APP }, false, reorder = true)
        assertEquals(DropDecision.Reject, d)
        val d2 = DropPlanner.decide(occ, cell(0, 0), false, 9, 0, { ItemType.APP }, false, reorder = true)
        assertTrue(d2 is DropDecision.Place)
        assertValid(occ, cell(0, 0), 9, (d2 as DropDecision.Place).moves)
    }

    @Test fun occupancyRemembersRects() {
        val occ = GridOccupancy(3, 3)
        occ.mark(cell(1, 1), 4)
        assertEquals(cell(1, 1), occ.rects[4L])
        occ.unmark(cell(1, 1))
        assertNull(occ.rects[4L])
    }

    // ---- Dock overflow ----

    private fun dock(id: Long, slot: Int, page: Int = 0) =
        LayoutItem(id = id, type = ItemType.APP, container = Container.DOCK, screen = page, cellX = slot)

    @Test fun dockOverflowGoesToNextDockPage() {
        val items = (0 until 5).map { dock(it + 1L, it) }
        val moved = Placement.fitDock(items, slots = 4, dockPages = 2, desktopPages = 1, columns = 4, rows = 4, subgrid = true)
        assertEquals(1, moved.size)
        val m = moved[0]
        assertEquals(5L, m.id)
        assertEquals(Container.DOCK, m.container)
        assertEquals(1 to 0, m.screen to m.cellX)
    }

    @Test fun dockOverflowUsesFreeSlotOnSamePageFirst() {
        val items = listOf(dock(1, 0), dock(2, 4))
        val moved = Placement.fitDock(items, 3, 1, 1, 4, 4, false)
        assertEquals(listOf(dock(2, 1)), moved)
    }

    @Test fun dockOverflowFallsBackToDesktop() {
        val items = (0 until 5).map { dock(it + 1L, it) } +
            LayoutItem(id = 20, type = ItemType.APP, container = Container.DESKTOP, cellX = 0, cellY = 0)
        val moved = Placement.fitDock(items, 3, 1, 1, columns = 2, rows = 1, subgrid = false).associateBy { it.id }
        assertEquals(setOf(4L, 5L), moved.keys)
        val a = moved.getValue(4L)
        assertEquals(Container.DESKTOP, a.container)
        assertEquals(Triple(0, 1, 0), Triple(a.screen, a.cellX, a.cellY))
        // The page is now full: the next one goes to a new page.
        val b = moved.getValue(5L)
        assertEquals(Triple(1, 0, 0), Triple(b.screen, b.cellX, b.cellY))
    }

    @Test fun dockThatFitsIsUntouched() {
        assertTrue(Placement.fitDock(listOf(dock(1, 0), dock(2, 3)), 5, 1, 1, 5, 6, true).isEmpty())
    }

    // ---- Subgrid resize ----

    @Test fun subgridResizeSnapsToHalfCells() {
        val occ = GridOccupancy(5, 6)
        val start = GridRect(0, 0, 2, 2)
        occ.mark(start, 1)
        // Right edge dragged half a cell: the left edge gives way so the span stays whole.
        assertEquals(GridRect(1, 0, 2, 2), ResizeMath.resize(occ, start, Edge.RIGHT, 0.5f, 1, false, subgrid = true))
        // A cell and a half: the dragged edge stays at 3.5 cells; 4 cells would cross the grid's
        // left edge, so the widget spans 3 cells starting half a cell in.
        assertEquals(GridRect(1, 0, 3, 2), ResizeMath.resize(occ, start, Edge.RIGHT, 1.5f, 1, false, subgrid = true))
        // Without subgrid the same drag rounds to whole cells.
        assertEquals(GridRect(0, 0, 4, 2), ResizeMath.resize(occ, start, Edge.RIGHT, 1.5f, 1, false, subgrid = false))
    }

    @Test fun subgridResizeLeftEdgeLandsOnHalfCell() {
        val occ = GridOccupancy(5, 6)
        val start = GridRect(4, 4, 2, 2)
        occ.mark(start, 1)
        // Dragging the left edge out by half a cell grows to 3 cells; the right edge gives the other half.
        assertEquals(GridRect(3, 4, 3, 2), ResizeMath.resize(occ, start, Edge.LEFT, -0.5f, 1, false, subgrid = true))
        // Shrinking by half a cell from the top: 1 cell tall, starting half a cell lower.
        assertEquals(GridRect(4, 5, 2, 1), ResizeMath.resize(occ, start, Edge.TOP, 0.5f, 1, false, subgrid = true))
    }

    @Test fun subgridResizeStopsAtNeighbour() {
        val occ = GridOccupancy(5, 1, subgrid = true)
        val start = GridRect(0, 0, 1, 1)
        occ.mark(start, 1)
        occ.mark(GridRect(5, 0, 1, 1), 2) // neighbour from unit 5
        // Wants 2.5 cells (units 0-5): blocked, so the largest fit short of unit 5.
        val r = ResizeMath.resize(occ, start, Edge.RIGHT, 2f, 1, false, subgrid = true)
        assertTrue(r.ux + r.uw <= 5)
        assertTrue(occ.isFree(r, setOf(1L)))
    }

    // ---- Layout math ----

    @Test fun autoPaddingEvensOutWideCells() {
        val d = 1f
        // Portrait-ish cells: just the base margin.
        assertEquals(12f, HomeLayoutMath.autoPadding(true, 400f, 600f, 5, 6, d), 0.01f)
        assertEquals(8f, HomeLayoutMath.autoPadding(false, 400f, 600f, 5, 6, d), 0.01f)
        // Landscape: wide, short cells get side padding (capped at 15%).
        val side = HomeLayoutMath.autoPadding(true, 800f, 300f, 5, 6, d)
        assertTrue(side > 12f)
        assertTrue(side <= 800f * 0.15f + 0.01f)
    }

    @Test fun dockAutoPaddingAlignsWithColumns() {
        // 4 dock icons under 5 columns of 80 px: the dock is 320 px wide, centred.
        assertEquals(40f, HomeLayoutMath.dockSidePadding(400f, 0f, 5, 4), 0.01f)
        assertEquals(10f, HomeLayoutMath.dockSidePadding(400f, 10f, 5, 5), 0.01f)
        assertEquals(10f, HomeLayoutMath.dockSidePadding(400f, 10f, 4, 6), 0.01f)
    }

    @Test fun paddingStepsAreDistinct() {
        val values = org.openlauncher.data.PaddingStep.entries.filter { it != org.openlauncher.data.PaddingStep.AUTO }
            .map { HomeConfig.paddingDp(it, -1) }
        assertEquals(values.sorted(), values)
        assertEquals(values.size, values.toSet().size)
    }
}

class SubgridSnapTest {
    @Test fun wholeCellsWithoutSubgrid() {
        val occ = GridOccupancy(4, 4, subgrid = false)
        assertEquals(GridRect(2, 0, 1, 1), occ.snapPoint(1.1f, -0.4f, 1, 1))
        assertEquals(GridRect(2, 2, 1, 1), occ.snapPoint(2.9f, 2.4f, 1, 1))
    }

    @Test fun halfCellsWithSubgridButWholeCellsFavoured() {
        val occ = GridOccupancy(4, 4, subgrid = true)
        // Near a whole cell (within 0.3 cells): whole cell.
        assertEquals(GridRect(2, 2, 1, 1), occ.snapPoint(2.5f, 1.5f, 1, 1))
        // Close to the half: half cell.
        assertEquals(GridRect(3, 3, 1, 1), occ.snapPoint(3.1f, 2.8f, 1, 1))
        // Clamped inside the grid (a 1x1 tops out at unit 6).
        assertEquals(GridRect(6, 0, 1, 1), occ.snapPoint(7.2f, -3f, 1, 1))
        // Widgets snap the same way with their span.
        assertEquals(GridRect(1, 0, 2, 2), occ.snapPoint(1f, 0.2f, 2, 2))
    }
}
