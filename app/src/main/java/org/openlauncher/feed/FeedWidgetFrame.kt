package org.openlauncher.feed

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * One widget on the feed page. Besides hosting the widget view it handles, from the raw touch
 * stream (hosted widgets consume their own touches):
 *  - long-press → [Callbacks.onLongPress] (the popup); moving on after that drags the widget to
 *    reorder it ([Callbacks.onReorderStart] / move / end);
 *  - nested scrolling: when the touch starts on something that scrolls vertically (a list or
 *    agenda widget), the page is kept from intercepting until that list reaches its end in the
 *    direction of the finger, so the list scrolls first and then hands over to the page;
 *  - resize mode ([resizing]): a frame with a bottom handle; dragging the handle changes the height.
 */
@SuppressLint("ViewConstructor")
class FeedWidgetFrame(
    context: Context,
    val itemId: Long,
    private val callbacks: Callbacks,
    private val accent: Int,
    radiusDp: Int,
) : FrameLayout(context) {

    interface Callbacks {
        fun onLongPress(frame: FeedWidgetFrame)
        fun onReorderStart(frame: FeedWidgetFrame, rawY: Float)
        fun onReorderMove(rawY: Float)
        fun onReorderEnd()
        /** Height changed by the resize handle; [done] on release. */
        fun onResize(frame: FeedWidgetFrame, heightPx: Int, done: Boolean)
        /** A touch on the frame outside the handle while resizing. */
        fun onResizeEnd()
    }

    /** Identifies the hosted view; a changed key means the view must be recreated. */
    var viewKey: Any? = null

    var resizing = false
        set(value) {
            field = value
            invalidate()
        }

    private val dp = resources.displayMetrics.density
    private val radiusPx = radiusDp * dp
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var longPressed = false
    private var reordering = false
    private var scrollTarget: View? = null

    // Resize handle state.
    private var handleDrag = false
    private var startHeight = 0

    private val longPress = Runnable {
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // The widget's own handling of this touch (a press, a list scroll) ends here.
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        parent?.requestDisallowInterceptTouchEvent(true)
        callbacks.onLongPress(this)
    }

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = accent }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val rect = RectF()

    init {
        setWillNotDraw(false)
        // Clip here: Android 12+ AppWidgetHostView resets its own outline for many widgets.
        val r = radiusPx
        if (r > 0f) {
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
            }
            clipToOutline = true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (resizing) return resizeTouch(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX; downRawY = ev.rawY; lastRawY = ev.rawY
                longPressed = false
                reordering = false
                scrollTarget = verticalScrollerAt(this, ev.x, ev.y)
                if (scrollTarget != null) parent?.requestDisallowInterceptTouchEvent(true)
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (reordering) {
                    callbacks.onReorderMove(ev.rawY)
                    return true
                }
                val moved = hypot(ev.rawX - downRawX, ev.rawY - downRawY) > slop
                if (longPressed) {
                    if (moved) {
                        reordering = true
                        callbacks.onReorderStart(this, ev.rawY)
                    }
                    return true
                }
                if (moved) removeCallbacks(longPress)
                scrollTarget?.let { t ->
                    val dy = ev.rawY - lastRawY
                    if (dy != 0f) {
                        // Finger up (dy < 0) scrolls the list towards its end (+1).
                        val canScroll = t.isAttachedToWindow && t.canScrollVertically(if (dy < 0) 1 else -1)
                        parent?.requestDisallowInterceptTouchEvent(canScroll)
                    }
                }
                lastRawY = ev.rawY
            }
            MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                scrollTarget = null
                val wasReordering = reordering
                reordering = false
                if (wasReordering) callbacks.onReorderEnd()
                if (longPressed) {
                    longPressed = false
                    return true
                }
            }
        }
        if (longPressed) return true
        return super.dispatchTouchEvent(ev)
    }

    private fun resizeTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handleDrag = ev.y >= height - HANDLE_ZONE_DP * dp
                if (!handleDrag) {
                    callbacks.onResizeEnd()
                    return true
                }
                downRawY = ev.rawY
                startHeight = height
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (handleDrag) {
                callbacks.onResize(this, (startHeight + ev.rawY - downRawY).toInt(), false)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (handleDrag) {
                handleDrag = false
                callbacks.onResize(this, height, true)
            }
        }
        return true
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!resizing) return
        val inset = framePaint.strokeWidth / 2
        rect.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, framePaint)
        // A pill handle centred on the bottom edge, inside the frame so nothing clips it.
        val w = 48 * dp
        val h = 6 * dp
        val cy = height - 10 * dp
        rect.set(width / 2f - w / 2, cy - h / 2, width / 2f + w / 2, cy + h / 2)
        canvas.drawRoundRect(rect, h / 2, h / 2, handlePaint)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    companion object {
        /** Bottom strip (dp) that grabs the resize handle. */
        const val HANDLE_ZONE_DP = 40

        /** The deepest visible view under ([x], [y]) (in [v]'s coordinates) that can scroll vertically. */
        fun verticalScrollerAt(v: View, x: Float, y: Float): View? {
            var found: View? = null
            if (v is ViewGroup) {
                for (i in v.childCount - 1 downTo 0) {
                    val c = v.getChildAt(i)
                    if (c.visibility != VISIBLE) continue
                    val cx = x + v.scrollX - c.left
                    val cy = y + v.scrollY - c.top
                    if (cx < 0 || cy < 0 || cx >= c.width || cy >= c.height) continue
                    found = verticalScrollerAt(c, cx - c.translationX, cy - c.translationY)
                    if (found != null) break
                }
            }
            if (found == null && v !is FeedWidgetFrame && (v.canScrollVertically(1) || v.canScrollVertically(-1))) found = v
            return found
        }
    }
}
