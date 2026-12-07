package org.openlauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.theme.CorePalette

class WidgetColorLogicTest {
    private val theme = CorePalette.fromSeed(0xFF3366CC.toInt())
    private val system = CorePalette.fromSeed(0xFF22AA44.toInt())

    @Test fun managedUsesTheLauncherPalettes() {
        assertSame(theme, WidgetColorLogic.palettes(WidgetColorSpec(managed = true, seed = 0xFFFF0000.toInt()), theme, system))
    }

    @Test fun nothingSetLeavesTheSystemPalette() {
        assertNull(WidgetColorLogic.palettes(WidgetColorSpec(), theme, system))
        assertTrue(!WidgetColorSpec(slots = mapOf(WidgetColorSlot.ACCENT1 to 0)).hasOverrides)
    }

    @Test fun seedGeneratesEveryPalette() {
        val seed = 0xFFCC3300.toInt()
        val p = WidgetColorLogic.palettes(WidgetColorSpec(seed = seed), theme, system)!!
        val expected = CorePalette.fromSeed(seed)
        for (t in CorePalette.SYSTEM_TONES) {
            assertEquals(expected.primary.tone(t), p.primary.tone(t))
            assertEquals(expected.neutral.tone(t), p.neutral.tone(t))
        }
    }

    @Test fun advancedOverrideReplacesOnlyItsPaletteOnTopOfTheSystem() {
        val pick = 0xFF8800CC.toInt()
        val p = WidgetColorLogic.palettes(WidgetColorSpec().withSlot(WidgetColorSlot.ACCENT3, pick), theme, system)!!
        assertEquals(WidgetColorLogic.palette(pick).tone(40), p.tertiary.tone(40))
        assertEquals(system.primary.tone(40), p.primary.tone(40))
        assertEquals(system.neutralVariant.tone(90), p.neutralVariant.tone(90))
        assertNotEquals(system.tertiary.tone(40), p.tertiary.tone(40))
    }

    @Test fun clearingASlotRemovesIt() {
        val spec = WidgetColorSpec().withSlot(WidgetColorSlot.NEUTRAL1, 0xFF112233.toInt()).withSlot(WidgetColorSlot.NEUTRAL1, 0)
        assertTrue(spec.slots.isEmpty())
    }

    @Test fun shadesFollowSystemShadeOrder() {
        val s = WidgetColorLogic.shades(theme.primary)
        assertEquals(13, s.size)
        assertEquals(theme.primary.tone(100), s[0]) // system_accent1_0
        assertEquals(theme.primary.tone(0), s[12]) // system_accent1_1000
        assertEquals(theme.primary.tone(40), s[CorePalette.SYSTEM_TONES.indexOf(40)])
    }
}

class WidgetRebindPlanTest {
    private fun widget(id: Long, wid: Int) = LayoutItem(id = id, type = ItemType.WIDGET, container = Container.DESKTOP, appWidgetId = wid)

    @Test fun keepsBoundIdsOnceAndRebindsTheRest() {
        val bound = setOf(10, 11)
        val items = listOf(
            widget(1, 10),
            widget(2, 10), // duplicate id: only the first keeps it
            widget(3, 12), // not bound here (other device / deleted)
            widget(4, -1),
            widget(5, 11),
            LayoutItem(id = 6, type = ItemType.APP, container = Container.DESKTOP),
        )
        val (keep, rebind) = WidgetIdRemapper.planRebind(items) { it.appWidgetId in bound }
        assertEquals(listOf(1L, 5L), keep.map { it.id })
        assertEquals(listOf(2L, 3L, 4L), rebind.map { it.id })
    }

    @Test fun releasesOnlyIdsTheNewLayoutDropped() {
        val previous = listOf(widget(1, 10), widget(2, 11), widget(3, -1))
        val next = listOf(widget(7, 11), widget(8, 20))
        assertEquals(setOf(10), WidgetIdRemapper.releasedIds(previous, next))
    }
}
