package org.openlauncher.quickstart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.quickstart.importer.FavoriteContainers.DESKTOP
import org.openlauncher.quickstart.importer.FavoriteContainers.HOTSEAT
import org.openlauncher.quickstart.importer.FavoriteRow
import org.openlauncher.quickstart.importer.FavoriteTypes
import org.openlauncher.quickstart.importer.FavoritesMapper
import org.openlauncher.quickstart.importer.GridSize
import org.openlauncher.quickstart.importer.ImportResult
import org.openlauncher.quickstart.importer.InstalledApps
import org.openlauncher.quickstart.importer.SourceInfo
import org.openlauncher.quickstart.importer.TargetLayout
import org.openlauncher.quickstart.importer.PlanRescaler
import org.openlauncher.settings.backup.BackupItem
import org.openlauncher.settings.backup.ImportPlan

class FavoritesMapperTest {

    /** Installed: main profile has chrome, dialer, maps, camera, gmail; work has gmail only. */
    private val installed = object : InstalledApps {
        val main = mapOf(
            "com.android.chrome" to "com.android.chrome/com.google.android.apps.chrome.Main",
            "com.google.android.dialer" to "com.google.android.dialer/com.google.android.dialer.extensions.GoogleDialtactsActivity",
            "com.google.android.apps.maps" to "com.google.android.apps.maps/com.google.android.maps.MapsActivity",
            "com.android.camera" to "com.android.camera/com.android.camera.Camera",
            "com.google.android.gm" to "com.google.android.gm/com.google.android.gm.ConversationListActivityGmail",
        )
        val work = mapOf("com.google.android.gm" to "com.google.android.gm/com.google.android.gm.ConversationListActivityGmail")

        override fun launchable(component: String?, packageName: String?, work: Boolean): String? {
            val map = if (work) this.work else main
            val pkg = component?.substringBefore('/') ?: packageName ?: return null
            return map[pkg]
        }

        override fun isPackageInstalled(packageName: String, work: Boolean) = (if (work) this.work else main).containsKey(packageName)
    }

    private fun app(id: Long, comp: String, container: Long, screen: Long = 0, x: Int = 0, y: Int = 0, rank: Int? = null, profile: Long? = 0) =
        FavoriteRow(
            id, FavoriteTypes.APPLICATION, container, screen, x, y,
            intent = "#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;launchFlags=0x10200000;component=$comp;end",
            rank = rank, profileId = profile,
        )

    private val target = TargetLayout(GridSize(5, 6), dockSlots = 5, dockPages = 1)

    private fun map(rows: List<FavoriteRow>, source: SourceInfo = SourceInfo(), target: TargetLayout = this.target, deep: Boolean = false, work: Long? = 10): ImportResult =
        FavoritesMapper.map(rows, source, target, installed, deep, mainSerial = 0, workSerial = work, firstId = 100)

    private val pixelLayout = listOf(
        // Hotseat (Launcher3: screen == cellX == rank)
        app(1, "com.google.android.dialer/.extensions.GoogleDialtactsActivity", HOTSEAT, screen = 0, x = 0),
        app(2, "com.android.chrome/com.google.android.apps.chrome.Main", HOTSEAT, screen = 1, x = 1),
        app(3, "com.not.installed/.Main", HOTSEAT, screen = 2, x = 2),
        // Desktop page 0: a folder with two apps (one missing), a widget, an app
        FavoriteRow(10, FavoriteTypes.FOLDER, DESKTOP, 0, 1, 1, title = "Google"),
        app(11, "com.google.android.gm/.ConversationListActivityGmail", 10, rank = 1),
        app(12, "com.google.android.apps.maps/com.google.android.maps.MapsActivity", 10, rank = 0),
        app(13, "com.gone/.X", 10, rank = 2),
        FavoriteRow(20, FavoriteTypes.APPWIDGET, DESKTOP, 0, 0, 0, spanX = 4, spanY = 1),
        app(21, "com.android.camera/.Camera", DESKTOP, screen = 0, x = 4, y = 5),
        // Page 3 (pages 1–2 empty) with a pinned shortcut and a legacy shortcut
        FavoriteRow(30, FavoriteTypes.DEEP_SHORTCUT, DESKTOP, 3, 0, 0, title = "New tab",
            intent = "#Intent;action=android.intent.action.MAIN;category=com.android.launcher3.DEEP_SHORTCUT;package=com.android.chrome;S.shortcut_id=new-tab;end"),
        FavoriteRow(31, FavoriteTypes.SHORTCUT, DESKTOP, 3, 1, 0, title = "Call Mum",
            intent = "tel:123#Intent;action=android.intent.action.CALL;end", icon = byteArrayOf(1, 2, 3)),
        // App pair and orphan
        FavoriteRow(40, FavoriteTypes.APP_PAIR, DESKTOP, 0, 2, 2),
        app(41, "com.android.chrome/com.google.android.apps.chrome.Main", 999),
    )

