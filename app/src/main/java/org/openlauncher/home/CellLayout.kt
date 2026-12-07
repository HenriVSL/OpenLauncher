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

    /**
     * Lays the grid out transposed: the dock as a vertical column in landscape. Rects keep their
     * logical coordinates (dock slot = ux); only drawing and hit testing swap the axes.
     */
    var vertical = false
        set(value) { if (field != value) { field = value; requestLayout() } }

    private val shownColumns: Int get() = if (vertical) rows else columns
    private val shownRows: Int get() = if (vertical) columns else rows

    val cellWidth: Float get() = (width - paddingLeft - paddingRight).toFloat() / shownColumns
    val cellHeight: Float get() = (height - paddingTop - paddingBottom).toFloat() / shownRows

    private fun shown(r: GridRect) = if (vertical) GridRect(r.uy, r.ux, r.spanY, r.spanX) else r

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
    fun boundsOf(logical: GridRect, out: Rect = Rect()): Rect {
        val r = shown(logical)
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

    /** Unit coordinate along a single-row grid's slots (the dock), whichever way it is shown. */
    fun slotUnit(x: Float, y: Float) = if (vertical) unitY(y) else unitX(x)

    /** Largest icon size (px) that fits a cell, label included when shown. */
    fun maxIconPx(withLabel: Boolean = labelsShown): Int {
        if (width == 0) return Int.MAX_VALUE
        val label = if (withLabel) (20 * dp).toInt() else 0
        return min(cellWidth - 4 * dp, cellHeight - label - 4 * dp).toInt().coerceAtLeast((16 * dp).toInt())
    }

    /**
     * Extra upper bound on icon size (px). The dock sets it to the desktop's fitted icon size when
     * it matches the desktop size, so landscape's short desktop cells don't leave the dock larger.
     */
    var iconCapPx: Int = Int.MAX_VALUE
        set(value) {
            if (field == value) return
            field = value
            if (width > 0) post { for (i in 0 until childCount) fitIcon(getChildAt(i)) }
        }

    /** The size [fitIcon] gives an icon of [wantedPx] here, with the label when [label]. */
    fun fittedIconPx(wantedPx: Int, label: Boolean): Int {
        if (width == 0) return wantedPx
        val keepLabel = label && !(maxIconPx(true) < wantedPx * 0.75f && maxIconPx(false) > maxIconPx(true))
        return min(wantedPx, min(maxIconPx(keepLabel), iconCapPx))
    }

    /** Icons whose label this page hid because the cells are too short (landscape). */
    private val labelHidden = HashSet<View>()

    /**
     * Applies [LayoutParams.iconPercent] capped to what fits the current cell size. When short
     * cells (a phone in landscape) would shrink an icon below three quarters of its size just to
     * keep the label, the label goes instead (as Launcher3 does), and comes back when room returns.
     */
    fun fitIcon(v: View) {
        val iv = v as? IconView ?: return
        val lp = v.layoutParams as? LayoutParams ?: return
        val wanted = iv.baseIconSizePx * lp.iconPercent / 100
        val wantsLabel = iv.showLabel || v in labelHidden
        if (wantsLabel && width > 0) {
            val hide = maxIconPx(true) < wanted * 0.75f && maxIconPx(false) > maxIconPx(true)
            if (hide && iv.showLabel) { iv.showLabel = false; labelHidden += v }
            else if (!hide && v in labelHidden) { iv.showLabel = true; labelHidden -= v }
        }
        val maxPx = min(maxIconPx(iv.showLabel), iconCapPx)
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
        // Someone re-showed a label this page hid (a folder icon rebinding itself): hide it again.
        for (v in labelHidden) if ((v as? IconView)?.showLabel == true) post { fitIcon(v) }
        val cw = (w - paddingLeft - paddingRight).toFloat() / shownColumns
        val ch = (h - paddingTop - paddingBottom).toFloat() / shownRows
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as LayoutParams
            val r = shown(lp.rect)
            val sw = (cw * r.spanX).toInt().coerceAtLeast(0)
            val sh = (ch * r.spanY).toInt().coerceAtLeast(0)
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
        settleHolds()
    }

    // ---- Reorder preview: items pushed aside while dragging ----

    /** Where shifted children are drawn (logical rects); they keep their own layout until committed. */
    private val shifts = HashMap<View, GridRect>()
    private var shiftAnim: android.animation.ValueAnimator? = null
    private val tmpA = Rect()
    private val tmpB = Rect()

    private fun offsetFor(v: View, target: GridRect?): Pair<Float, Float> {
        val lp = v.layoutParams as? LayoutParams ?: return 0f to 0f
        if (target == null || target == lp.rect) return 0f to 0f
        boundsOf(lp.rect, tmpA)
        boundsOf(target, tmpB)
        return (tmpB.left - tmpA.left).toFloat() to (tmpB.top - tmpA.top).toFloat()
    }

    /**
     * Shows children at other rects (pushed aside by a drag) by translating them; every child not
     * in [targets] returns to its own place. Animated unless [animate] is false.
     */
    fun previewShifts(targets: Map<View, GridRect>, animate: Boolean) {
        shiftAnim?.cancel()
        val affected = (shifts.keys + targets.keys).filter { it.parent === this }
        shifts.clear()
        shifts.putAll(targets)
        affected.forEach { it.animate().cancel() }
        val from = affected.associateWith { it.translationX to it.translationY }
        val to = affected.associateWith { offsetFor(it, targets[it]) }
        if (!animate) {
            for (v in affected) { v.translationX = to.getValue(v).first; v.translationY = to.getValue(v).second }
            return
        }
        shiftAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                for (v in affected) {
                    val (fx, fy) = from.getValue(v)
                    val (tx, ty) = to.getValue(v)
                    v.translationX = fx + (tx - fx) * f
                    v.translationY = fy + (ty - fy) * f
                }
            }
            start()
        }
    }

    /**
     * Children moved by a committed drop: where they were drawn just before and the rect they had.
     * When the layout gives them a new rect they slide from that old spot instead of jumping.
     */
    private class Hold(val x: Float, val y: Float, val rect: GridRect)
    private val holds = HashMap<View, Hold>()
    private var holdsAnimate = true
    private val releaseHolds = Runnable {
        for (v in holds.keys) slideHome(v, holdsAnimate)
        holds.clear()
    }

    /**
     * Call right before the layout of [views] changes (a drop committing a reorder): each keeps its
     * current on-screen spot (including any push-aside shift) until relaid out, then slides into
     * its new cell. Pending shifts of other children are dropped.
     */
    fun holdForRelayout(views: Collection<View>, animate: Boolean) {
        shiftAnim?.cancel()
        shiftAnim = null
        val held = views.filter { it.parent === this }.toSet()
        for (v in shifts.keys) if (v !in held) slideHome(v, animate)
        shifts.clear()
        for (v in held) {
            val lp = v.layoutParams as? LayoutParams ?: continue
            holds[v] = Hold(v.left + v.translationX, v.top + v.translationY, lp.rect)
        }
        holdsAnimate = animate
        removeCallbacks(releaseHolds)
        // Safety net: if the layout never changes (failed write), let them go back.
        postDelayed(releaseHolds, 800)
    }

    private fun slideHome(v: View, animate: Boolean) {
        v.animate().cancel()
        if (animate) v.animate().translationX(0f).translationY(0f).setDuration(180).start()
        else { v.translationX = 0f; v.translationY = 0f }
    }

    private fun settleHolds() {
        if (holds.isEmpty()) return
        val it = holds.entries.iterator()
        while (it.hasNext()) {
            val (v, h) = it.next()
            if (v.parent !== this) { it.remove(); continue }
            if ((v.layoutParams as? LayoutParams)?.rect == h.rect) continue
            it.remove()
            v.animate().cancel()
            v.translationX = h.x - v.left
            v.translationY = h.y - v.top
            slideHome(v, holdsAnimate)
        }
        if (holds.isEmpty()) removeCallbacks(releaseHolds)
    }

    override fun onViewRemoved(child: View) {
        super.onViewRemoved(child)
        labelHidden.remove(child)
        val shifted = shifts.remove(child) != null
        val held = holds.remove(child) != null
        val wasMoved = shifted || held
        if (wasMoved) { child.animate().cancel(); child.translationX = 0f; child.translationY = 0f }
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
