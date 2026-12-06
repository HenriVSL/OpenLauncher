package org.openlauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

class WidgetIdRemapperTest {
    private fun widget(id: Long, wid: Int) = LayoutItem(id = id, type = ItemType.WIDGET, container = Container.DESKTOP, appWidgetId = wid)

    @Test fun remapsOnlyMatchingWidgets() {
        val items = listOf(
            widget(1, 10),
            widget(2, 11),
            LayoutItem(id = 3, type = ItemType.APP, container = Container.DESKTOP, appWidgetId = 10),
            widget(4, 12),
        )
        val changed = WidgetIdRemapper.remap(items, mapOf(10 to 110, 12 to 12))
        assertEquals(listOf(widget(1, 110)), changed)
    }

    @Test fun pairsParallelArrays() {
        assertEquals(mapOf(1 to 5, 2 to 6), WidgetIdRemapper.pairs(intArrayOf(1, 2, 3), intArrayOf(5, 6)))
        assertTrue(WidgetIdRemapper.pairs(null, intArrayOf(1)).isEmpty())
    }
}

class SheetFilterTest {
    private data class G(val name: String, val items: List<String>)

    private val groups = listOf(
        G("Clock", listOf("Analog clock", "Digital clock")),
        G("Weather", listOf("Forecast", "Today")),
        G("Notes", listOf("Note", "Checklist")),
    )

    private fun run(q: String) = SheetFilter.filter(groups, q, { it.name }, { it.items }, { it }).map { it.first.name to it.second }

    @Test fun emptyQueryKeepsAll() {
        assertEquals(3, run("  ").size)
    }

    @Test fun groupNameMatchKeepsAllEntries() {
        assertEquals(listOf("Weather" to listOf("Forecast", "Today")), run("weath"))
    }

    @Test fun entryMatchKeepsOnlyMatches() {
        assertEquals(listOf("Clock" to listOf("Digital clock")), run("DIGITAL"))
        assertEquals(listOf("Weather" to listOf("Today")), run("toda"))
    }

    @Test fun noMatchDropsGroups() {
        assertTrue(run("xyz").isEmpty())
    }
}

class InternalActionUriTest {
    @Test fun roundTripsValuesWithReservedCharacters() {
        val v = "app:com.example/.Main#0"
        val uri = InternalActionUri.build(v)
        assertTrue(uri.startsWith("openlauncher://action/"))
        assertEquals(v, InternalActionUri.parse(uri))
        assertEquals("app_drawer", InternalActionUri.parse(InternalActionUri.build("app_drawer")))
        assertEquals("folder:42", InternalActionUri.parse(InternalActionUri.build("folder:42")))
    }

    @Test fun storedIntentUriNamesTrampolineAndStillParses() {
        val uri = InternalActionUri.intentUri("toggle_dock", "org.openlauncher")
        assertTrue(uri.endsWith("#Intent;component=org.openlauncher/org.openlauncher.widgets.ActionShortcutActivity;end"))
        assertEquals("toggle_dock", InternalActionUri.parse(uri))
    }

    @Test fun rejectsOtherUris() {
        assertNull(InternalActionUri.parse(null))
        assertNull(InternalActionUri.parse("https://example.com"))
        assertNull(InternalActionUri.parse("openlauncher://action/"))
    }
}
