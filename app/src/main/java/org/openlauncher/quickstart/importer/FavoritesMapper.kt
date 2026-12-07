package org.openlauncher.quickstart.importer

import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.settings.backup.BackupItem
import org.openlauncher.settings.backup.ImportPlan

/** Item types of the Launcher3-family `favorites` table (AOSP, Pixel, Lawnchair, Nova). */
object FavoriteTypes {
    const val APPLICATION = 0
    const val SHORTCUT = 1
    const val FOLDER = 2
    const val LIVE_FOLDER = 3
    const val APPWIDGET = 4
    const val CUSTOM_APPWIDGET = 5
    const val DEEP_SHORTCUT = 6
    const val APP_PAIR = 10
}

/** Containers of the `favorites` table; positive values are folder ids. */
object FavoriteContainers {
    const val DESKTOP = -100L
    const val HOTSEAT = -101L
}

/** One row of a `favorites` table, read by column name so schema differences don't matter. */
data class FavoriteRow(
    val id: Long,
    val itemType: Int,
    val container: Long,
    val screen: Long = 0,
    val cellX: Int = 0,
    val cellY: Int = 0,
    val spanX: Int = 1,
    val spanY: Int = 1,
    val title: String? = null,
    val intent: String? = null,
    /** Launcher3's order inside folders (newer schemas); null when the column is missing. */
    val rank: Int? = null,
    /** User serial of the profile; 0 / null is the main user. */
    val profileId: Long? = null,
    /** Legacy shortcut icon bitmap (PNG) stored in the row, if any. */
    val icon: ByteArray? = null,
) {
    override fun equals(other: Any?) = other is FavoriteRow && other.id == id && other.itemType == itemType &&
        other.container == container && other.screen == screen && other.cellX == cellX && other.cellY == cellY
    override fun hashCode() = id.hashCode()
}

/** What the source file tells us about its layout beyond the rows. */
data class SourceInfo(
    /** Desktop grid declared by the file (db name, preferences), or null to infer from positions. */
    val grid: GridSize? = null,
    /** Older schemas: workspaceScreens `_id` → `screenRank`. Null when screens are page indexes. */
    val screenRanks: Map<Long, Int>? = null,
)

data class TargetLayout(val grid: GridSize, val dockSlots: Int, val dockPages: Int) {
    val dockCapacity get() = dockSlots * dockPages
}

/** Answers "is this installed here?" for the mapper; implemented over LauncherApps on device. */
interface InstalledApps {
    /**
     * Installed launcher activity for [component] (flattened) or, failing that, the package's
     * main launcher activity; null when neither is installed in that profile.
     */
    fun launchable(component: String?, packageName: String?, work: Boolean): String?

    fun isPackageInstalled(packageName: String, work: Boolean): Boolean
}

data class ImportStats(
    val apps: Int = 0,
    val folders: Int = 0,
    val shortcuts: Int = 0,
    val dockItems: Int = 0,
    val pages: Int = 0,
    val widgetsDropped: Int = 0,
    /** Pinned shortcuts belong to the launcher that pinned them; dropped when we can't re-pin. */
    val deepShortcutsDropped: Int = 0,
    val notInstalled: Int = 0,
    /** App pairs, live folders, unknown types and orphaned rows. */
    val otherDropped: Int = 0,
    /** Items that could not keep their place after rescaling (moved, or onto a new page). */
    val moved: Int = 0,
    /** Dock items that did not fit OpenLauncher's dock and went to the desktop. */
    val dockOverflow: Int = 0,
    val sourceGrid: GridSize? = null,
    val targetGrid: GridSize? = null,
) {
    val rescaled: Boolean get() = sourceGrid != null && targetGrid != null &&
        (sourceGrid.columns > targetGrid.columns || sourceGrid.rows > targetGrid.rows)
    val total: Int get() = apps + folders + shortcuts
}

data class ImportResult(
    val plan: ImportPlan,
    val stats: ImportStats,
    /** Legacy shortcut icons by final item id, to be saved as "file:" custom icons. */
    val icons: Map<Long, ByteArray> = emptyMap(),
)

/**
 * Maps a Launcher3-family `favorites` table onto OpenLauncher layout items:
 *  - applications → APP (skipped when not installed; a renamed activity falls back to the package's
 *    launcher activity), legacy shortcuts → INTENT_SHORTCUT, pinned shortcuts → DEEP_SHORTCUT
 *    (only when [allowDeepShortcuts], i.e. we can re-pin them), folders → FOLDER;
 *  - widgets and app pairs are dropped (widget ids are bound to the other launcher's host);
 *  - desktop pages are compacted (empty pages removed) and rescaled with [GridRescaler];
 *  - the hotseat becomes the dock; what doesn't fit goes to the desktop.
 *
 * The result is ready for LayoutRepository.restore: ids start at [firstId] and folder containers
 * point at the new folder ids.
 */
