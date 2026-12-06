package org.openlauncher.widgets

/** A rectangle of whole cells on one desktop page. */
data class CellRect(val x: Int, val y: Int, val spanX: Int, val spanY: Int)

/** Where a new item goes; [newPage] is true when [screen] is a page that doesn't exist yet. */
data class CellPlacement(val screen: Int, val cellX: Int, val cellY: Int, val newPage: Boolean)

/**
 * Minimal free-cell search for adding items while the Launcher activity may not be running
 * (Pin-item requests). Order: preferred page first, then the following pages, then earlier ones,
 * and finally a new page after the last.
 */
class FreeCellFinder(private val columns: Int, private val rows: Int) {

    /** Occupancy grid for one page. */
    inner class Page(occupied: Collection<CellRect>) {
        private val cells = Array(rows) { BooleanArray(columns) }

        init { occupied.forEach { mark(it) } }

        private fun mark(r: CellRect) {
            for (yy in r.y until r.y + r.spanY) for (xx in r.x until r.x + r.spanX) {
                if (yy in 0 until rows && xx in 0 until columns) cells[yy][xx] = true
            }
        }

        fun isFree(x: Int, y: Int, spanX: Int, spanY: Int): Boolean {
            if (x < 0 || y < 0 || x + spanX > columns || y + spanY > rows) return false
            for (yy in y until y + spanY) for (xx in x until x + spanX) if (cells[yy][xx]) return false
            return true
        }

        /** First free top-left cell scanning row by row, or null. */
        fun findFree(spanX: Int, spanY: Int): Pair<Int, Int>? {
            for (y in 0..rows - spanY) for (x in 0..columns - spanX) if (isFree(x, y, spanX, spanY)) return x to y
            return null
        }
    }

    /**
     * [occupiedByPage] maps page index to occupied rects. Spans larger than the grid are clamped
     * to it. Pages beyond [pageCount] that already hold items count as existing pages.
     */
    fun find(occupiedByPage: Map<Int, Collection<CellRect>>, pageCount: Int, preferredPage: Int, spanX: Int, spanY: Int): CellPlacement {
        val sx = spanX.coerceIn(1, columns)
        val sy = spanY.coerceIn(1, rows)
        val count = maxOf(1, pageCount, (occupiedByPage.keys.maxOrNull() ?: -1) + 1)
        val start = preferredPage.coerceIn(0, count - 1)
        val order = (start until count) + (0 until start)
        for (screen in order) {
            Page(occupiedByPage[screen].orEmpty()).findFree(sx, sy)?.let { (x, y) ->
                return CellPlacement(screen, x, y, newPage = false)
            }
        }
        return CellPlacement(count, 0, 0, newPage = true)
    }

    companion object {
        /** Footprint of a placed item; a half-cell (subgrid) shift makes it touch one more cell. */
        fun footprint(cellX: Int, cellY: Int, spanX: Int, spanY: Int, subX: Int, subY: Int) =
            CellRect(cellX, cellY, spanX + (if (subX != 0) 1 else 0), spanY + (if (subY != 0) 1 else 0))
    }
}
