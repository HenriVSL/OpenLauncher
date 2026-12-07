package org.openlauncher.integrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrationLogicTest {

    @Test fun matcherRanksTitlePrefixAboveWordPrefixAboveSubstring() {
        assertEquals(100, IntegrationMatcher.score("dent", "Dentist appointment"))
        assertEquals(80, IntegrationMatcher.score("app", "Dentist appointment"))
        assertEquals(50, IntegrationMatcher.score("tist", "Dentist appointment"))
        assertEquals(0, IntegrationMatcher.score("yoga", "Dentist appointment"))
        assertEquals(0, IntegrationMatcher.score("   ", "Dentist"))
    }

    @Test fun matcherUsesSecondaryTextAndNeedsEveryWord() {
        assertEquals(30, IntegrationMatcher.score("lunch hel", "Team lunch", "Helsinki office"))
        assertEquals(0, IntegrationMatcher.score("lunch tampere", "Team lunch", "Helsinki office"))
        assertEquals(10, IntegrationMatcher.score("sink", "Team lunch", "Helsinki office"))
    }

    @Test fun matcherIgnoresCaseAndAccents() {
        assertEquals(100, IntegrationMatcher.score("CAFE", "Café Regatta"))
        assertEquals(100, IntegrationMatcher.score("café", "cafe regatta"))
        assertEquals(80, IntegrationMatcher.score("muller", "Herr Müller"))
    }

    private fun ev(id: Long, title: String, begin: Long, end: Long = begin + 3_600_000, loc: String? = null) =
        CalendarEvent(id, title, begin, end, false, loc, 0xFF336699.toInt())

    @Test fun calendarSearchSkipsEndedEventsAndSortsByScoreThenTime() {
        val now = 1_000_000_000L
        val events = listOf(
            ev(1, "Weekly sync", now + 7_200_000),
            ev(2, "Sync with design", now + 3_600_000),
            ev(3, "Past sync", now - 7_200_000, now - 3_600_000),
            ev(4, "Async review", now + 1_000),
            ev(5, "Ongoing sync", now - 1_000, now + 1_000),
        )
        val ids = CalendarSearch.search(events, "sync", now, 10).map { it.first.eventId }
        // Prefix "Sync…" first, then word-prefix matches by start time, then the substring match.
        assertEquals(listOf(2L, 5L, 1L, 4L), ids)
        assertEquals(2, CalendarSearch.search(events, "sync", now, 2).size)
    }

    @Test fun calendarIndexRoundTrips() {
        val events = listOf(
            ev(1, "Dentist \"checkup\"", 1_700_000_000_000, loc = "Main St 1"),
            CalendarEvent(2, "Holiday", 1_700_000_000_000, 1_700_086_400_000, true, null, 0),
        )
        assertEquals(events, CalendarIndexJson.decode(CalendarIndexJson.encode(events)))
    }

    @Test fun calendarIndexToleratesGarbage() {
        assertTrue(CalendarIndexJson.decode(null).isEmpty())
        assertTrue(CalendarIndexJson.decode("{}").isEmpty())
        val list = CalendarIndexJson.decode("""[{"id":1,"title":"A","begin":1,"end":2},{"title":"no id"},3]""")
        assertEquals(listOf(1L), list.map { it.eventId })
    }

    @Test fun windowIsFourteenDays() {
        assertEquals(14L * 86_400_000, CalendarSearch.WINDOW_MS)
    }

    @Test fun sesameRowsPreferThePackageColumnOverTheIntentTarget() {
        assertTrue(SesameRows.belongsTo("com.a", "com.a", "com.b"))
        assertTrue(!SesameRows.belongsTo("com.a", "com.b", "com.a"))
        assertTrue(SesameRows.belongsTo("com.a", null, "com.a"))
        assertTrue(SesameRows.belongsTo("com.a", "", "com.a"))
        assertTrue(!SesameRows.belongsTo("com.a", null, null))
    }
}
