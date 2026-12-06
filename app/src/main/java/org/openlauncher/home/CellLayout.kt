package org.openlauncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import org.openlauncher.ui.IconView
import kotlin.math.min

/**
 * One grid page (desktop page or dock page). Children carry [LayoutParams] with a [GridRect] in
 * half-cell units. Icons are centred in their cell and shrunk to fit; widgets fill their span.
 * Also draws the drop preview outline and, in edit mode, the page card background.
 */
class CellLayout(context: Context, columns: Int, rows: Int) : ViewGroup(context) {

    class LayoutParams(var rect: GridRect, var isIcon: Boolean, var iconPercent: Int = 100) :
        ViewGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)

    private val dp = resources.displayMetrics.density

    var columns: Int = columns
        set(value) { field = value; requestLayout() }
    var rows: Int = rows
        set(value) { field = value; requestLayout() }

    /** Whether icon labels fit is computed with a label line. */
    var labelsShown = true

    val cellWidth: Float get() = (width - paddingLeft - paddingRight).toFloat() / columns
    val cellHeight: Float get() = (height - paddingTop - paddingBottom).toFloat() / rows

    private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
        color = 0xCCFFFFFF.toInt()
    }
    private val previewFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
    private val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = 0x66FFFFFF
    }
    private var preview: GridRect? = null
    private var previewIsFolder = false
    private val tmpRect = RectF()

    /** Edit mode page card. */
    var cardMode = false
        set(value) { field = value; invalidate() }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
    }

    fun setDropPreview(rect: GridRect?, folder: Boolean = false) {
        if (rect == preview && folder == previewIsFolder) return
        preview = rect
        previewIsFolder = folder
        invalidate()
    }

    /** Pixel bounds (in this view) of a grid rect. */
    fun boundsOf(r: GridRect, out: Rect = Rect()): Rect {
        val uw = cellWidth / 2f
        val uh = cellHeight / 2f
        out.set(
            (paddingLeft + r.ux * uw).toInt(), (paddingTop + r.uy * uh).toInt(),
            (paddingLeft + (r.ux + r.uw) * uw).toInt(), (paddingTop + (r.uy + r.uh) * uh).toInt(),
        )
        return out
    }

    /** Local point -> fractional unit coordinates. */
    fun unitX(x: Float) = (x - paddingLeft) / (cellWidth / 2f)
    fun unitY(y: Float) = (y - paddingTop) / (cellHeight / 2f)

    /** Largest icon size (px) that fits a cell, label included when shown. */
    fun maxIconPx(): Int {
        if (width == 0) return Int.MAX_VALUE
        val label = if (labelsShown) (20 * dp).toInt() else 0
        return min(cellWidth - 4 * dp, cellHeight - label - 4 * dp).toInt().coerceAtLeast((16 * dp).toInt())
    }

    /** Applies [LayoutParams.iconPercent] capped to what fits the current cell size. */
    fun fitIcon(v: View) {
        val iv = v as? IconView ?: return
        val lp = v.layoutParams as? LayoutParams ?: return
        val maxPx = maxIconPx()
        val wanted = iv.baseIconSizePx * lp.iconPercent / 100
        val pct = if (wanted > maxPx) maxPx * 100 / iv.baseIconSizePx else lp.iconPercent
        if (iv.iconScalePercent != pct) iv.iconScalePercent = pct
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Re-fitting changes icon drawables, which must not happen inside a measure pass.
        post { for (i in 0 until childCount) fitIcon(getChildAt(i)) }
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        if (width > 0) fitIcon(child)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight).toFloat() / columns
        val ch = (h - paddingTop - paddingBottom).toFloat() / rows
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as LayoutParams
            val sw = (cw * lp.rect.spanX).toInt().coerceAtLeast(0)
            val sh = (ch * lp.rect.spanY).toInt().coerceAtLeast(0)
            if (lp.isIcon) {
                c.measure(MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(sh, MeasureSpec.AT_MOST))
            } else {
                c.measure(MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(sh, MeasureSpec.EXACTLY))
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val box = Rect()
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as LayoutParams
            boundsOf(lp.rect, box)
            if (lp.isIcon) {
                val iv = c as? IconView
                // Centre the icon itself when the label is hidden, else the icon+label block.
                val top = if (iv != null && !iv.showLabel) {
                    box.top + (box.height() - iv.iconSizePx) / 2 - iv.paddingTop
                } else {
                    box.top + (box.height() - c.measuredHeight) / 2
                }
                c.layout(box.left, top, box.left + c.measuredWidth, top + c.measuredHeight)
            } else {
                c.layout(box.left, box.top, box.left + c.measuredWidth, box.top + c.measuredHeight)
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (cardMode) {
            tmpRect.set(0f, 0f, width.toFloat(), height.toFloat())
            val r = 20 * dp
            canvas.drawRoundRect(tmpRect, r, r, cardPaint)
            canvas.drawRoundRect(tmpRect, r, r, cardStroke)
        }
        preview?.let { p ->
            val b = boundsOf(p)
            tmpRect.set(b)
            tmpRect.inset(4 * dp, 4 * dp)
            val r = if (previewIsFolder) min(tmpRect.width(), tmpRect.height()) / 2 else 12 * dp
            if (previewIsFolder) {
                val s = min(tmpRect.width(), tmpRect.height())
                tmpRect.set(tmpRect.centerX() - s / 2, tmpRect.centerY() - s / 2, tmpRect.centerX() + s / 2, tmpRect.centerY() + s / 2)
            }
            canvas.drawRoundRect(tmpRect, r, r, previewFill)
            canvas.drawRoundRect(tmpRect, r, r, previewPaint)
        }
        super.dispatchDraw(canvas)
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is LayoutParams
    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = LayoutParams(GridRect(0, 0, 1, 1), true)
    override fun shouldDelayChildPressedState() = false
}
