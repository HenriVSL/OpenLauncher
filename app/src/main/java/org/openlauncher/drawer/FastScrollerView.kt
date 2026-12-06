package org.openlauncher.drawer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.openlauncher.R

/**
 * Fast scrollbar on the drawer's trailing edge: a thumb that follows the list and can be dragged,
 * with a letter bubble that jumps between alphabetical sections. Only the [stripWidth] at the
 * edge takes touches; the rest of the view is room for the bubble.
 */
@SuppressLint("ViewConstructor")
class FastScrollerView(context: Context, private val recycler: RecyclerView) : View(context) {
    private val dp = resources.displayMetrics.density
    val stripWidth = (24 * dp).toInt()
    private val thumbW = 4 * dp
    private val thumbWActive = 8 * dp
    private val thumbH = 48 * dp
    private val bubbleR = 30 * dp

    var index: SectionIndex = SectionIndex.EMPTY
        set(value) { field = value; invalidate() }

    /** Called with true while the user drags the thumb (to hide the keyboard etc.). */
    var onDragStateChanged: ((Boolean) -> Unit)? = null

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 26 * dp
        isFakeBoldText = true
    }
    private val rect = RectF()

    private var dragging = false
    private var touchY = 0f
    private var currentSection: SectionIndex.Section? = null

    init {
        contentDescription = context.getString(R.string.drawer_fast_scroller)
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) { if (!dragging) invalidate() }
        })
    }

    fun setColors(accent: Int, onAccent: Int, idleThumb: Int) {
        bubblePaint.color = accent
        textPaint.color = onAccent
        thumbPaint.color = idleThumb
        activeThumb = accent
        idleThumbColor = idleThumb
        invalidate()
    }

    private var activeThumb = 0
    private var idleThumbColor = 0

    private val trackTop get() = paddingTop.toFloat()
    private val trackBottom get() = (height - paddingBottom).toFloat()

    private fun canScroll(): Boolean =
        !index.isEmpty && recycler.computeVerticalScrollRange() > recycler.computeVerticalScrollExtent() + 1

    private fun thumbTop(): Float {
        val span = (trackBottom - trackTop - thumbH).coerceAtLeast(0f)
        if (dragging) return (touchY - thumbH / 2).coerceIn(trackTop, trackTop + span)
        val range = recycler.computeVerticalScrollRange() - recycler.computeVerticalScrollExtent()
        val f = if (range > 0) recycler.computeVerticalScrollOffset().toFloat() / range else 0f
        return trackTop + span * f.coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        if (!canScroll()) return
        val top = thumbTop()
        val w = if (dragging) thumbWActive else thumbW
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val stripCenter = if (rtl) stripWidth / 2f else width - paddingRight - stripWidth / 2f
        rect.set(stripCenter - w / 2, top, stripCenter + w / 2, top + thumbH)
        thumbPaint.color = if (dragging) activeThumb else idleThumbColor
        canvas.drawRoundRect(rect, w / 2, w / 2, thumbPaint)

        val label = currentSection?.label
        if (dragging && label != null) {
            val cx = if (rtl) stripWidth + bubbleR + 8 * dp else width - paddingRight - stripWidth - bubbleR - 8 * dp
            val cy = (top + thumbH / 2).coerceIn(trackTop + bubbleR, trackBottom - bubbleR)
            canvas.drawCircle(cx, cy, bubbleR, bubblePaint)
            val fm = textPaint.fontMetrics
            canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val inStrip = if (layoutDirection == LAYOUT_DIRECTION_RTL) e.x <= stripWidth else e.x >= width - paddingRight - stripWidth
                if (!inStrip || !canScroll()) return false
                parent.requestDisallowInterceptTouchEvent(true)
                dragging = true
                recycler.stopScroll()
                onDragStateChanged?.invoke(true)
                moveTo(e.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) { moveTo(e.y); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                currentSection = null
                onDragStateChanged?.invoke(false)
                invalidate()
                return true
            }
        }
        return dragging
    }

    private fun moveTo(y: Float) {
        touchY = y
        val f = ((y - trackTop) / (trackBottom - trackTop).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val s = index.sectionForFraction(f)
        val lm = recycler.layoutManager as? LinearLayoutManager
        if (s != null && s != currentSection) {
            if (currentSection != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            currentSection = s
            // The first section also reveals the rows above the alphabetical list.
            val target = if (s == index.sections.first()) 0 else s.start
            lm?.scrollToPositionWithOffset(target, 0)
        }
        invalidate()
    }

    companion object {
        fun idleColor(text: Int) = ColorUtils.setAlphaComponent(text, 0x55)
    }
}
