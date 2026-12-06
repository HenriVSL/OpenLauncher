package org.openlauncher.home

import kotlin.math.roundToInt

/** Widget resize snapping. Pure Kotlin; unit tested. */
object ResizeMath {
    enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

    /**
     * Moves one [edge] of [start] by [deltaCells] (fractional, in cells) and snaps to whole cells
     * (spans are stored in whole cells). The opposite edge stays put; the result stays inside the
     * grid, at least [minSpanX]×[minSpanY]. When the requested size would cover another item
     * (and [allowOverlap] is off) the largest valid size short of it is used.
     */
    fun resize(
        occ: GridOccupancy, start: GridRect, edge: Edge, deltaCells: Float, selfId: Long,
        allowOverlap: Boolean, minSpanX: Int = 1, minSpanY: Int = 1,
    ): GridRect {
        var d = deltaCells.roundToInt()
        while (true) {
            attempt(occ, start, edge, d, selfId, allowOverlap, minSpanX, minSpanY)?.let { return it }
            if (d == 0) return start
            d -= Integer.signum(d)
        }
    }

    private fun attempt(
        occ: GridOccupancy, start: GridRect, edge: Edge, d: Int, selfId: Long,
        allowOverlap: Boolean, minSpanX: Int, minSpanY: Int,
    ): GridRect? {
        var ux = start.ux
        var uy = start.uy
        var sx = start.spanX
        var sy = start.spanY
        when (edge) {
            Edge.LEFT -> {
                val right = start.ux + start.uw
                sx = (start.spanX - d).coerceAtLeast(minSpanX)
                ux = right - sx * 2
                while (ux < 0) { sx--; ux += 2 }
            }
            Edge.RIGHT -> {
                sx = (start.spanX + d).coerceAtLeast(minSpanX)
                while (ux + sx * 2 > occ.unitCols && sx > minSpanX) sx--
            }
            Edge.TOP -> {
                val bottom = start.uy + start.uh
                sy = (start.spanY - d).coerceAtLeast(minSpanY)
                uy = bottom - sy * 2
                while (uy < 0) { sy--; uy += 2 }
            }
            Edge.BOTTOM -> {
                sy = (start.spanY + d).coerceAtLeast(minSpanY)
                while (uy + sy * 2 > occ.unitRows && sy > minSpanY) sy--
            }
        }
        if (sx < 1 || sy < 1) return null
        val r = GridRect(ux, uy, sx, sy)
        if (!occ.fits(r)) return null
        if (!allowOverlap && !occ.isFree(r, setOf(selfId))) return null
        return r
    }
}
