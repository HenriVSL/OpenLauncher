package org.openlauncher.feed

import kotlin.math.ceil

/**
 * Pure rules of the feed widget column: initial and allowed heights, order changes and the drop
 * position while dragging a widget. Feed widgets are layout items in Container.FEED whose cellX is
 * the order from the top and whose extras "h" is the height in dp.
 */
object FeedLayout {

    const val MIN_HEIGHT_DP = 48
    /** Used when the provider gives no size at all. */
    const val DEFAULT_HEIGHT_DP = 160

    /**
     * Height a newly added widget starts with: its default cell height on Android 12+
     * ([targetCellHeight] > 0), otherwise its minimum height rounded up to whole cells, as on the
     * desktop. [cellHeightDp] is the desktop cell height estimate.
     */
    fun initialHeightDp(targetCellHeight: Int, minHeightDp: Int, cellHeightDp: Int, maxDp: Int): Int {
        val h = when {
            cellHeightDp <= 0 -> if (minHeightDp > 0) minHeightDp else DEFAULT_HEIGHT_DP
            targetCellHeight > 0 -> targetCellHeight * cellHeightDp
            minHeightDp > 0 -> maxOf(1, ceil(minHeightDp.toDouble() / cellHeightDp).toInt()) * cellHeightDp
            else -> DEFAULT_HEIGHT_DP
        }
        return clampHeight(h, maxDp)
    }

    fun clampHeight(dp: Int, maxDp: Int): Int = dp.coerceIn(MIN_HEIGHT_DP, maxOf(MIN_HEIGHT_DP, maxDp))

    /** Order value for a widget appended at the bottom. */
    fun nextOrder(orders: Collection<Int>): Int = (orders.maxOrNull() ?: -1) + 1

    /** Whether the widget at [id] in [ids] (top to bottom) can move by [delta] (−1 up, +1 down). */
    fun canMove(ids: List<Long>, id: Long, delta: Int): Boolean {
        val i = ids.indexOf(id)
        return i >= 0 && delta != 0 && i + delta in ids.indices
    }

    /** [ids] after moving [id] by [delta] places; unchanged when it can't move. */
    fun move(ids: List<Long>, id: Long, delta: Int): List<Long> {
        val i = ids.indexOf(id)
        if (!canMove(ids, id, delta)) return ids
        return reorder(ids, i, i + delta)
    }

    /** [ids] with the element at [from] moved to [to]. */
    fun <T> reorder(ids: List<T>, from: Int, to: Int): List<T> {
        if (from !in ids.indices || to !in ids.indices || from == to) return ids
        val out = ids.toMutableList()
        out.add(to, out.removeAt(from))
        return out
    }

    /**
     * Index the dragged widget ([from]) would take with its centre at [center], given every
     * widget's resting [tops] and [heights] (same coordinate space): it passes a neighbour once its
     * centre crosses the neighbour's centre.
     */
    fun dropIndex(tops: List<Int>, heights: List<Int>, from: Int, center: Float): Int {
        var to = from
        for (i in tops.indices) {
            if (i == from) continue
            val c = tops[i] + heights[i] / 2f
            if (i < from && center < c) to = minOf(to, i)
            if (i > from && center > c) to = maxOf(to, i)
        }
        return to
    }

    /**
     * How far (in the same units as [slot]) the widget at [i] shifts while the dragged one moves
     * from [from] to [to]; [slot] is the dragged widget's height plus spacing.
     */
    fun shiftFor(i: Int, from: Int, to: Int, slot: Int): Int = when {
        i == from -> 0
        from < to && i in (from + 1)..to -> -slot
        to < from && i in to until from -> slot
        else -> 0
    }
}
