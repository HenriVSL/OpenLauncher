package org.openlauncher.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import org.openlauncher.home.ResizeMath.Edge
import kotlin.math.abs

/**
 * Full-screen overlay drawing a resize frame with a handle on each side around a widget.
 * Dragging a handle resizes in whole cells, or half-cell steps with subgrid (see [ResizeMath]);
 * touching anywhere else ends.
 */
@SuppressLint("ViewConstructor")
class ResizeFrame(
    context: Context,
    private val cell: CellLayout,
    private val occ: GridOccupancy,
    private val selfId: Long,
    start: GridRect,
    private val allowOverlap: Boolean,
    /** Subgrid positioning: edges snap to half cells (spans stay whole cells). */
    private val subgrid: Boolean,
    private val onChange: (GridRect) -> Unit,
    private val onDone: () -> Unit,
) : View(context) {

    private val dp = resources.displayMetrics.density
    private var rect = start
    private var dragStart = start
    private var edge: Edge? = null
    private var downX = 0f
    private var downY = 0f

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = 0xFFFFFFFF.toInt()
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val handleRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = 0x55000000
    }

    /** Frame bounds in this view's coordinates. */
    private fun frameBounds(): RectF {
        val b = cell.boundsOf(rect, Rect())
        val cl = IntArray(2).also { cell.getLocationOnScreen(it) }
        val me = IntArray(2).also { getLocationOnScreen(it) }
        val sx = cell.scaleX
        return RectF(
            cl[0] - me[0] + b.left * sx, cl[1] - me[1] + b.top * sx,
            cl[0] - me[0] + b.right * sx, cl[1] - me[1] + b.bottom * sx,
        )
    }

    private fun handles(f: RectF) = mapOf(
        Edge.LEFT to (f.left to f.centerY()),
        Edge.RIGHT to (f.right to f.centerY()),
        Edge.TOP to (f.centerX() to f.top),
        Edge.BOTTOM to (f.centerX() to f.bottom),
    )

    override fun onDraw(canvas: Canvas) {
        val f = frameBounds()
        canvas.drawRoundRect(f, 8 * dp, 8 * dp, framePaint)
        for ((_, p) in handles(f)) {
            canvas.drawCircle(p.first, p.second, 8 * dp, handlePaint)
            canvas.drawCircle(p.first, p.second, 8 * dp, handleRing)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val f = frameBounds()
                val touch = 28 * dp
                edge = handles(f).entries.firstOrNull { (_, p) -> abs(ev.x - p.first) < touch && abs(ev.y - p.second) < touch }?.key
                if (edge == null) { onDone(); return true }
                downX = ev.x; downY = ev.y
                dragStart = rect
            }
            MotionEvent.ACTION_MOVE -> {
                val e = edge ?: return true
                val cw = cell.cellWidth * cell.scaleX
                val ch = cell.cellHeight * cell.scaleY
                val delta = when (e) {
                    Edge.LEFT, Edge.RIGHT -> (ev.x - downX) / cw
                    Edge.TOP, Edge.BOTTOM -> (ev.y - downY) / ch
                }
                val r = ResizeMath.resize(occ, dragStart, e, delta, selfId, allowOverlap, subgrid = subgrid)
                if (r != rect) {
                    rect = r
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (edge != null && rect != dragStart) onChange(rect)
                edge = null
            }
        }
        return true
    }
}
