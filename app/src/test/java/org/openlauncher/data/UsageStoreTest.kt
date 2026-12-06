package org.openlauncher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageStoreTest {
    private val week = UsageStore.HALF_LIFE_MS

    @Test fun scoreHalvesAfterOneHalfLife() {
        val e = UsageStore.Entry(4.0, 0)
        assertEquals(2.0, UsageStore.decayed(e, week), 1e-9)
    }

    @Test fun bumpDecaysThenAdds() {
        val e = UsageStore.bump(UsageStore.Entry(2.0, 0), week)
        assertEquals(2.0, e.score, 1e-9)
        assertEquals(week, e.updatedAt)
    }

    @Test fun recentLaunchesOutrankOldOnes() {
        val now = 10 * week
        val entries = mapOf(
            "old" to UsageStore.Entry(10.0, 0),          // 10 launches long ago -> ~0.01
            "recent" to UsageStore.Entry(1.0, now),
        )
        assertEquals(listOf("recent", "old"), UsageStore.rank(entries, now, 5))
    }

    @Test fun tiesBreakAlphabetically() {
        val entries = mapOf("b" to UsageStore.Entry(1.0, 0), "a" to UsageStore.Entry(1.0, 0))
        assertEquals(listOf("a", "b"), UsageStore.rank(entries, 0, 5))
    }
}
