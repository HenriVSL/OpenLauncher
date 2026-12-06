package org.openlauncher.widgets

import kotlin.math.ceil

/**
 * Converts a widget provider's size hints into grid spans for the current desktop grid.
 *
 * Inputs are in pixels (AppWidgetProviderInfo already converts minWidth/minHeight to px).
 * [cellWidthPx]/[cellHeightPx] are the size of one desktop cell.
 */
class WidgetSpanCalculator(
    private val cellWidthPx: Int,
    private val cellHeightPx: Int,
    private val columns: Int,
    private val rows: Int,
) {
    data class Spans(val spanX: Int, val spanY: Int)

    /**
     * targetCellWidth/Height (Android 12+) win when set, because the provider asked for an exact
     * cell count; otherwise the minimum size is rounded up to whole cells. A small tolerance keeps a
     * widget whose minimum is a hair above n cells (dp→px rounding) from jumping to n+1.
     */
    fun spansFor(minWidthPx: Int, minHeightPx: Int, targetCellWidth: Int = 0, targetCellHeight: Int = 0): Spans {
        val x = if (targetCellWidth > 0) targetCellWidth else cellsFor(minWidthPx, cellWidthPx)
        val y = if (targetCellHeight > 0) targetCellHeight else cellsFor(minHeightPx, cellHeightPx)
        return Spans(x.coerceIn(1, columns.coerceAtLeast(1)), y.coerceIn(1, rows.coerceAtLeast(1)))
    }

    /** Smallest spans a widget may be resized to (minResizeWidth/Height), never above [full]. */
    fun minSpansFor(minResizeWidthPx: Int, minResizeHeightPx: Int, full: Spans): Spans {
        val x = if (minResizeWidthPx > 0) cellsFor(minResizeWidthPx, cellWidthPx) else full.spanX
        val y = if (minResizeHeightPx > 0) cellsFor(minResizeHeightPx, cellHeightPx) else full.spanY
        return Spans(x.coerceIn(1, full.spanX), y.coerceIn(1, full.spanY))
    }

    private fun cellsFor(sizePx: Int, cellPx: Int): Int {
        if (sizePx <= 0 || cellPx <= 0) return 1
        val raw = sizePx.toDouble() / cellPx
        return ceil(raw - TOLERANCE).toInt().coerceAtLeast(1)
    }

    companion object {
        /** Fraction of a cell a minimum size may overshoot before taking another cell. */
        const val TOLERANCE = 0.05
    }
}