    @Test fun mapsLauncher3Layout() {
        val r = map(pixelLayout)
        val s = r.stats
        assertEquals(1, s.widgetsDropped)
        assertEquals(1, s.deepShortcutsDropped) // can't re-pin
        assertEquals(2, s.notInstalled)         // hotseat app + folder app
        assertEquals(2, s.otherDropped)         // app pair + orphan
        assertEquals(2, s.dockItems)
        assertEquals(1, s.folders)
        assertEquals(1, s.shortcuts)
        assertEquals(2, s.pages)                // empty pages 1-2 compacted
        assertEquals(5, s.apps)                 // dock 2 + folder 2 + desktop 1

        val items = r.plan.items
        assertEquals((100L until 100L + items.size).toList(), items.map { it.id })
        val folder = items.single { it.type == ItemType.FOLDER }
        assertEquals("Google", folder.title)
        val inFolder = items.filter { it.container == folder.id }.sortedBy { it.cellX }
        assertEquals(listOf("com.google.android.apps.maps", "com.google.android.gm"), inFolder.map { it.component!!.substringBefore('/') })
        assertEquals(listOf(0, 1), inFolder.map { it.cellX })

        val dock = items.filter { it.container == Container.DOCK }.sortedBy { it.cellX }
        assertEquals(listOf(0, 1), dock.map { it.cellX }) // positions kept, gap at 2 stays empty
        assertTrue(dock.all { it.userSerial == 0L })

        val shortcut = items.single { it.type == ItemType.INTENT_SHORTCUT }
        assertEquals(1, shortcut.screen)
        assertNull(shortcut.component) // no package: not tied to an app
        assertEquals("Call Mum", shortcut.title)
        assertEquals(listOf<Byte>(1, 2, 3), r.icons.getValue(shortcut.id).toList())

        val camera = items.single { it.component?.startsWith("com.android.camera") == true }
        assertEquals(Container.DESKTOP, camera.container)
        assertEquals(4, camera.cellX); assertEquals(5, camera.cellY); assertEquals(0, camera.screen)
    }

    @Test fun keepsPinnedShortcutsWhenTheyCanBeRepinned() {
        val r = map(pixelLayout, deep = true)
        val deep = r.plan.items.single { it.type == ItemType.DEEP_SHORTCUT }
        assertEquals("new-tab", deep.intentUri)
        assertTrue(deep.component!!.startsWith("com.android.chrome/"))
        assertEquals(0, r.stats.deepShortcutsDropped)
    }

    @Test fun emptyFoldersAreDropped() {
        val rows = listOf(FavoriteRow(1, FavoriteTypes.FOLDER, DESKTOP, title = "Empty"), app(2, "com.gone/.A", 1))
        val r = map(rows)
        assertTrue(r.plan.items.isEmpty())
        assertEquals(1, r.stats.notInstalled)
    }

    @Test fun workProfileItemsUseWorkSerialOrAreSkipped() {
        val rows = listOf(app(1, "com.google.android.gm/.ConversationListActivityGmail", DESKTOP, profile = 11))
        assertEquals(10L, map(rows).plan.items.single().userSerial)
        val noWork = map(rows, work = null)
        assertTrue(noWork.plan.items.isEmpty())
        assertEquals(1, noWork.stats.notInstalled)
    }

    @Test fun rescalesLargerGridAndUsesScreenRanks() {
        // Screen ids 7 and 3, ranked 7 first; a 6×7 source onto 5×6.
        val rows = listOf(
            app(1, "com.android.chrome/com.google.android.apps.chrome.Main", DESKTOP, screen = 7, x = 5, y = 6),
            app(2, "com.android.camera/.Camera", DESKTOP, screen = 3, x = 0, y = 0),
        )
        val r = map(rows, SourceInfo(grid = GridSize(6, 7), screenRanks = mapOf(7L to 0, 3L to 1)))
        val chrome = r.plan.items.single { it.component!!.startsWith("com.android.chrome") }
        val camera = r.plan.items.single { it.component!!.startsWith("com.android.camera") }
        assertEquals(0, chrome.screen)
        assertEquals(4, chrome.cellX); assertEquals(5, chrome.cellY)
        assertEquals(1, camera.screen)
        assertTrue(r.stats.rescaled)
        assertEquals(GridSize(6, 7), r.stats.sourceGrid)
    }

    @Test fun dockOverflowMovesToDesktop() {
        // Nova-style dock: page in "screen", position in cellX, 7 icons onto a 5-slot dock.
        val pkgs = listOf("com.android.chrome", "com.google.android.dialer", "com.google.android.apps.maps", "com.android.camera", "com.google.android.gm")
        // Exact activities: the same app twice is kept (only fallbacks that repeat an app are dropped).
        val rows = (0 until 7).map { i -> app(i.toLong() + 1, installed.main.getValue(pkgs[i % 5]), HOTSEAT, screen = 0, x = i) }
        val r = map(rows)
        assertEquals(5, r.stats.dockItems)
        assertEquals(2, r.stats.dockOverflow)
        val desk = r.plan.items.filter { it.container == Container.DESKTOP }.sortedBy { it.cellX }
        assertEquals(listOf(0, 1), desk.map { it.cellX })
        assertTrue(desk.all { it.screen == 0 && it.cellY == 0 })
    }

