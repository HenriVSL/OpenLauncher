package org.openlauncher.folder

import org.openlauncher.data.FolderIconLayout
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Grid size of an open folder. [visibleRows] is what one page / the viewport shows. */
data class FolderGrid(val columns: Int, val visibleRows: Int, val pages: Int, val totalRows: Int)

/** Pure sizing, ordering and preview-layout math for folders. */
object FolderMath {

    /**
     * Grid for [count] items. [fixedCols]/[fixedRows] > 0 force that size (Settings → Folders → Grid);
     * otherwise Auto picks the squarest grid that fits, capped at [maxCols] × [maxRows].
     * [paged] = horizontal paging: overflow goes to further pages; otherwise rows scroll vertically.
     */
    fun grid(count: Int, fixedCols: Int, fixedRows: Int, maxCols: Int, maxRows: Int, paged: Boolean): FolderGrid {
        val n = count.coerceAtLeast(1)
        val cols: Int
        val rows: Int
        if (fixedCols > 0 && fixedRows > 0) {
            cols = fixedCols; rows = fixedRows
        } else {
            val autoCols = when {
                fixedCols > 0 -> fixedCols
                else -> ceil(sqrt(n.toDouble())).toInt().coerceIn(1, maxCols)
            }
            cols = autoCols
            rows = if (fixedRows > 0) fixedRows else ceil(n / cols.toDouble()).toInt().coerceIn(1, maxRows)
        }
        val totalRows = ceil(n / cols.toDouble()).toInt()
        return if (paged) {
            val perPage = cols * rows
            FolderGrid(cols, rows, ceil(n / perPage.toDouble()).toInt().coerceAtLeast(1), totalRows)
        } else {
            FolderGrid(cols, minOf(rows, totalRows).coerceAtLeast(1), 1, totalRows)
        }
    }

    /** Ranks 0..n-1 in current order (by old rank, ties by id). Returns ids in new rank order. */
    fun normalize(ranked: List<Pair<Long, Int>>): List<Long> =
        ranked.sortedWith(compareBy<Pair<Long, Int>> { it.second }.thenBy { it.first }).map { it.first }

    /** Moves the element at [from] to [to] in [order]. */
    fun <T> move(order: List<T>, from: Int, to: Int): List<T> {
        if (from !in order.indices) return order
        val list = order.toMutableList()
        val x = list.removeAt(from)
        list.add(to.coerceIn(0, list.size), x)
        return list
    }

    /** Alphabetical order by [label], with [compare] (a Collator in production), ties by id. */
    fun <T> sortAlphabetical(items: List<T>, label: (T) -> String, id: (T) -> Long, compare: (String, String) -> Int): List<T> =
        items.sortedWith { a, b -> compare(label(a), label(b)).takeIf { it != 0 } ?: id(a).compareTo(id(b)) }

    /** One preview icon inside a folder icon, in a unit square: centre, side length, rotation. */
    data class Slot(val cx: Float, val cy: Float, val size: Float, val rotation: Float = 0f)

    const val MAX_PREVIEW = 4

    /**
     * Preview slots for the first [count] items, drawn in list order (last on top). Everything stays
     * inside the unit square. [squareShape]: the background is a (rounded) square, whose corners
     * hold the preview icons, so the grid can spread further out than on a circle.
     */
    fun previewSlots(layout: FolderIconLayout, count: Int, squareShape: Boolean = false): List<Slot> {
        val n = count.coerceIn(0, MAX_PREVIEW)
        if (n == 0) return emptyList()
        return when (layout) {
            FolderIconLayout.GRID -> {
                // App icon bitmaps carry their own margin, so slots are generous to stay legible.
                val s = if (squareShape) 0.44f else 0.40f
                val a = if (squareShape) 0.26f else 0.29f
                val b = 1f - a
                // As Launcher3: one or two items sit on the middle line, three form a triangle,
                // so a small folder does not leave half of its icon empty.
                when (n) {
                    1 -> listOf(Slot(0.5f, 0.5f, s * 1.25f))
                    2 -> listOf(Slot(a, 0.5f, s), Slot(b, 0.5f, s))
                    3 -> listOf(Slot(a, a, s), Slot(b, a, s), Slot(0.5f, b, s))
                    else -> listOf(Slot(a, a, s), Slot(b, a, s), Slot(a, b, s), Slot(b, b, s))
                }
            }
            FolderIconLayout.RADIAL -> {
                if (n == 1) return listOf(Slot(0.5f, 0.5f, 0.5f))
                val s = 0.32f
                val r = 0.22f
                (0 until n).map { i ->
                    val t = -PI / 2 + 2 * PI * i / n
                    Slot((0.5 + r * cos(t)).toFloat(), (0.5 + r * sin(t)).toFloat(), s)
                }
            }
            FolderIconLayout.FAN -> {
                val s = 0.44f
                val spread = if (n == 1) 0f else 30f
                (0 until n).map { i ->
                    val f = if (n == 1) 0.5f else i / (n - 1f)
                    val rot = -spread / 2 + spread * f
                    Slot(0.32f + 0.36f * f, 0.5f + 0.04f * kotlin.math.abs(f - 0.5f) * 2, s, rot)
                }
            }
            FolderIconLayout.LINE -> {
                val s = minOf(0.8f / n, 0.42f)
                val total = s * n
                val start = 0.5f - total / 2 + s / 2
                (0 until n).map { i -> Slot(start + i * s, 0.5f, s * 0.92f) }
            }
            FolderIconLayout.STACK -> {
                val s = 0.5f
                val step = 0.07f
                val m = minOf(n, 3)
                // Item 0 is in front; later items peek out up and to the left behind it.
                (0 until m).map { i ->
                    val c = 0.5f + (m - 1) * step / 2 - i * step
                    Slot(c, c, s)
                }
            }
        }
    }

    /** Draw order: [previewSlots] index list in back-to-front order. STACK draws the first item last. */
    fun drawOrder(layout: FolderIconLayout, count: Int): List<Int> {
        val n = if (layout == FolderIconLayout.STACK) minOf(count, 3) else minOf(count, MAX_PREVIEW)
        return if (layout == FolderIconLayout.STACK) (n - 1 downTo 0).toList() else (0 until n).toList()
    }
}
