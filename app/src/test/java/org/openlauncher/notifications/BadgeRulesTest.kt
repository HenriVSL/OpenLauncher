package org.openlauncher.notifications

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.BadgeSize
import org.openlauncher.data.BadgeStyle

class BadgeRulesTest {

    private fun facts(
        summary: Boolean = false, ongoing: Boolean = false, fgs: Boolean = false,
        channel: Boolean = true, none: Boolean = false, number: Int = 0, empty: Boolean = false,
    ) = NotificationFacts(summary, ongoing, fgs, channel, none, number, empty)

    @Test fun plainNotificationCounts() {
        assertTrue(BadgeRules.countsTowardBadge(facts()))
    }

    @Test fun excludedKindsDontCount() {
        assertFalse(BadgeRules.countsTowardBadge(facts(summary = true)))
        assertFalse(BadgeRules.countsTowardBadge(facts(ongoing = true)))
        assertFalse(BadgeRules.countsTowardBadge(facts(fgs = true)))
        assertFalse(BadgeRules.countsTowardBadge(facts(channel = false)))
        assertFalse(BadgeRules.countsTowardBadge(facts(none = true)))
        assertFalse(BadgeRules.countsTowardBadge(facts(empty = true)))
    }

    @Test fun countUsesNumberOrOne() {
        val list = listOf(facts(), facts(number = 5), facts(summary = true, number = 6), facts(ongoing = true))
        assertEquals(6, BadgeRules.count(list))
        assertEquals(0, BadgeRules.count(emptyList()))
    }

    @Test fun labelCapsAt99() {
        assertEquals("", BadgeRules.label(0))
        assertEquals("1", BadgeRules.label(1))
        assertEquals("99", BadgeRules.label(99))
        assertEquals("99+", BadgeRules.label(100))
        assertEquals("99+", BadgeRules.label(12345))
    }

    @Test fun rollUpCountsEachKeyOnce() {
        val counts = mapOf("mail" to 3, "chat" to 2)
        assertEquals(5, BadgeRules.rollUp(listOf("mail", "chat", "mail", "clock")) { counts[it] ?: 0 })
        assertEquals(0, BadgeRules.rollUp(emptyList<String>()) { 1 })
    }

    @Test fun sizesShrinkAndScaleWithIcon() {
        for (style in BadgeStyle.entries) {
            val l = BadgeSizing.heightPx(120, style, BadgeSize.LARGE)
            val m = BadgeSizing.heightPx(120, style, BadgeSize.MEDIUM)
            val s = BadgeSizing.heightPx(120, style, BadgeSize.SMALL)
            assertTrue("$style", l > m && m > s)
            assertTrue(BadgeSizing.heightPx(240, style, BadgeSize.MEDIUM) > m)
        }
        assertEquals(4, BadgeSizing.heightPx(1, BadgeStyle.DOTS, BadgeSize.SMALL))
        assertTrue(BadgeSizing.heightPx(120, BadgeStyle.DYNAMIC, BadgeSize.MEDIUM) > BadgeSizing.heightPx(120, BadgeStyle.DOTS, BadgeSize.MEDIUM))
    }

    @Test fun pillWidensForLongLabels() {
        assertEquals(30, BadgeSizing.pillWidthPx(30, "7", 10f))
        val two = BadgeSizing.pillWidthPx(30, "42", 10f)
        val three = BadgeSizing.pillWidthPx(30, "99+", 10f)
        assertTrue(two >= 30)
        assertTrue(three > two)
    }

    @Test fun dominantColourPicksSaturatedHue() {
        val red = 0xFFE53935.toInt()
        val white = 0xFFFFFFFF.toInt()
        val clear = 0x00000000
        val px = IntArray(100) { i -> when { i < 40 -> red; i < 90 -> white; else -> clear } }
        val c = BadgeColors.dominant(px)!!
        assertEquals(red, c)
    }

    @Test fun dominantColourNullForGreyIcons() {
        assertNull(BadgeColors.dominant(IntArray(64) { 0xFF808080.toInt() }))
        assertNull(BadgeColors.dominant(IntArray(64) { 0 }))
    }

    @Test fun onColorContrasts() {
        assertEquals(0xFFFFFFFF.toInt(), BadgeColors.onColor(0xFF1A237E.toInt()))
        assertEquals(0xFF1D1B20.toInt(), BadgeColors.onColor(0xFFFFEB3B.toInt()))
    }

