package org.openlauncher.quickstart.importer

import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.settings.backup.BackupItem
import org.openlauncher.settings.backup.ImportPlan

/**
 * Fits an OpenLauncher portable layout (exported on a device with another grid or dock size) onto
 * this device's grid, and summarises it for the Quick start preview.
 */
object PlanRescaler {

    /**
     * [declared] is the grid recorded in the file. Older files have none: the grid is then inferred
     * from item positions, which only says how far the items reach (a 6 × 5 layout whose items
     * stop at row 5 looks like 5 × 5), so an inferred grid is reported only where it is larger
     * than this device's and never smaller.
     */
    fun rescale(plan: ImportPlan, target: TargetLayout, declared: GridSize? = null): Pair<ImportPlan, ImportStats> {
        val items = plan.items
        val desktop = items.filter { it.container == Container.DESKTOP }
        val dock = items.filter { it.container == Container.DOCK }.sortedWith(compareBy({ it.screen }, { it.cellX }))
        val dockFits = dock.all { it.screen in 0 until target.dockPages && it.cellX in 0 until target.dockSlots }
        val dockPlaced = HashMap<Long, Pair<Int, Int>>()
        val dockOverflow = ArrayList<Long>()
        if (dockFits) {
            dock.forEach { dockPlaced[it.id] = it.screen to it.cellX }
        } else {
            dock.forEachIndexed { i, it ->
                if (i < target.dockCapacity) dockPlaced[it.id] = (i / target.dockSlots) to (i % target.dockSlots)
                else dockOverflow += it.id
            }
        }

        val boxes = desktop.mapIndexed { i, it -> GridRescaler.Box(i, it.cellX, it.cellY, it.spanX, it.spanY) }
        val source = GridRescaler.extentOf(boxes, declared)
        val reported = declared ?: source.takeIf { it.columns > target.grid.columns || it.rows > target.grid.rows }
            ?.let { GridSize(maxOf(it.columns, target.grid.columns), maxOf(it.rows, target.grid.rows)) }
        val pageKeys = desktop.map { it.screen }.distinct().sorted()
        val pages = pageKeys.map { p -> boxes.filter { desktop[it.key].screen == p } }
        val extra = dockOverflow.indices.map { GridRescaler.Box(desktop.size + it, 0, 0) }
        val laid = GridRescaler.layout(pages, source, target.grid, extra)
        val byId = items.associateBy { it.id }
        val keyed = desktop.map { it.id } + dockOverflow

        val moved = HashMap<Long, BackupItem>()
        for (p in laid.placed) {
            val id = keyed[p.key]
            val item = byId.getValue(id)
            val same = item.container == Container.DESKTOP && p.x == item.cellX && p.y == item.cellY
            moved[id] = item.copy(
                container = Container.DESKTOP, screen = p.page, cellX = p.x, cellY = p.y, spanX = p.w, spanY = p.h,
                subX = if (same) item.subX else 0, subY = if (same) item.subY else 0,
            )
        }
        for ((id, pos) in dockPlaced) moved[id] = byId.getValue(id).copy(screen = pos.first, cellX = pos.second, cellY = 0)
        val out = items.mapNotNull { moved[it.id] ?: it.takeIf { i -> i.container != Container.DESKTOP && i.container != Container.DOCK } }

        val stats = ImportStats(
            apps = out.count { it.type == ItemType.APP },
            folders = out.count { it.type == ItemType.FOLDER },
            shortcuts = out.count { it.type == ItemType.INTENT_SHORTCUT || it.type == ItemType.DEEP_SHORTCUT },
            dockItems = out.count { it.container == Container.DOCK },
            pages = laid.pageCount,
            notInstalled = plan.skipped,
            moved = laid.moved,
            dockOverflow = dockOverflow.size,
            sourceGrid = reported,
            targetGrid = target.grid,
        )
        return ImportPlan(out, plan.skipped) to stats
    }
}
