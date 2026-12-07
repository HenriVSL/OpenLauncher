package org.openlauncher.home

/**
 * A rectangle on a home grid measured in half-cell units ("units"). Whole-cell positions are even
 * units; with subgrid positioning an item may sit one unit (half a cell) further right/down.
 * Spans are always whole cells (the layout database stores whole-cell spans).
 */
data class GridRect(val ux: Int, val uy: Int, val spanX: Int, val spanY: Int) {
    val uw: Int get() = spanX * 2
    val uh: Int get() = spanY * 2
    val cellX: Int get() = ux / 2
    val cellY: Int get() = uy / 2
    val subX: Int get() = ux % 2
    val subY: Int get() = uy % 2

    fun overlaps(o: GridRect): Boolean =
        ux < o.ux + o.uw && o.ux < ux + uw && uy < o.uy + o.uh && o.uy < uy + uh

    companion object {
        fun of(cellX: Int, cellY: Int, subX: Int, subY: Int, spanX: Int, spanY: Int) =
            GridRect(cellX * 2 + subX.coerceIn(0, 1), cellY * 2 + subY.coerceIn(0, 1), spanX, spanY)
    }
}

/**
 * Which half-cell units of a [columns]×[rows] grid are taken, and by which item id (0 = free).
 * Pure Kotlin so placement, drop and resize rules can be unit tested.
 */
class GridOccupancy(val columns: Int, val rows: Int, val subgrid: Boolean = false) {
    val unitCols = columns * 2
    val unitRows = rows * 2
    private val owners = LongArray(unitCols * unitRows)
    private val _rects = LinkedHashMap<Long, GridRect>()

    /** The rect each marked owner was marked with (last mark wins), for reorder solving. */
    val rects: Map<Long, GridRect> get() = _rects

    fun clear() { owners.fill(0); _rects.clear() }

    /** Marks [r] as taken by [owner]; parts outside the grid are ignored. */
    fun mark(r: GridRect, owner: Long) {
        fill(r, owner)
        if (owner != 0L) _rects[owner] = r
    }

    fun unmark(r: GridRect) {
        fill(r, 0)
        _rects.entries.removeAll { it.value == r }
    }

    private fun fill(r: GridRect, value: Long) {
        for (y in r.uy until r.uy + r.uh) for (x in r.ux until r.ux + r.uw) {
            if (x in 0 until unitCols && y in 0 until unitRows) owners[y * unitCols + x] = value
        }
    }

    fun ownerAt(ux: Int, uy: Int): Long =
        if (ux in 0 until unitCols && uy in 0 until unitRows) owners[uy * unitCols + ux] else 0

    fun fits(r: GridRect): Boolean =
        r.ux >= 0 && r.uy >= 0 && r.ux + r.uw <= unitCols && r.uy + r.uh <= unitRows

    /** True when [r] lies inside the grid and every unit is free or owned by one of [ignore]. */
    fun isFree(r: GridRect, ignore: Set<Long> = emptySet()): Boolean {
        if (!fits(r)) return false
        for (y in r.uy until r.uy + r.uh) for (x in r.ux until r.ux + r.uw) {
            val o = owners[y * unitCols + x]
            if (o != 0L && o !in ignore) return false
        }
        return true
    }

    /** Item ids overlapping [r]. */
    fun ownersIn(r: GridRect): Set<Long> {
        val out = LinkedHashSet<Long>()
        for (y in r.uy until r.uy + r.uh) for (x in r.ux until r.ux + r.uw) {
            val o = ownerAt(x, y)
            if (o != 0L) out += o
        }
        return out
    }

    val isEmpty: Boolean get() = owners.all { it == 0L }

    /**
     * First free area of [spanX]×[spanY] in reading order. Whole-cell positions are preferred;
     * with subgrid on, half-cell positions are tried when no whole-cell spot is left.
     */
    fun findFirstFree(spanX: Int, spanY: Int, ignore: Set<Long> = emptySet()): GridRect? {
        val sx = spanX.coerceIn(1, columns)
        val sy = spanY.coerceIn(1, rows)
        scan(sx, sy, 2, ignore)?.let { return it }
        if (subgrid) scan(sx, sy, 1, ignore)?.let { return it }
        return null
    }

    private fun scan(sx: Int, sy: Int, step: Int, ignore: Set<Long>): GridRect? {
        var uy = 0
        while (uy + sy * 2 <= unitRows) {
            var ux = 0
            while (ux + sx * 2 <= unitCols) {
                val r = GridRect(ux, uy, sx, sy)
                if (isFree(r, ignore)) return r
                ux += step
            }
            uy += step
        }
        return null
    }

    /**
     * The free area closest to the proposed top-left unit ([ux], [uy]), by squared distance.
     * Whole cells only unless subgrid is on. Null when nothing fits.
     */
    fun findNearestFree(ux: Int, uy: Int, spanX: Int, spanY: Int, ignore: Set<Long> = emptySet()): GridRect? {
        val step = if (subgrid) 1 else 2
        var best: GridRect? = null
        var bestD = Int.MAX_VALUE
        var y = 0
        while (y + spanY * 2 <= unitRows) {
            var x = 0
            while (x + spanX * 2 <= unitCols) {
                val r = GridRect(x, y, spanX, spanY)
                if (isFree(r, ignore)) {
                    val d = (x - ux) * (x - ux) + (y - uy) * (y - uy)
                    if (d < bestD) { bestD = d; best = r }
                }
                x += step
            }
            y += step
        }
        return best
    }

    /**
     * Snaps a fractional top-left (in units, e.g. from the drag position) to the grid. Without
     * subgrid: the nearest whole cell. With subgrid: the nearest half cell, but whole cells keep a
     * wider catch zone (a half-cell offset needs the item placed within 0.2 cells of it), so a
     * roughly aimed drop does not land a quarter cell off by accident. Clamped inside the grid.
     */
    fun snapPoint(fx: Float, fy: Float, spanX: Int, spanY: Int): GridRect {
        fun axis(f: Float): Int {
            if (!subgrid) return Math.round(f / 2f) * 2
            val base = Math.floor(f / 2.0).toInt() * 2
            val frac = f - base
            return when {
                frac < 0.6f -> base
                frac > 1.4f -> base + 2
                else -> base + 1
            }
        }
        return snap(axis(fx), axis(fy), spanX, spanY)
    }

    /** Snaps a proposed top-left unit to the grid: whole cells unless subgrid, clamped inside. */
    fun snap(ux: Int, uy: Int, spanX: Int, spanY: Int): GridRect {
        val sx = spanX.coerceIn(1, columns)
        val sy = spanY.coerceIn(1, rows)
        var x = ux
        var y = uy
        if (!subgrid) { x = Math.floorDiv(x + 1, 2) * 2; y = Math.floorDiv(y + 1, 2) * 2 }
        x = x.coerceIn(0, unitCols - sx * 2)
        y = y.coerceIn(0, unitRows - sy * 2)
        return GridRect(x, y, sx, sy)
    }
}
