package org.openlauncher.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.feed.cards.Card
import org.openlauncher.feed.cards.CardConditions
import org.openlauncher.feed.cards.CardRepository
import org.openlauncher.feed.cards.CardSelector
import org.openlauncher.feed.cards.CardSurface
import org.openlauncher.feed.cards.CardType
import org.openlauncher.feed.cards.ConditionContext
import org.openlauncher.feed.cards.Schedule
import org.openlauncher.feed.cards.TimeRange
import java.util.Calendar

class CardConditionsTest {
    private val MON = 1
    private val TUE = 2
    private val FRI = 5
    private val SAT = 6
    private val SUN = 7
    private fun m(h: Int, min: Int = 0) = h * 60 + min

    @Test fun plainRangeIsStartInclusiveEndExclusive() {
        val s = Schedule(Schedule.ALL_DAYS, listOf(TimeRange.of(9, 0, 17, 0)))
        assertFalse(s.matches(MON, m(8, 59)))
        assertTrue(s.matches(MON, m(9)))
        assertTrue(s.matches(MON, m(16, 59)))
        assertFalse(s.matches(MON, m(17)))
    }

    @Test fun rangeCrossingMidnightBelongsToStartDay() {
        val s = Schedule(setOf(FRI), listOf(TimeRange.of(22, 0, 2, 0)))
        assertTrue(s.matches(FRI, m(22)))
        assertTrue(s.matches(FRI, m(23, 59)))
        assertTrue(s.matches(SAT, m(0)))
        assertTrue(s.matches(SAT, m(1, 59)))
        assertFalse(s.matches(SAT, m(2)))
        // Friday early morning belongs to Thursday's night, which is not selected.
        assertFalse(s.matches(FRI, m(1)))
        assertFalse(s.matches(SAT, m(22)))
    }

    @Test fun overnightRangeWrapsFromSundayToMonday() {
        val s = Schedule(setOf(SUN), listOf(TimeRange.of(23, 0, 1, 0)))
        assertTrue(s.matches(SUN, m(23, 30)))
        assertTrue(s.matches(MON, m(0, 30)))
        assertFalse(s.matches(SUN, m(0, 30)))
        assertEquals(7, Schedule.previousDay(1))
    }

    @Test fun equalStartAndEndMeansAllDay() {
        val s = Schedule(setOf(TUE), listOf(TimeRange(600, 600)))
        assertTrue(s.matches(TUE, 0))
        assertTrue(s.matches(TUE, 1439))
        assertFalse(s.matches(MON, 600))
    }

    @Test fun noRangesMeansAllDayOnListedDays() {
        val s = Schedule(Schedule.WEEKDAYS)
        assertTrue(s.matches(FRI, m(12)))
        assertFalse(s.matches(SAT, m(12)))
        assertFalse(Schedule(emptySet()).matches(MON, m(12)))
    }

    @Test fun multipleRangesAnyMatches() {
        val s = Schedule(Schedule.WEEKDAYS, listOf(TimeRange.of(7, 0, 9, 30), TimeRange.of(16, 0, 19, 0)))
        assertTrue(s.matches(TUE, m(8)))
        assertFalse(s.matches(TUE, m(12)))
        assertTrue(s.matches(TUE, m(18, 59)))
        assertFalse(s.matches(SAT, m(8)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRangeMinutes() {
        TimeRange(0, 1440)
    }

    @Test fun mediaConditionAndExclusions() {
        val c = CardConditions(requireMedia = true, excludedApps = setOf("com.podcasts"))
        assertFalse(c.matches(ConditionContext(MON, 0, null)))
        assertTrue(c.matches(ConditionContext(MON, 0, "com.music")))
        assertFalse(c.matches(ConditionContext(MON, 0, "com.podcasts")))
        assertTrue(CardConditions().matches(ConditionContext(MON, 0, null)))
        assertFalse(c.allowsApp("com.podcasts"))
        assertTrue(c.allowsApp("com.game"))
    }

    @Test fun scheduleAndMediaMustBothHold() {
        val c = CardConditions(Schedule(setOf(MON), listOf(TimeRange.of(8, 0, 9, 0))), requireMedia = true)
        assertTrue(c.matches(ConditionContext(MON, m(8, 30), "a")))
        assertFalse(c.matches(ConditionContext(MON, m(9, 30), "a")))
        assertFalse(c.matches(ConditionContext(MON, m(8, 30), null)))
    }

    @Test fun selectorFiltersBySurfaceEnabledAndRulesKeepingOrder() {
        val a = Card("a", CardType.GAMES, setOf(CardSurface.FEED, CardSurface.DRAWER))
        val b = Card("b", CardType.MEDIA, setOf(CardSurface.FEED), CardConditions(requireMedia = true))
        val c = Card("c", CardType.PHOTOS, setOf(CardSurface.FEED), enabled = false)
        val d = Card("d", CardType.SCREENSHOTS, setOf(CardSurface.SEARCH))
        val all = listOf(b, a, c, d)
        val noMedia = ConditionContext(MON, 0, null)
        assertEquals(listOf("a"), CardSelector.cardsFor(all, CardSurface.FEED, noMedia).map { it.id })
        assertEquals(listOf("b", "a"), CardSelector.cardsFor(all, CardSurface.FEED, noMedia.copy(activeMediaPackage = "x")).map { it.id })
        assertEquals(listOf("a"), CardSelector.cardsFor(all, CardSurface.DRAWER, noMedia).map { it.id })
        assertEquals(listOf("d"), CardSelector.cardsFor(all, CardSurface.SEARCH, noMedia).map { it.id })
    }

    @Test fun calendarDayMapsToIsoDays() {
        val cal = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 6, 23, 15) } // a Sunday
        val ctx = CardRepository.contextFor(cal, "pkg")
        assertEquals(7, ctx.dayOfWeek)
        assertEquals(23 * 60 + 15, ctx.minuteOfDay)
        cal.set(2026, Calendar.DECEMBER, 7, 0, 0) // Monday
        assertEquals(1, CardRepository.contextFor(cal, null).dayOfWeek)
        cal.set(2026, Calendar.DECEMBER, 12, 0, 0) // Saturday
        assertEquals(6, CardRepository.contextFor(cal, null).dayOfWeek)
    }
}
