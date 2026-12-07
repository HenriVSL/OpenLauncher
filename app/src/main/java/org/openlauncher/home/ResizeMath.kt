package org.openlauncher.home

import kotlin.math.roundToInt

/** Widget resize snapping. Pure Kotlin; unit tested. */
object ResizeMath {
    enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

    /**
     * Moves one [edge] of [start] by [deltaCells] (fractional, in cells) and snaps. Spans are
     * stored in whole cells, so without [subgrid] the edge snaps to cell lines and the opposite
     * edge stays put. With [subgrid] the dragged edge snaps to half-cell lines; when that leaves a
     * half-cell span, the opposite edge gives half a cell (outwards when growing, inwards when
     * shrinking), so the widget may end up on a half-cell offset.
     *
     * The result stays inside the grid, at least [minSpanX]×[minSpanY]. When the requested size
     * would cover another item (and [allowOverlap] is off) the largest valid size short of it is
     * used.
     */
    fun resize(
        occ: GridOccupancy, start: GridRect, edge: Edge, deltaCells: Float, selfId: Long,
        allowOverlap: Boolean, minSpanX: Int = 1, minSpanY: Int = 1, subgrid: Boolean = false,
    ): GridRect {
        val stepUnits = if (subgrid) 1 else 2
        var d = if (subgrid) (deltaCells * 2).roundToInt() else deltaCells.roundToInt() * 2
        while (true) {
            attempt(occ, start, edge, d, selfId, allowOverlap, minSpanX, minSpanY)?.let { return it }
            if (d == 0) return start
            d -= Integer.signum(d) * minOf(stepUnits, kotlin.math.abs(d))
        }
    }

    /**
     * Candidate (position, span) pairs on one axis. [pos]/[len] in units, [startEdge] = the
     * dragged edge is the low one (left/top), [d] = edge movement in units.
     */
    private fun axis(pos: Int, len: Int, startEdge: Boolean, d: Int, minSpan: Int): List<Pair<Int, Int>> {
        val lo = if (startEdge) pos + d else pos
        val hi = if (startEdge) pos + len else pos + len + d
        val width = hi - lo
        val growing = if (startEdge) d < 0 else d > 0
        if (width < minSpan * 2) {
            // Too small: stop at the minimum with the opposite edge fixed.
            return listOf(if (startEdge) (pos + len - minSpan * 2) to minSpan else pos to minSpan)
        }
        val spans = if (width % 2 == 0) listOf(width / 2)
        else if (growing) listOf((width + 1) / 2, (width - 1) / 2) else listOf((width - 1) / 2, (width + 1) / 2)
        // The dragged edge stays where the finger put it; the far edge absorbs the half cell.
        return spans.filter { it >= minSpan }.map { s -> (if (startEdge) lo else hi - s * 2) to s }
    }

    private fun attempt(
        occ: GridOccupancy, start: GridRect, edge: Edge, d: Int, selfId: Long,
        allowOverlap: Boolean, minSpanX: Int, minSpanY: Int,
    ): GridRect? {
        val candidates: List<GridRect> = when (edge) {
            Edge.LEFT, Edge.RIGHT -> axis(start.ux, start.uw, edge == Edge.LEFT, d, minSpanX)
                .map { (p, s) -> GridRect(p, start.uy, s, start.spanY) }
            Edge.TOP, Edge.BOTTOM -> axis(start.uy, start.uh, edge == Edge.TOP, d, minSpanY)
                .map { (p, s) -> GridRect(start.ux, p, start.spanX, s) }
        }
        for (r in candidates) {
            val fitted = clampInto(occ, r, edge)
            if (fitted.spanX < 1 || fitted.spanY < 1) continue
            if (!occ.fits(fitted)) continue
            if (!allowOverlap && !occ.isFree(fitted, setOf(selfId))) continue
            return fitted
        }
        return null
    }

    /** Shrinks a rect that sticks out of the grid on the dragged side back inside it. */
    private fun clampInto(occ: GridOccupancy, r: GridRect, edge: Edge): GridRect {
        var ux = r.ux; var uy = r.uy; var sx = r.spanX; var sy = r.spanY
        when (edge) {
            Edge.LEFT -> while (ux < 0 && sx > 1) { sx--; ux += 2 }
            Edge.RIGHT -> while (ux + sx * 2 > occ.unitCols && sx > 1) sx--
            Edge.TOP -> while (uy < 0 && sy > 1) { sy--; uy += 2 }
            Edge.BOTTOM -> while (uy + sy * 2 > occ.unitRows && sy > 1) sy--
        }
        return GridRect(ux, uy, sx, sy)
    }
}
