package org.openlauncher.home

import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/** Grid helpers over layout items. Pure Kotlin; unit tested. */
object Placement {

    fun rectOf(item: LayoutItem): GridRect =
        GridRect.of(item.cellX, item.cellY, item.subX, item.subY, item.spanX.coerceAtLeast(1), item.spanY.coerceAtLeast(1))

    /** Occupancy of one desktop page. */
    fun desktopOccupancy(items: List<LayoutItem>, screen: Int, columns: Int, rows: Int, subgrid: Boolean): GridOccupancy {
        val occ = GridOccupancy(columns, rows, subgrid)
        for (it in items) if (it.container == Container.DESKTOP && it.screen == screen) occ.mark(rectOf(it), it.id)
        return occ
    }

    /** Occupancy of one dock page: a single row of [slots] cells, no subgrid. */
    fun dockOccupancy(items: List<LayoutItem>, page: Int, slots: Int): GridOccupancy {
        val occ = GridOccupancy(slots, 1, false)
        for (it in items) if (it.container == Container.DOCK && it.screen == page) occ.mark(GridRect(it.cellX * 2, 0, 1, 1), it.id)
        return occ
    }

    /** Pages actually needed: the configured count, or more when items sit on later screens. */
    fun pagesNeeded(items: List<LayoutItem>, configured: Int): Int {
        val maxScreen = items.filter { it.container == Container.DESKTOP }.maxOfOrNull { it.screen } ?: -1
        return maxOf(configured, maxScreen + 1, 1)
    }

    data class Found(val screen: Int, val rect: GridRect, val addsPage: Boolean)

    /**
     * First free [spanX]×[spanY] area: the current page first, then later pages, else a new page
     * appended after the last one.
     */
    fun findOnDesktop(
        items: List<LayoutItem>, pageCount: Int, currentPage: Int,
        columns: Int, rows: Int, subgrid: Boolean, spanX: Int, spanY: Int,
    ): Found {
        val sx = spanX.coerceIn(1, columns)
        val sy = spanY.coerceIn(1, rows)
        val start = currentPage.coerceIn(0, maxOf(pageCount - 1, 0))
        for (screen in start until pageCount) {
            desktopOccupancy(items, screen, columns, rows, subgrid).findFirstFree(sx, sy)?.let {
                return Found(screen, it, false)
            }
        }
        return Found(pageCount, GridRect(0, 0, sx, sy), true)
    }

    /**
     * After the desktop grid shrank: moves every desktop item that no longer fits back onto the
     * grid. An item first keeps its page, shifted just enough to fit (spans clamped to the grid);
     * if that spot is taken it goes to the first free area of its page, then of later pages, then of
     * new pages appended at the end. Returns only the items that changed.
     */
    fun fitToGrid(items: List<LayoutItem>, pageCount: Int, columns: Int, rows: Int, subgrid: Boolean): List<LayoutItem> {
        val desktop = items.filter { it.container == Container.DESKTOP }
        val probe = GridOccupancy(columns, rows, subgrid)
        val (fitting, outside) = desktop.partition { probe.fits(rectOf(it)) }
        if (outside.isEmpty()) return emptyList()
        val pages = maxOf(pageCount, (desktop.maxOfOrNull { it.screen } ?: 0) + 1)
        val occ = HashMap<Int, GridOccupancy>()
        fun occOf(screen: Int) = occ.getOrPut(screen) {
            GridOccupancy(columns, rows, subgrid).also { o -> fitting.filter { it.screen == screen }.forEach { o.mark(rectOf(it), it.id) } }
        }
        val moved = ArrayList<LayoutItem>()
        var extraPages = 0
        for (item in outside.sortedWith(compareBy({ it.screen }, { it.cellY }, { it.cellX }))) {
            val sx = item.spanX.coerceIn(1, columns)
            val sy = item.spanY.coerceIn(1, rows)
            val r = rectOf(item)
            val shifted = GridRect(
                r.ux.coerceIn(0, columns * 2 - sx * 2), r.uy.coerceIn(0, rows * 2 - sy * 2), sx, sy,
            )
            var screen = item.screen
            var spot: GridRect? = shifted.takeIf { occOf(screen).isFree(it) } ?: occOf(screen).findFirstFree(sx, sy)
            if (spot == null) {
                for (s in item.screen + 1 until pages + extraPages) {
                    spot = occOf(s).findFirstFree(sx, sy)
                    if (spot != null) { screen = s; break }
                }
            }
            if (spot == null) {
                screen = pages + extraPages++
                spot = GridRect(0, 0, sx, sy)
            }
            occOf(screen).mark(spot, item.id)
            moved += item.copy(
                screen = screen, cellX = spot.cellX, cellY = spot.cellY, subX = spot.subX, subY = spot.subY,
                spanX = sx, spanY = sy,
            )
        }
        return moved
    }

    /** True for item types that can be dropped into a folder or combined into one. */
    fun isIconType(t: ItemType) = t == ItemType.APP || t == ItemType.DEEP_SHORTCUT || t == ItemType.INTENT_SHORTCUT
}

/** What a drop at a proposed grid position would do. */
sealed class DropDecision {
    data class Place(val rect: GridRect) : DropDecision()
    data class CreateFolder(val targetId: Long) : DropDecision()
    data class AddToFolder(val folderId: Long) : DropDecision()
    object Reject : DropDecision()
}

object DropPlanner {
    /**
     * Decides a drop.
     *
     * [proposed] is where the dragged item would land (top-left snapped to the grid).
     * [centerOwner] is the item under the drag centre when the centre is close to that item's
     * centre (the "merge" zone), else 0. [typeOf] resolves an item id's type.
     * Icons dropped in a merge zone make or join a folder; otherwise the item goes to [proposed]
     * when free (or always with [allowOverlap]), else to the nearest free area.
     */
    fun decide(
        occ: GridOccupancy,
        proposed: GridRect,
        draggedIsIcon: Boolean,
        draggedId: Long,
        centerOwner: Long,
        typeOf: (Long) -> ItemType?,
        allowOverlap: Boolean,
        allowFolders: Boolean = true,
    ): DropDecision {
        val ignore = if (draggedId != 0L) setOf(draggedId) else emptySet()
        if (draggedIsIcon && allowFolders && centerOwner != 0L && centerOwner != draggedId) {
            when (typeOf(centerOwner)) {
                ItemType.FOLDER -> return DropDecision.AddToFolder(centerOwner)
                ItemType.APP, ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT -> return DropDecision.CreateFolder(centerOwner)
                else -> {}
            }
        }
        if (!occ.fits(proposed)) return DropDecision.Reject
        if (allowOverlap || occ.isFree(proposed, ignore)) return DropDecision.Place(proposed)
        val near = occ.findNearestFree(proposed.ux, proposed.uy, proposed.spanX, proposed.spanY, ignore)
        return if (near != null) DropDecision.Place(near) else DropDecision.Reject
    }
}
