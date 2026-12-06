package org.openlauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.search.logic.Microresult
import org.openlauncher.search.logic.Microresults
import org.openlauncher.search.logic.RecentSearches

class MicroresultsTest {
    @Test fun calculationRowAndGhost() {
        val r = Microresults.compute("12*7")
        assertEquals(1, r.size)
        assertEquals("= 84", (r[0] as Microresult.Calculation).text)
        assertEquals(" = 84", Microresults.ghost(r))
    }

    @Test fun conversionAndTracking() {
        assertTrue(Microresults.compute("5 km to mi")[0] is Microresult.Conversion)
        assertTrue(Microresults.compute("1Z999AA10123456784")[0] is Microresult.Tracking)
        assertNull(Microresults.ghost(Microresults.compute("1Z999AA10123456784")))
    }

    @Test fun plainWordsGiveNothing() {
        assertTrue(Microresults.compute("calculator").isEmpty())
        assertTrue(Microresults.compute("").isEmpty())
        assertTrue(Microresults.compute("42").isEmpty())
    }

    @Test fun recentSearches() {
        var list = emptyList<RecentSearches.Entry>()
        list = RecentSearches.add(list, RecentSearches.Entry("google", "weather"))
        list = RecentSearches.add(list, RecentSearches.Entry("youtube", "cats"))
        list = RecentSearches.add(list, RecentSearches.Entry("google", "Weather "))
        assertEquals(listOf("Weather", "cats"), list.map { it.query })
        assertEquals(listOf("Weather"), RecentSearches.matching(list, "wea").map { it.query })
        assertEquals(2, RecentSearches.matching(list, "").size)
        assertEquals(list, RecentSearches.decode(RecentSearches.encode(list)))
        val capped = (1..20).fold(emptyList<RecentSearches.Entry>()) { acc, i -> RecentSearches.add(acc, RecentSearches.Entry("google", "q$i")) }
        assertEquals(RecentSearches.MAX, capped.size)
        assertEquals("q20", capped.first().query)
    }
}