    @Test fun hsvConversion() {
        val out = FloatArray(3)
        BadgeColors.rgbToHsv(0xFF00FF00.toInt(), out)
        assertEquals(120f, out[0], 0.01f); assertEquals(1f, out[1], 0.01f); assertEquals(1f, out[2], 0.01f)
        BadgeColors.rgbToHsv(0xFFFF00FF.toInt(), out)
        assertEquals(300f, out[0], 0.01f)
    }
}

class PlaybackMathTest {

    @Test fun positionExtrapolatesWhilePlaying() {
        assertEquals(15_000, PlaybackMath.position(10_000, 1_000, 1f, true, 60_000, 6_000))
        assertEquals(20_000, PlaybackMath.position(10_000, 1_000, 2f, true, 60_000, 6_000))
        assertEquals(10_000, PlaybackMath.position(10_000, 1_000, 1f, false, 60_000, 6_000))
    }

    @Test fun positionClampsToDuration() {
        assertEquals(60_000, PlaybackMath.position(59_000, 0 + 1, 1f, true, 60_000, 100_000))
        assertEquals(0, PlaybackMath.position(-1, 1, 1f, true, 60_000, 5))
        assertEquals(99_000, PlaybackMath.position(9_000, 1, 1f, true, 0, 90_001))
    }

    @Test fun playingStates() {
        assertTrue(PlaybackMath.isPlayingState(PlaybackState.STATE_PLAYING))
        assertTrue(PlaybackMath.isPlayingState(PlaybackState.STATE_BUFFERING))
        assertFalse(PlaybackMath.isPlayingState(PlaybackState.STATE_PAUSED))
        assertFalse(PlaybackMath.isPlayingState(PlaybackState.STATE_STOPPED))
        assertFalse(PlaybackMath.isPlayingState(PlaybackState.STATE_NONE))
    }

    @Test fun choosePrefersPlayingAndSkipsExcluded() {
        val c = listOf(
            PlaybackMath.Candidate("podcast", isPlaying = false, hasMetadata = true),
            PlaybackMath.Candidate("music", isPlaying = true, hasMetadata = true),
            PlaybackMath.Candidate("video", isPlaying = true, hasMetadata = true),
        )
        assertEquals(1, PlaybackMath.choose(c, emptySet()))
        assertEquals(2, PlaybackMath.choose(c, setOf("music")))
        assertEquals(0, PlaybackMath.choose(c, setOf("music", "video")))
        assertEquals(-1, PlaybackMath.choose(c, setOf("music", "video", "podcast")))
        assertEquals(-1, PlaybackMath.choose(listOf(PlaybackMath.Candidate("x", true, false)), emptySet()))
    }

    @Test fun chooseKeepsLastPlayingWhenPausedAndSkipsStopped() {
        val c = listOf(
            PlaybackMath.Candidate("stopped", isPlaying = false, hasMetadata = true, showable = false),
            PlaybackMath.Candidate("other", isPlaying = false, hasMetadata = true),
            PlaybackMath.Candidate("music", isPlaying = false, hasMetadata = true),
        )
        assertEquals(2, PlaybackMath.choose(c, emptySet(), lastPlaying = "music"))
        assertEquals(1, PlaybackMath.choose(c, emptySet(), lastPlaying = null))
        assertEquals(1, PlaybackMath.choose(c, emptySet(), lastPlaying = "stopped"))
        assertFalse(PlaybackMath.isShowableState(PlaybackState.STATE_STOPPED))
        assertTrue(PlaybackMath.isShowableState(PlaybackState.STATE_PAUSED))
    }

    @Test fun artSampling() {
        assertEquals(1, PlaybackMath.sampleSize(500, 500, 512))
        assertEquals(1, PlaybackMath.sampleSize(1000, 1000, 512))
        assertEquals(2, PlaybackMath.sampleSize(1024, 1024, 512))
        assertEquals(4, PlaybackMath.sampleSize(3000, 2000, 512))
        assertTrue(PlaybackMath.isLocalArtUri("content://media/external/audio/albumart/3"))
        assertTrue(PlaybackMath.isLocalArtUri("android.resource://pkg/drawable/art"))
        assertFalse(PlaybackMath.isLocalArtUri("https://example.com/a.jpg"))
        assertFalse(PlaybackMath.isLocalArtUri("nonsense"))
    }
}
