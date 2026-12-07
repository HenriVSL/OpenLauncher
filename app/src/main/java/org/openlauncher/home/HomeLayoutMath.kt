package org.openlauncher.home

/** Pure sizing rules for the home layout (padding AUTO, dock alignment). Unit tested. */
object HomeLayoutMath {

    /**
     * AUTO desktop padding in px for a [w]×[h] workspace of [columns]×[rows]. Cells much wider
     * than tall (landscape) get side padding until they are at most 1.3× as wide as tall; cells
     * much taller than wide get top/bottom padding until at most 1.4× as tall as wide. Capped so
     * the grid keeps most of the space; never below a small base margin.
     */
    fun autoPadding(horizontal: Boolean, w: Float, h: Float, columns: Int, rows: Int, density: Float): Float {
        val cellW = w / columns.coerceAtLeast(1)
        val cellH = h / rows.coerceAtLeast(1)
        val base = (if (horizontal) 12 else 8) * density
        val extra = if (horizontal) (w - columns * cellH * 1.3f) / 2f else (h - rows * cellW * 1.4f) / 2f
        val cap = if (horizontal) w * 0.15f else h * 0.12f
        return maxOf(base, minOf(extra, cap))
    }

    /**
     * AUTO dock side padding: with fewer dock icons than desktop columns the dock slots get the
     * desktop cell width (centred), so dock icons sit in the same rhythm as the grid above.
     */
    fun dockSidePadding(w: Float, desktopPad: Float, columns: Int, dockIcons: Int): Float {
        if (dockIcons >= columns) return desktopPad
        val cellW = (w - 2f * desktopPad) / columns
        return maxOf(desktopPad, (w - dockIcons * cellW) / 2f)
    }
}
