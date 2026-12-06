package org.openlauncher.drawer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionIndexTest {
    private val labels = listOf("1Password", "Alarm", "Apps", "Bank", "Camera", "Clock", "Calendar", "Éclair", "Zoom")

    @Test fun simpleBuckets() {
        assertEquals("#", DrawerBuckets.simple("1Password"))
        assertEquals("E", DrawerBuckets.simple("Éclair"))
        assertEquals("A", DrawerBuckets.simple("  alarm"))
        assertEquals("#", DrawerBuckets.simple(""))
    }

    @Test fun forLocaleFallsBackOffDevice() {
        assertEquals("B", DrawerBuckets.forLocale()("bank"))
    }

    @Test fun buildMergesConsecutiveRunsWithOffset() {
        val idx = SectionIndex.build(labels, 3, DrawerBuckets::simple)
        assertEquals(listOf("#", "A", "B", "C", "E", "Z"), idx.sections.map { it.label })
        assertEquals(SectionIndex.Section("A", 4, 6), idx.sections[1])
        assertEquals(SectionIndex.Section("C", 7, 10), idx.sections[3])
        assertEquals(12, idx.sections.last().end)
    }

    @Test fun sectionAtClampsAndSearches() {
        val idx = SectionIndex.build(labels, 3, DrawerBuckets::simple)
        assertEquals("#", idx.sectionAt(0)?.label)
        assertEquals("C", idx.sectionAt(8)?.label)
        assertEquals("Z", idx.sectionAt(100)?.label)
    }

    @Test fun sectionForFraction() {
        val idx = SectionIndex.build(labels, 0, DrawerBuckets::simple)
        assertEquals("#", idx.sectionForFraction(0f)?.label)
        assertEquals("Z", idx.sectionForFraction(1f)?.label)
        assertEquals("C", idx.sectionForFraction(0.6f)?.label) // position round(0.6*8)=5 → Clock
    }

    @Test fun empty() {
        assertTrue(SectionIndex.EMPTY.isEmpty)
        assertNull(SectionIndex.EMPTY.sectionForFraction(0.5f))
        assertTrue(SectionIndex.build(emptyList(), 0, DrawerBuckets::simple).isEmpty)
    }
}