object FavoritesMapper {

    private class Mapped(val row: FavoriteRow, val item: BackupItem)

    /** The row named a specific activity, but it resolved to another one of that package. */
    private fun isFallback(m: Mapped): Boolean {
        val wanted = IntentUri.parse(m.row.intent)?.component ?: return false
        return wanted != m.item.component
    }

    fun map(
        rows: List<FavoriteRow>,
        source: SourceInfo,
        target: TargetLayout,
        installed: InstalledApps,
        allowDeepShortcuts: Boolean,
        mainSerial: Long,
        workSerial: Long?,
        firstId: Long,
    ): ImportResult {
        var widgets = 0
        var deepDropped = 0
        var notInstalled = 0
        var other = 0

        // 1. Resolve every row on its own.
        val kept = LinkedHashMap<Long, Mapped>()
        for (row in rows) {
            val work = (row.profileId ?: 0L) > 0L
            val serial = if (work) workSerial else mainSerial
            val intent = IntentUri.parse(row.intent)
            val item: BackupItem? = when (row.itemType) {
                FavoriteTypes.APPLICATION -> {
                    val comp = installed.launchable(intent?.component, intent?.targetPackage, work)
                    if (comp == null || serial == null) { notInstalled++; null }
                    else BackupItem(0, ItemType.APP, 0, component = comp, userSerial = serial, title = null)
                }
                FavoriteTypes.SHORTCUT -> {
                    val pkg = intent?.targetPackage
                    when {
                        row.intent == null || intent == null -> { other++; null }
                        serial == null || (pkg != null && !installed.isPackageInstalled(pkg, work)) -> { notInstalled++; null }
                        else -> {
                            val comp = installed.launchable(intent.component, pkg, work)
                            BackupItem(
                                0, ItemType.INTENT_SHORTCUT, 0, component = comp, userSerial = comp?.let { serial },
                                title = row.title, intentUri = IntentUri.normalize(row.intent),
                            )
                        }
                    }
                }
                FavoriteTypes.DEEP_SHORTCUT -> {
                    val id = intent?.shortcutId
                    val comp = installed.launchable(null, intent?.targetPackage, work)
                    when {
                        !allowDeepShortcuts || id == null -> { deepDropped++; null }
                        comp == null || serial == null -> { notInstalled++; null }
                        else -> BackupItem(0, ItemType.DEEP_SHORTCUT, 0, component = comp, userSerial = serial, title = row.title, intentUri = id)
                    }
                }
                FavoriteTypes.FOLDER -> BackupItem(0, ItemType.FOLDER, 0, title = row.title.orEmpty())
                FavoriteTypes.APPWIDGET, FavoriteTypes.CUSTOM_APPWIDGET -> { widgets++; null }
                else -> { other++; null }
            }
            if (item != null) kept[row.id] = Mapped(row, item)
        }

        // 1b. An activity that is not a launcher entry here (Nova's own "Nova Settings" and "Nova
        // Agents" icons only exist inside Nova) falls back to the package's launcher activity. Two
        // such rows would become identical icons, so a fallback that repeats an app already kept
        // is dropped as not installed.
        val seenApps = kept.values.filter { it.item.type == ItemType.APP && !isFallback(it) }
            .map { it.item.component to it.item.userSerial }.toMutableSet()
        kept.values.filter { it.item.type == ItemType.APP && isFallback(it) }.forEach { m ->
            if (!seenApps.add(m.item.component to m.item.userSerial)) { kept.remove(m.row.id); notInstalled++ }
        }

        // 2. Parents: top level, or inside a kept folder that itself is top level.
        fun topLevel(c: Long) = c == FavoriteContainers.DESKTOP || c == FavoriteContainers.HOTSEAT
        val folderIds = kept.values.filter { it.item.type == ItemType.FOLDER && topLevel(it.row.container) }.map { it.row.id }.toSet()
        val placed = kept.values.filter { m ->
            val ok = if (m.item.type == ItemType.FOLDER) topLevel(m.row.container) else topLevel(m.row.container) || m.row.container in folderIds
            if (!ok) other++
            ok
        }
        val children = placed.filter { it.row.container in folderIds }.groupBy { it.row.container }
        val top = placed.filter { topLevel(it.row.container) && (it.item.type != ItemType.FOLDER || children[it.row.id].orEmpty().isNotEmpty()) }

        // 3. Dock.
        val hotseat = top.filter { it.row.container == FavoriteContainers.HOTSEAT }
        val launcher3Style = hotseat.all { it.row.screen == it.row.cellX.toLong() }
        val dockOrdered = if (launcher3Style) hotseat.sortedBy { it.row.cellX }
        else hotseat.sortedWith(compareBy({ it.row.screen }, { it.row.cellX }, { it.row.cellY }))
        val dockSlot = HashMap<Long, Pair<Int, Int>>() // row id → (page, slot)
        val keepPositions = dockOrdered.all { m ->
            val page = if (launcher3Style) 0 else m.row.screen.toInt()
            page in 0 until target.dockPages && m.row.cellX in 0 until target.dockSlots
        } && dockOrdered.map { (if (launcher3Style) 0L else it.row.screen) to it.row.cellX }.distinct().size == dockOrdered.size
        val dockOverflow = ArrayList<Mapped>()
        if (keepPositions) {
            for (m in dockOrdered) dockSlot[m.row.id] = (if (launcher3Style) 0 else m.row.screen.toInt()) to m.row.cellX
        } else {
            dockOrdered.forEachIndexed { i, m ->
                if (i < target.dockCapacity) dockSlot[m.row.id] = (i / target.dockSlots) to (i % target.dockSlots)
                else dockOverflow += m
            }
        }

        // 4. Desktop pages: order by screen rank, drop empty pages.
        val desktop = top.filter { it.row.container == FavoriteContainers.DESKTOP }
        val rankOf: (Long) -> Long = { s -> source.screenRanks?.get(s)?.toLong() ?: s }
        val pageKeys = desktop.map { rankOf(it.row.screen) }.distinct().sorted()
        // Rescaler keys are indexes into [keyed] (row ids are longs from a foreign file).
        val keyed = desktop + dockOverflow
        val boxes = desktop.mapIndexed { i, m -> GridRescaler.Box(i, m.row.cellX.coerceAtLeast(0), m.row.cellY.coerceAtLeast(0)) }
        val sourceGrid = GridRescaler.extentOf(boxes, source.grid)
        val pages = pageKeys.map { k -> boxes.filter { rankOf(desktop[it.key].row.screen) == k } }
        val extra = dockOverflow.indices.map { GridRescaler.Box(desktop.size + it, 0, 0) }
        val laid = GridRescaler.layout(pages, sourceGrid, target.grid, extra)

        // 5. Assign ids and build items: desktop, dock, then folder contents.
        val out = ArrayList<BackupItem>()
        val icons = HashMap<Long, ByteArray>()
        var next = firstId
        val newId = HashMap<Long, Long>()
        fun emit(m: Mapped, item: BackupItem) {
            val id = next++
            newId[m.row.id] = id
            out += item.copy(id = id)
            if (item.type == ItemType.INTENT_SHORTCUT) m.row.icon?.let { icons[id] = it }
        }
        for (p in laid.placed.sortedWith(compareBy({ it.page }, { it.y }, { it.x }))) {
            val m = keyed.getOrNull(p.key) ?: continue
            emit(m, m.item.copy(container = Container.DESKTOP, screen = p.page, cellX = p.x, cellY = p.y, spanX = 1, spanY = 1))
        }
        for (m in dockOrdered) {
            val (page, slot) = dockSlot[m.row.id] ?: continue
            emit(m, m.item.copy(container = Container.DOCK, screen = page, cellX = slot, cellY = 0))
        }
        for ((folderRowId, list) in children) {
            val folderId = newId[folderRowId] ?: continue
            list.sortedWith(compareBy({ it.row.rank ?: Int.MAX_VALUE }, { it.row.cellY }, { it.row.cellX }, { it.row.id }))
                .forEachIndexed { rank, m -> emit(m, m.item.copy(container = folderId, screen = 0, cellX = rank, cellY = 0)) }
        }

        val stats = ImportStats(
            apps = out.count { it.type == ItemType.APP },
            folders = out.count { it.type == ItemType.FOLDER },
            shortcuts = out.count { it.type == ItemType.INTENT_SHORTCUT || it.type == ItemType.DEEP_SHORTCUT },
            dockItems = out.count { it.container == Container.DOCK },
            pages = laid.pageCount,
            widgetsDropped = widgets,
            deepShortcutsDropped = deepDropped,
            notInstalled = notInstalled,
            otherDropped = other,
            moved = laid.moved,
            dockOverflow = dockOverflow.size,
            sourceGrid = sourceGrid,
            targetGrid = target.grid,
        )
        return ImportResult(ImportPlan(out, widgets + deepDropped + notInstalled + other), stats, icons)
    }
}
