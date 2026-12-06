package org.openlauncher.settings.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType

class ImportPreviewTest {
    @Test fun settingsDiff() {
        val d = ImportPreview.settingsDiff(
            current = mapOf("a" to 1, "b" to true, "c" to setOf("x")),
            incoming = mapOf("a" to 2, "b" to true, "c" to setOf("x"), "d" to "new"),
        )
        assertEquals(listOf("a"), d.changed)
        assertEquals(listOf("d"), d.added)
        assertEquals(2, d.unchanged)
        assertTrue(ImportPreview.settingsDiff(mapOf("a" to 1), mapOf("a" to 1)).isEmpty)
    }

    @Test fun layoutDiff() {
        val current = listOf(
            BackupItem(1, ItemType.APP, Container.DESKTOP, component = "a/.A"),
            BackupItem(2, ItemType.APP, Container.DOCK, component = "b/.B"),
            BackupItem(3, ItemType.WIDGET, Container.DESKTOP, component = "w/.W", appWidgetId = 4),
        )
        val plan = ImportPlan(
            listOf(
                BackupItem(10, ItemType.APP, Container.DESKTOP, component = "a/.A"),
                BackupItem(11, ItemType.FOLDER, Container.DESKTOP),
                BackupItem(12, ItemType.APP, 11, component = "c/.C"),
            ),
            skipped = 1,
        )
        val d = ImportPreview.layoutDiff(current, plan)
        assertEquals(1, d.widgetsKept)
        assertEquals(1, d.removedComponents)
        assertEquals(1, d.addedComponents)
        assertEquals(2, d.currentCounts[ItemType.APP])
        assertEquals(1, d.incomingCounts[ItemType.FOLDER])
        assertEquals(1, d.skipped)
    }
}
