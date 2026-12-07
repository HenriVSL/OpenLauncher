package org.openlauncher.quickstart.importer

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class GridSize(val columns: Int, val rows: Int) {
    /** Rows × columns, as Home screen → Desktop grid shows it. */
    override fun toString() = "$rows × $columns"
}

/**
 * Fits imported desktop pages onto OpenLauncher's grid.
 *
 * A dimension that already fits keeps its coordinates (a 4-column layout stays top-left aligned on
 * 5 columns rather than spreading out). A dimension that is too large is scaled proportionally.
 * Items that then collide, or no longer fit, move to the nearest free cell on the same page, and
 * when the page is full they flow onto new pages added after the last one.
 */
object GridRescaler {

    /** One item on a source page; [key] identifies it in the result. */
    data class Box(val key: Int, val x: Int, val y: Int, val w: Int = 1, val h: Int = 1)

    data class Placed(val key: Int, val page: Int, val x: Int, val y: Int, val w: Int, val h: Int)

    data class Result(
        val placed: List<Placed>,
        val pageCount: Int,
        /** Items that could not keep their (scaled) cell: moved on the page or to a new page. */
        val moved: Int,
    )

    fun scaleCoord(v: Int, span: Int, from: Int, to: Int): Int {
        val scaled = if (from <= to) v else (v.toDouble() * to / from).roundToInt()
        return scaled.coerceIn(0, max(0, to - span))
    }

    fun scaleSpan(span: Int, from: Int, to: Int): Int {
        val scaled = if (from <= to) span else (span.toDouble() * to / from).roundToInt()
        return scaled.coerceIn(1, to)
    }

    /**
     * Lays out [pages] (index = page order) from [source] onto [target]. [extra] items (for example
     * dock overflow) are placed after everything else, in order, at the first free cells.
     */
    fun layout(pages: List<List<Box>>, source: GridSize, target: GridSize, extra: List<Box> = emptyList()): Result {
        val placed = ArrayList<Placed>()
        val grids = ArrayList<Array<BooleanArray>>()
        fun grid(page: Int): Array<BooleanArray> {
            while (grids.size <= page) grids += Array(target.rows) { BooleanArray(target.columns) }
            return grids[page]
        }
        val overflow = ArrayList<Box>()
        var moved = 0

        pages.forEachIndexed { page, boxes ->
            val occ = grid(page)
            for (b in boxes.sortedWith(compareBy({ it.y }, { it.x }, { it.key }))) {
                val w = scaleSpan(b.w, source.columns, target.columns)
                val h = scaleSpan(b.h, source.rows, target.rows)
                val x = scaleCoord(b.x, w, source.columns, target.columns)
                val y = scaleCoord(b.y, h, source.rows, target.rows)
                if (isFree(occ, x, y, w, h)) {
                    mark(occ, x, y, w, h)
                    placed += Placed(b.key, page, x, y, w, h)
                    continue
                }
                moved++
                val spot = nearestFree(occ, x, y, w, h)
                if (spot == null) {
                    overflow += b.copy(w = w, h = h)
                } else {
                    mark(occ, spot.first, spot.second, w, h)
                    placed += Placed(b.key, page, spot.first, spot.second, w, h)
                }
            }
        }

        // Flow the rest onto pages after the last one that had items, first free cell first.
        var page = pages.size
        fun flow(b: Box) {
            val w = b.w.coerceIn(1, target.columns)
            val h = b.h.coerceIn(1, target.rows)
            while (true) {
                val occ = grid(page)
                val spot = firstFree(occ, w, h)
                if (spot != null) {
                    mark(occ, spot.first, spot.second, w, h)
                    placed += Placed(b.key, page, spot.first, spot.second, w, h)
                    return
                }
                page++
            }
        }
        overflow.forEach(::flow)
        // Extra items fill free cells from the first page on before adding pages.
        for (b in extra) {
            val w = b.w.coerceIn(1, target.columns)
            val h = b.h.coerceIn(1, target.rows)
            var p = 0
            while (true) {
                val occ = grid(p)
                val spot = firstFree(occ, w, h)
                if (spot != null) {
                    mark(occ, spot.first, spot.second, w, h)
                    placed += Placed(b.key, p, spot.first, spot.second, w, h)
                    break
                }
                p++
            }
        }
        val pageCount = if (placed.isEmpty()) 0 else placed.maxOf { it.page } + 1
        return Result(placed, pageCount, moved)
    }

    private fun isFree(occ: Array<BooleanArray>, x: Int, y: Int, w: Int, h: Int): Boolean {
        if (x < 0 || y < 0 || y + h > occ.size || x + w > occ[0].size) return false
        for (r in y until y + h) for (c in x until x + w) if (occ[r][c]) return false
        return true
    }

    private fun mark(occ: Array<BooleanArray>, x: Int, y: Int, w: Int, h: Int) {
        for (r in y until y + h) for (c in x until x + w) occ[r][c] = true
    }

    private fun firstFree(occ: Array<BooleanArray>, w: Int, h: Int): Pair<Int, Int>? {
        for (y in 0..occ.size - h) for (x in 0..occ[0].size - w) if (isFree(occ, x, y, w, h)) return x to y
        return null
    }

    /** Free spot closest to (x, y); ties go to the earlier spot in reading order. */
    private fun nearestFree(occ: Array<BooleanArray>, x: Int, y: Int, w: Int, h: Int): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestD = Int.MAX_VALUE
        for (cy in 0..occ.size - h) for (cx in 0..occ[0].size - w) {
            if (!isFree(occ, cx, cy, w, h)) continue
            val d = (cx - x) * (cx - x) + (cy - y) * (cy - y)
            if (d < bestD) { bestD = d; best = cx to cy }
        }
        return best
    }

    /** Smallest grid that holds every box (at least [declared] when the file states its grid). */
    fun extentOf(boxes: Collection<Box>, declared: GridSize?): GridSize {
        val cols = max(declared?.columns ?: 1, boxes.maxOfOrNull { it.x + it.w } ?: 1)
        val rows = max(declared?.rows ?: 1, boxes.maxOfOrNull { it.y + it.h } ?: 1)
        return GridSize(min(cols, 64), min(rows, 64))
    }
}
