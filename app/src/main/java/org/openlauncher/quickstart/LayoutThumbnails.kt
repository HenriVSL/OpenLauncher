package org.openlauncher.quickstart

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.openlauncher.R
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.quickstart.importer.GridSize
import org.openlauncher.settings.backup.BackupItem
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.themeColor
import kotlin.math.min

/** Miniature pages and dock for the import preview. */
object LayoutThumbnails {

    class Cell(val x: Int, val y: Int, val icon: Drawable?, val folder: Boolean)

    /**
     * A strip of page thumbnails followed by the dock. [icons] maps item ids to loaded icons
     * (folders map to their first app's icon).
     */
    fun build(ctx: Context, items: List<BackupItem>, grid: GridSize, dockSlots: Int, icons: Map<Long, Drawable?>): View {
        val strip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ctx.dp(16), ctx.dp(4), ctx.dp(16), ctx.dp(4))
        }
        fun cell(i: BackupItem) = Cell(i.cellX, i.cellY, icons[i.id], i.type == ItemType.FOLDER)
        val desktop = items.filter { it.container == Container.DESKTOP }
        val pages = desktop.map { it.screen }.distinct().sorted()
        pages.forEachIndexed { n, p ->
            val cells = desktop.filter { it.screen == p }.map(::cell)
            strip.addView(labelled(ctx, PageThumb(ctx, grid.columns, grid.rows, cells), ctx.getString(R.string.quickstart_preview_page, n + 1)))
        }
        val dock = items.filter { it.container == Container.DOCK && it.screen == 0 }
        if (dock.isNotEmpty()) {
            val cells = dock.map { Cell(it.cellX, 0, icons[it.id], it.type == ItemType.FOLDER) }
            strip.addView(labelled(ctx, PageThumb(ctx, dockSlots, 1, cells), ctx.getString(R.string.quickstart_preview_dock)))
        }
        return HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }
    }

    private fun labelled(ctx: Context, thumb: View, label: String) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, ctx.dp(12), 0)
        // WRAP_CONTENT, not the vertical default MATCH_PARENT: that squeezed each thumbnail to the
        // width of its label and clipped the icons beyond it.
        addView(thumb, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(TextView(ctx).apply {
            text = label
            appearance(com.google.android.material.R.attr.textAppearanceLabelMedium)
            setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
            setPadding(0, ctx.dp(4), 0, 0)
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    /** One page (or the dock) drawn as a rounded panel with icons at their cells. */
    private class PageThumb(ctx: Context, private val cols: Int, private val rows: Int, cells: List<Cell>) : View(ctx) {
        private val cells = cells.map { Cell(it.x, it.y, it.icon?.copy(), it.folder) }
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest) }
        private val folderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.themeColor(com.google.android.material.R.attr.colorSecondaryContainer) }
        private val cellW = ctx.dp(if (rows == 1) 24 else 18)
        private val cellH = if (rows == 1) cellW else (cellW * 1.25f).toInt()
        private val pad = ctx.dp(6)
        private val rect = RectF()

        init {
            contentDescription = ctx.resources.getQuantityString(R.plurals.quickstart_preview_items, cells.size, cells.size)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(cols * cellW + 2 * pad, rows * cellH + 2 * pad)
        }

        override fun onDraw(canvas: Canvas) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            val r = pad * 1.5f
            canvas.drawRoundRect(rect, r, r, bg)
            val size = (min(cellW, cellH) * 0.8f).toInt()
            for (c in cells) {
                if (c.x !in 0 until cols || c.y !in 0 until rows) continue
                val cx = pad + c.x * cellW + cellW / 2
                val cy = pad + c.y * cellH + cellH / 2
                if (c.folder) {
                    canvas.drawCircle(cx.toFloat(), cy.toFloat(), size / 2f, folderPaint)
                    c.icon?.let { it.setBounds(cx - size / 4, cy - size / 4, cx + size / 4, cy + size / 4); it.draw(canvas) }
                } else {
                    c.icon?.let { it.setBounds(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2); it.draw(canvas) }
                }
            }
        }
    }
}
