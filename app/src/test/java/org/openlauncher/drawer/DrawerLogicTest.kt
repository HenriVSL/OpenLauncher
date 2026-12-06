package org.openlauncher.drawer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.BarPlacement

class DrawerLogicTest {

    @Test fun shortcutKeysRoundTrip() {
        val k = DrawerLogic.shortcutUsageKey("com.example", "compose/new")
        assertEquals("sc:com.example/compose/new", k)
        assertEquals("com.example" to "compose/new", DrawerLogic.parseShortcutKey(k))
        assertNull(DrawerLogic.parseShortcutKey("com.example/.Main#0"))
        assertNull(DrawerLogic.parseShortcutKey("sc:/id"))
        assertNull(DrawerLogic.parseShortcutKey("sc:pkg/"))
    }

    @Test fun frequentAppsSkipsShortcutsHiddenAndMissing() {
        val visible = mapOf("a" to "A", "b" to "B", "c" to "C")
        val ranked = listOf("sc:x/y", "gone", "b", "a", "c")
        assertEquals(listOf("B", "A"), DrawerLogic.frequentApps(ranked, visible, 2))
        assertEquals(emptyList<String>(), DrawerLogic.frequentApps(emptyList(), visible, 5))
    }

    @Test fun tabsAndPlacement() {
        val noWork = DrawerLogic.tabs(false, true, emptyList(), "Apps", "Work")
        assertEquals(listOf("Apps"), noWork.map { it.title })
        assertEquals(BarPlacement.NONE, DrawerLogic.tabBarPlacement(BarPlacement.NONE, noWork.size))

        val work = DrawerLogic.tabs(true, true, listOf("g1" to "Tools"), "Apps", "Work")
        assertEquals(listOf("Apps", "Work", "Tools"), work.map { it.title })
        assertEquals(BarPlacement.TOP, DrawerLogic.tabBarPlacement(BarPlacement.NONE, work.size))
        assertEquals(BarPlacement.BOTTOM, DrawerLogic.tabBarPlacement(BarPlacement.BOTTOM, work.size))

        val workTabOff = DrawerLogic.tabs(true, false, emptyList(), "Apps", "Work")
        assertEquals(1, workTabOff.size)
    }

    @Test fun paginate() {
        assertEquals(listOf(emptyList<Int>()), DrawerLogic.paginate(emptyList<Int>(), 2, 2))
        assertEquals(listOf(listOf(1, 2, 3, 4), listOf(5)), DrawerLogic.paginate((1..5).toList(), 2, 2))
    }

    @Test fun closeDecision() {
        assertTrue(DrawerLogic.shouldClose(10f, 1000f, 5000f, 1000f))   // fling down
        assertFalse(DrawerLogic.shouldClose(900f, 1000f, -5000f, 1000f)) // fling back up
        assertTrue(DrawerLogic.shouldClose(400f, 1000f, 0f, 1000f))
        assertFalse(DrawerLogic.shouldClose(200f, 1000f, 0f, 1000f))
    }

    @Test fun rubberBandIsMonotonicAndBounded() {
        assertEquals(0f, DrawerLogic.rubberBand(0f, 100f), 0f)
        val a = DrawerLogic.rubberBand(50f, 100f)
        val b = DrawerLogic.rubberBand(500f, 100f)
        assertTrue(a in 0f..50f)
        assertTrue(b > a && b < 100f)
    }
}
