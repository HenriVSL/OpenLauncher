package org.openlauncher.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.settings.FeedTransition

class FeedLogicTest {
    private val slop = 10f

    @Test fun openSwipeNeedsClearRightwardMotion() {
        assertTrue(FeedLogic.isOpenSwipe(30f, 5f, slop))
        assertFalse(FeedLogic.isOpenSwipe(8f, 0f, slop))
        assertFalse(FeedLogic.isOpenSwipe(-30f, 0f, slop))
        assertFalse(FeedLogic.isOpenSwipe(30f, 28f, slop)) // diagonal
        assertTrue(FeedLogic.isCloseSwipe(-30f, 5f, slop))
        assertFalse(FeedLogic.isCloseSwipe(30f, 5f, slop))
    }

    @Test fun abandonsOnVerticalOrWrongDirection() {
        assertTrue(FeedLogic.abandons(2f, 20f, slop, opening = true))
        assertTrue(FeedLogic.abandons(-20f, 0f, slop, opening = true))
        assertFalse(FeedLogic.abandons(5f, 3f, slop, opening = true))
        assertTrue(FeedLogic.abandons(20f, 0f, slop, opening = false))
    }

    @Test fun edgeExclusionIsCentredStrip() {
        assertEquals(listOf(0, 1000, 96, 1600), FeedLogic.edgeExclusion(1344, 2600, 96f, 600f).toList())
        // Never taller than the window.
        assertEquals(listOf(0, 0, 96, 400), FeedLogic.edgeExclusion(1344, 400, 96f, 600f).toList())
    }

    @Test fun startsFromFirstPageOrEdge() {
        assertTrue(FeedLogic.mayStart(500f, 80f, page = 0, infiniteScroll = false, edgeSwipe = false))
        assertFalse(FeedLogic.mayStart(500f, 80f, page = 1, infiniteScroll = false, edgeSwipe = false))
        // Infinite scroll wraps page 0 to the last page, so only the edge swipe reaches the feed.
        assertFalse(FeedLogic.mayStart(500f, 80f, page = 0, infiniteScroll = true, edgeSwipe = false))
        assertTrue(FeedLogic.mayStart(40f, 80f, page = 3, infiniteScroll = true, edgeSwipe = true))
        assertFalse(FeedLogic.mayStart(120f, 80f, page = 3, infiniteScroll = false, edgeSwipe = true))
    }

    @Test fun settleUsesFlingThenDistance() {
        assertTrue(FeedLogic.settleOpen(0.1f, 2000f, 500f, startedOpen = false))
        assertFalse(FeedLogic.settleOpen(0.9f, -2000f, 500f, startedOpen = true))
        assertTrue(FeedLogic.settleOpen(0.6f, 100f, 500f, startedOpen = false))
        assertFalse(FeedLogic.settleOpen(0.4f, -100f, 500f, startedOpen = true))
    }

    @Test fun openingAndClosingCommitAtTheSameDistance() {
        // Opening: 35% of the width travelled from closed commits; less snaps back.
        assertTrue(FeedLogic.settleOpen(0.36f, 0f, 500f, startedOpen = false))
        assertFalse(FeedLogic.settleOpen(0.30f, 0f, 500f, startedOpen = false))
        // Closing: the same 35% travelled from open (progress 0.64) commits; less stays open.
        assertFalse(FeedLogic.settleOpen(0.64f, 0f, 500f, startedOpen = true))
        assertTrue(FeedLogic.settleOpen(0.70f, 0f, 500f, startedOpen = true))
    }

    @Test fun transitionTransforms() {
        val page = FeedLogic.transform(FeedTransition.PAGE, 0.25f, 1000f)
        assertEquals(-750f, page.feedTranslationX, 0.01f)
        assertEquals(250f, page.homeTranslationX, 0.01f)
        assertEquals(1f, page.feedAlpha, 0f)
        val slide = FeedLogic.transform(FeedTransition.SLIDE, 0.25f, 1000f)
        assertEquals(-750f, slide.feedTranslationX, 0.01f)
        assertEquals(0f, slide.homeTranslationX, 0f)
        val fade = FeedLogic.transform(FeedTransition.FADE, 0.25f, 1000f)
        assertEquals(0f, fade.feedTranslationX, 0f)
        assertEquals(0.25f, fade.feedAlpha, 0.001f)
        val clamped = FeedLogic.transform(FeedTransition.PAGE, 1.7f, 1000f)
        assertEquals(0f, clamped.feedTranslationX, 0f)
        assertEquals(1000f, clamped.homeTranslationX, 0f)
    }
}
