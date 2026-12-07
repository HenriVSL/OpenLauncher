package org.openlauncher.home

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * "Push items aside" when an item is dropped on occupied cells (Launcher3's reorder). Works on
 * the half-cell unit grid of [GridOccupancy], so half-cell (subgrid) positions and multi-cell
 * widgets take part like any icon. Pure Kotlin; unit tested.
 *
 * Candidate solutions:
 * - **Push**: the blocking items, plus whatever they bump into, slide together in one direction
 *   until the target area is clear (one solution per direction).
 * - **Nearest free**: each blocking item jumps to the free area closest to where it was.
 *
 * The cheapest one wins: total distance moved weighted by item area, plus a small penalty for
 * pushing against the direction the finger is moving.
 */
object Reorder {

    private val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

    /**
     * New rects for the items that must move so [target] is free for [draggedId] (which is
     * ignored: its old spot counts as free). Empty when [target] is already free; null when no
     * arrangement fits. [hintX]/[hintY] is the drag direction (any scale; 0,0 = none).
     */
    fun solve(
        occ: GridOccupancy, target: GridRect, draggedId: Long,
        hintX: Float = 0f, hintY: Float = 0f,
    ): Map<Long, GridRect>? {
        if (!occ.fits(target)) return null
        val rects = LinkedHashMap<Long, GridRect>()
        for ((id, r) in occ.rects) if (id != draggedId) rects[id] = r
        val blockers = rects.filterValues { it.overlaps(target) }.keys
        if (blockers.isEmpty()) return emptyMap()
        val hl = sqrt(hintX * hintX + hintY * hintY)
        var best: Map<Long, GridRect>? = null
        var bestScore = Float.MAX_VALUE
        val step = if (occ.subgrid) 1 else 2
        for ((dx, dy) in DIRS) {
            val moves = push(occ, rects, blockers, target, dx, dy, step) ?: continue
            val penalty = if (hl > 0f) 1f - (dx * hintX + dy * hintY) / hl else 1f
            val s = cost(rects, moves) + penalty
            if (s < bestScore) { bestScore = s; best = moves }
        }
        nearestFree(occ, rects, blockers, target)?.let { moves ->
            val s = cost(rects, moves) + 1f
            if (s < bestScore) { bestScore = s; best = moves }
        }
        return best
    }

    private fun cost(old: Map<Long, GridRect>, moves: Map<Long, GridRect>): Float {
        var c = 0f
        for ((id, r) in moves) {
            val o = old.getValue(id)
            val d = abs(r.ux - o.ux) + abs(r.uy - o.uy)
            // Bigger items moving is more disruptive; leaving a whole-cell spot for a half cell too.
            c += d * (1f + 0.25f * (r.spanX * r.spanY - 1))
            if ((r.ux - o.ux) % 2 != 0 || (r.uy - o.uy) % 2 != 0) c += 0.5f
        }
        return c
    }

    /** Slides [blockers] and everything they bump into by [step] units at a time along (dx, dy). */
    private fun push(
        occ: GridOccupancy, rects: Map<Long, GridRect>, blockers: Set<Long>, target: GridRect,
        dx: Int, dy: Int, step: Int,
    ): Map<Long, GridRect>? {
        val cur = HashMap(rects)
        val cluster = LinkedHashSet(blockers)
        val limit = (occ.unitCols + occ.unitRows) * 2 + rects.size
        repeat(limit) {
            val moved = cluster.associateWith { cur.getValue(it).let { r -> GridRect(r.ux + dx * step, r.uy + dy * step, r.spanX, r.spanY) } }
            if (moved.values.any { !occ.fits(it) }) return null
            val hits = cur.keys.filter { id -> id !in cluster && moved.values.any { it.overlaps(cur.getValue(id)) } }
            if (hits.isNotEmpty()) {
                cluster += hits
                return@repeat
            }
            cur.putAll(moved)
            if (cluster.none { cur.getValue(it).overlaps(target) }) {
                return cluster.associateWith { cur.getValue(it) }.filter { (id, r) -> rects[id] != r }
            }
        }
        return null
    }

    /** Each blocker, biggest first, takes the free area nearest its old spot. */
    private fun nearestFree(
        occ: GridOccupancy, rects: Map<Long, GridRect>, blockers: Set<Long>, target: GridRect,
    ): Map<Long, GridRect>? {
        val o = GridOccupancy(occ.columns, occ.rows, occ.subgrid)
        for ((id, r) in rects) if (id !in blockers) o.mark(r, id)
        o.mark(target, RESERVED)
        val out = LinkedHashMap<Long, GridRect>()
        val order = blockers.sortedWith(compareByDescending<Long> { rects.getValue(it).let { r -> r.spanX * r.spanY } }.thenBy { it })
        for (id in order) {
            val r = rects.getValue(id)
            val spot = o.findNearestFree(r.ux, r.uy, r.spanX, r.spanY) ?: return null
            o.mark(spot, id)
            out[id] = spot
        }
        return out
    }

    private const val RESERVED = Long.MIN_VALUE
}
