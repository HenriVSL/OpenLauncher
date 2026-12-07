package org.openlauncher.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedLayoutTest {

    @Test fun initialHeightFromTargetCellsOrMinHeight() {
        // Android 12+ default size wins.
        assertEquals(240, FeedLayout.initialHeightDp(targetCellHeight = 2, minHeightDp = 40, cellHeightDp = 120, maxDp = 800))
        // Otherwise the minimum height rounded up to whole cells.
        assertEquals(240, FeedLayout.initialHeightDp(0, 130, 120, 800))
        assertEquals(120, FeedLayout.initialHeightDp(0, 40, 120, 800))
        // No size information at all.
        assertEquals(FeedLayout.DEFAULT_HEIGHT_DP, FeedLayout.initialHeightDp(0, 0, 120, 800))
        // Clamped to the allowed range.
        assertEquals(500, FeedLayout.initialHeightDp(6, 0, 120, 500))
        assertEquals(FeedLayout.MIN_HEIGHT_DP, FeedLayout.initialHeightDp(0, 10, 0, 800))
    }

    @Test fun clampKeepsMinimumEvenWithTinyMax() {
        assertEquals(FeedLayout.MIN_HEIGHT_DP, FeedLayout.clampHeight(10, 20))
        assertEquals(300, FeedLayout.clampHeight(300, 400))
        assertEquals(400, FeedLayout.clampHeight(900, 400))
    }

    @Test fun nextOrderAppends() {
        assertEquals(0, FeedLayout.nextOrder(emptyList()))
        assertEquals(6, FeedLayout.nextOrder(listOf(0, 5, 2)))
    }

    @Test fun moveUpAndDown() {
        val ids = listOf(1L, 2L, 3L)
        assertFalse(FeedLayout.canMove(ids, 1L, -1))
        assertTrue(FeedLayout.canMove(ids, 1L, 1))
        assertFalse(FeedLayout.canMove(ids, 3L, 1))
        assertFalse(FeedLayout.canMove(ids, 9L, 1))
        assertEquals(listOf(2L, 1L, 3L), FeedLayout.move(ids, 1L, 1))
        assertEquals(listOf(1L, 3L, 2L), FeedLayout.move(ids, 3L, -1))
        assertEquals(ids, FeedLayout.move(ids, 3L, 1))
    }

    @Test fun reorderMovesOneElement() {
        assertEquals(listOf("b", "c", "a"), FeedLayout.reorder(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("c", "a", "b"), FeedLayout.reorder(listOf("a", "b", "c"), 2, 0))
        assertEquals(listOf("a", "b"), FeedLayout.reorder(listOf("a", "b"), 0, 5))
    }

    @Test fun dropIndexCrossesNeighbourCentres() {
        // Three widgets: 0..100, 112..212, 224..424.
        val tops = listOf(0, 112, 224)
        val heights = listOf(100, 100, 200)
        assertEquals(0, FeedLayout.dropIndex(tops, heights, 0, 150f))
        assertEquals(1, FeedLayout.dropIndex(tops, heights, 0, 170f))
        assertEquals(2, FeedLayout.dropIndex(tops, heights, 0, 330f))
        assertEquals(0, FeedLayout.dropIndex(tops, heights, 2, 40f))
        assertEquals(2, FeedLayout.dropIndex(tops, heights, 2, 300f))
    }

    @Test fun neighboursShiftByTheDraggedSlot() {
        assertEquals(-112, FeedLayout.shiftFor(1, from = 0, to = 2, slot = 112))
        assertEquals(-112, FeedLayout.shiftFor(2, 0, 2, 112))
        assertEquals(0, FeedLayout.shiftFor(0, 0, 2, 112))
        assertEquals(112, FeedLayout.shiftFor(0, 2, 0, 112))
        assertEquals(0, FeedLayout.shiftFor(2, 0, 1, 112))
    }
}