    @Test fun planRescalerFitsPortableLayout() {
        val plan = ImportPlan(
            listOf(
                BackupItem(1, ItemType.APP, Container.DESKTOP, screen = 2, cellX = 6, cellY = 0, component = "a/.A", userSerial = 0),
                BackupItem(2, ItemType.FOLDER, Container.DESKTOP, screen = 2, cellX = 0, cellY = 0, title = "F"),
                BackupItem(3, ItemType.APP, 2, cellX = 0, component = "b/.B", userSerial = 0),
                BackupItem(4, ItemType.APP, Container.DOCK, cellX = 6, component = "c/.C", userSerial = 0),
            ),
            skipped = 1,
        )
        val (out, stats) = PlanRescaler.rescale(plan, target)
        assertEquals(4, out.items.size)
        val a = out.items.single { it.id == 1L }
        assertEquals(0, a.screen) // page compacted
        assertTrue(a.cellX in 0..4)
        assertEquals(0, out.items.single { it.id == 4L }.cellX) // dock slot 6 compacted to 0
        assertEquals(2L, out.items.single { it.id == 3L }.container)
        assertEquals(1, stats.notInstalled)
        assertEquals(1, stats.pages)
        assertFalse(out.items.any { it.container == Container.DESKTOP && it.cellX > 4 })
        assertNotNull(stats.sourceGrid)
    }

    /** A 6 × 5 (rows × columns) OpenLauncher export whose items stop at column 4 and row 5. */
    private val sparseExport = ImportPlan(
        listOf(
            BackupItem(1, ItemType.APP, Container.DESKTOP, cellX = 0, cellY = 0, component = "a/.A", userSerial = 0),
            BackupItem(2, ItemType.APP, Container.DESKTOP, cellX = 3, cellY = 4, component = "b/.B", userSerial = 0),
        ),
        skipped = 0,
    )

    @Test fun planRescalerReportsTheGridRecordedInTheFile() {
        // Imported on a 5 × 5 device: Quick start offers the file's 6 × 5 grid, not the items' extent.
        val (_, stats) = PlanRescaler.rescale(sparseExport, TargetLayout(GridSize(5, 5), 5, 1), declared = GridSize(5, 6))
        assertEquals(GridSize(5, 6), stats.sourceGrid)
        assertEquals("6 × 5", stats.sourceGrid.toString()) // rows × columns, as the Desktop grid setting
        // Imported with that grid, every item keeps its cell.
        val (same, _) = PlanRescaler.rescale(sparseExport, TargetLayout(GridSize(5, 6), 5, 1), declared = GridSize(5, 6))
        assertEquals(listOf(0 to 0, 3 to 4), same.items.map { it.cellX to it.cellY })
    }

    @Test fun planRescalerNeverOffersAnInferredGridSmallerThanThisOne() {
        // Old export without a recorded grid: items reaching 4 × 5 do not mean the grid was 4 × 5.
        val (_, stats) = PlanRescaler.rescale(sparseExport, target)
        assertNull(stats.sourceGrid)
        assertFalse(stats.rescaled)
        // Wider than this device in one direction only: offered, but never with fewer rows.
        val wide = ImportPlan(listOf(BackupItem(1, ItemType.APP, Container.DESKTOP, cellX = 6, cellY = 1, component = "a/.A", userSerial = 0)), 0)
        assertEquals(GridSize(7, 6), PlanRescaler.rescale(wide, target).second.sourceGrid)
    }

    @Test fun fallbackThatDuplicatesAnotherAppIsDropped() {
        // Real Nova 9 layout: "Nova Agents" and "Nova Settings" name activities that are no launcher
        // entry outside Nova; both resolve to Chrome's main activity in this fake (same package).
        val rows = listOf(
            app(1, "com.android.chrome/.ai.AgentLauncher", DESKTOP, x = 0),
            app(2, "com.android.chrome/.preferences.SettingsActivity", DESKTOP, x = 4),
            app(3, "com.android.camera/.Camera", DESKTOP, x = 1, y = 5),
        )
        val r = map(rows)
        assertEquals(2, r.stats.apps)
        assertEquals(1, r.stats.notInstalled)
        assertEquals(1, r.plan.items.count { it.component == "com.android.chrome/com.google.android.apps.chrome.Main" })

        // An exact match wins over a fallback to the same activity, wherever it sits.
        val withExact = rows + app(4, "com.android.chrome/com.google.android.apps.chrome.Main", HOTSEAT, x = 0)
        val r2 = map(withExact)
        assertEquals(1, r2.plan.items.count { it.component == "com.android.chrome/com.google.android.apps.chrome.Main" })
        assertEquals(Container.DOCK, r2.plan.items.single { it.component == "com.android.chrome/com.google.android.apps.chrome.Main" }.container)
    }
}
