package org.openlauncher.settings.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType

class LayoutSerializerTest {
    private val main = 0L
    private val work = 10L

    private val items = listOf(
        BackupItem(1, ItemType.APP, Container.DESKTOP, screen = 0, cellX = 1, cellY = 2, component = "com.a/.A", userSerial = main, title = "", swipeUp = "app_drawer"),
        BackupItem(2, ItemType.FOLDER, Container.DESKTOP, cellX = 2, title = "Games", swipeToOpen = true),
        BackupItem(3, ItemType.APP, 2, cellX = 0, component = "com.b/.B", userSerial = main),
        BackupItem(4, ItemType.APP, 2, cellX = 1, component = "com.gone/.G", userSerial = main),
        BackupItem(5, ItemType.WIDGET, Container.DESKTOP, spanX = 4, spanY = 2, component = "com.w/.Provider", userSerial = main, appWidgetId = 77),
        BackupItem(6, ItemType.APP, Container.DOCK, cellX = 0, component = "com.c/.C", userSerial = work, customIcon = "file:abc.png"),
        BackupItem(7, ItemType.DEEP_SHORTCUT, Container.DESKTOP, component = "com.b/.B", userSerial = main, intentUri = "new_tab", customIcon = "pack:icons/b"),
        BackupItem(8, ItemType.INTENT_SHORTCUT, Container.DESKTOP, intentUri = "tel:1#Intent;end", title = "Mum", subX = 1, subY = 1),
        BackupItem(10, ItemType.APP, Container.DESKTOP, cellX = 3, component = "com.a/.A", userSerial = main, customIcon = "builtin:phone"),
        // A feed widget: order in cellX, height in extras.
        BackupItem(11, ItemType.WIDGET, Container.FEED, cellX = 1, component = "com.w/.Provider", userSerial = main, appWidgetId = 78, extras = "{\"h\":240}"),
    )

    @Test fun fullRoundTripPreservesEverything() {
        assertEquals(items, LayoutSerializer.fromFullJson(LayoutSerializer.toFullJson(items)))
        assertTrue(LayoutSerializer.toFullJson(items).contains("\"feed\""))
    }

    @Test fun portableExcludesWidgetsAndDeviceData() {
        val portable = LayoutSerializer.fromPortableJson(LayoutSerializer.toPortableJson(items, main))
        assertFalse(portable.any { it.item.type == ItemType.WIDGET })
        assertTrue(portable.all { it.item.userSerial == null && it.item.appWidgetId == -1 })
        val dock = portable.first { it.item.id == 6L }
        assertTrue(dock.work)
        assertNull(dock.item.customIcon) // file icons do not travel
        assertEquals("pack:icons/b", portable.first { it.item.id == 7L }.item.customIcon)
        assertEquals("app_drawer", portable.first { it.item.id == 1L }.item.swipeUp)
        assertEquals("builtin:phone", portable.first { it.item.id == 10L }.item.customIcon)
    }

    @Test fun planMatchesInstalledAppsAndRenumbers() {
        val portable = LayoutSerializer.fromPortableJson(LayoutSerializer.toPortableJson(items, main))
        val installed = setOf("com.a/.A", "com.b/.B", "com.c/.C")
        val plan = LayoutSerializer.planImport(portable, firstId = 100, mainSerial = main, workSerial = null) { c, _ -> c in installed }
        // com.gone is missing, the work app has no work profile here.
        assertEquals(2, plan.skipped)
        val ids = plan.items.map { it.id }
        assertEquals((100L until 100L + plan.items.size).toList(), ids)
        val folder = plan.items.first { it.type == ItemType.FOLDER }
        val inFolder = plan.items.filter { it.container == folder.id }
        assertEquals(listOf("com.b/.B"), inFolder.map { it.component })
        assertEquals(main, inFolder.single().userSerial)
        assertNull(folder.userSerial)
    }

    @Test fun planDropsFoldersThatEndUpEmpty() {
        val portable = LayoutSerializer.fromPortableJson(LayoutSerializer.toPortableJson(items, main))
        val plan = LayoutSerializer.planImport(portable, 1, main, work) { c, _ -> c == "com.a/.A" }
        assertFalse(plan.items.any { it.type == ItemType.FOLDER })
        assertTrue(plan.items.any { it.type == ItemType.INTENT_SHORTCUT })
    }

    @Test fun workItemsMapToWorkProfile() {
        val portable = LayoutSerializer.fromPortableJson(LayoutSerializer.toPortableJson(items, main))
        val plan = LayoutSerializer.planImport(portable, 1, main, work) { _, _ -> true }
        assertEquals(work, plan.items.first { it.component == "com.c/.C" }.userSerial)
    }

    @Test fun portableSubsetDropsOrphans() {
        val orphan = BackupItem(9, ItemType.APP, 55, component = "x/.X", userSerial = main)
        assertFalse(LayoutSerializer.portableSubset(items + orphan).any { it.id == 9L })
    }

    @Test fun formatDetection() {
        assertEquals(LayoutSerializer.PORTABLE_FORMAT, LayoutSerializer.formatOf(LayoutSerializer.toPortableJson(items, main)))
        assertNull(LayoutSerializer.formatOf("not json"))
    }

    @Test(expected = BackupFormatException::class) fun fullRejectsPortable() {
        LayoutSerializer.fromFullJson(LayoutSerializer.toPortableJson(items, main))
    }

    @Test fun portableLayoutRecordsTheDesktopGrid() {
        val json = LayoutSerializer.toPortableJson(items, main, columns = 5, rows = 6)
        assertEquals(5 to 6, LayoutSerializer.portableGrid(json))
        assertEquals(LayoutSerializer.fromPortableJson(LayoutSerializer.toPortableJson(items, main)), LayoutSerializer.fromPortableJson(json))
        assertNull(LayoutSerializer.portableGrid(LayoutSerializer.toPortableJson(items, main)))
        assertNull(LayoutSerializer.portableGrid("not json"))
    }
}
