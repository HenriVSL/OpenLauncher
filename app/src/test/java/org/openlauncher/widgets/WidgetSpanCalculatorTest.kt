package org.openlauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetSpanCalculatorTest {
    // 5 columns × 6 rows of 200×250 px cells.
    private val calc = WidgetSpanCalculator(cellWidthPx = 200, cellHeightPx = 250, columns = 5, rows = 6)

    @Test fun exactMultipleFitsWithoutExtraCell() {
        assertEquals(WidgetSpanCalculator.Spans(2, 1), calc.spansFor(400, 250))
    }

    @Test fun roundsUpPartialCells() {
        assertEquals(WidgetSpanCalculator.Spans(3, 2), calc.spansFor(421, 300))
    }

    @Test fun smallOvershootStaysWithinTolerance() {
        // 0.04 of a cell over two cells: rounding noise, not a request for a third cell.
        assertEquals(2, calc.spansFor(408, 100).spanX)
    }

    @Test fun targetCellsWin() {
        assertEquals(WidgetSpanCalculator.Spans(4, 2), calc.spansFor(100, 100, targetCellWidth = 4, targetCellHeight = 2))
    }

    @Test fun clampsToGrid() {
        assertEquals(WidgetSpanCalculator.Spans(5, 6), calc.spansFor(5000, 5000))
        assertEquals(WidgetSpanCalculator.Spans(5, 6), calc.spansFor(1, 1, targetCellWidth = 9, targetCellHeight = 9))
    }

    @Test fun zeroSizesGiveOneCell() {
        assertEquals(WidgetSpanCalculator.Spans(1, 1), calc.spansFor(0, 0))
    }

    @Test fun minSpansNeverExceedFull() {
        val full = WidgetSpanCalculator.Spans(3, 2)
        assertEquals(WidgetSpanCalculator.Spans(2, 1), calc.minSpansFor(390, 240, full))
        assertEquals(full, calc.minSpansFor(0, 0, full))
        assertEquals(full, calc.minSpansFor(2000, 2000, full))
    }
}
