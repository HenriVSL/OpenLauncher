package org.openlauncher.drawer

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Root of the drawer layer. Blocks touches from reaching the home screen while open and turns
 * vertical drags into two gestures: dragging down while the list is at the top (finger-tracking
 * close) and dragging up while the list is at the bottom (pull to search).
 */
class DrawerRootView(context: Context) : FrameLayout(context) {

    interface Listener {
        fun isGestureEnabled(): Boolean
        /** True when the list can still scroll towards its top (content above). */
        fun canScrollUp(): Boolean
        fun canScrollDown(): Boolean
        fun pullToSearchEnabled(): Boolean
        fun onCloseDragStart()
        fun onCloseDrag(distance: Float)
        fun onCloseDragEnd(distance: Float, velocityY: Float)
        fun onPull(distance: Float)
        fun onPullEnd(distance: Float, velocityY: Float)
    }

    var listener: Listener? = null

    private enum class Mode { NONE, CLOSE, PULL }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var startY = 0f
    private var mode = Mode.NONE

    init {
        isClickable = true // swallow taps on empty drawer space
        isLongClickable = false // long-pressing empty drawer space does nothing
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(ev)
            MotionEvent.ACTION_MOVE -> { track(ev); if (mode == Mode.NONE) maybeStart(ev) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (mode == Mode.NONE) reset()
        }
        return mode != Mode.NONE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { begin(ev); return true }
            MotionEvent.ACTION_MOVE -> {
                track(ev)
                if (mode == Mode.NONE) maybeStart(ev)
                when (mode) {
                    Mode.CLOSE -> listener?.onCloseDrag((ev.y - startY).coerceAtLeast(0f))
                    Mode.PULL -> listener?.onPull((startY - ev.y).coerceAtLeast(0f))
                    Mode.NONE -> Unit
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                track(ev)
                val vy = if (ev.actionMasked == MotionEvent.ACTION_UP) {
                    tracker?.computeCurrentVelocity(1000, maxFling); tracker?.yVelocity ?: 0f
                } else 0f
                when (mode) {
                    Mode.CLOSE -> listener?.onCloseDragEnd((ev.y - startY).coerceAtLeast(0f), vy)
                    Mode.PULL -> listener?.onPullEnd((startY - ev.y).coerceAtLeast(0f), vy)
                    Mode.NONE -> Unit
                }
                reset()
            }
        }
        return true
    }

    private fun begin(ev: MotionEvent) {
        reset()
        downX = ev.x
        downY = ev.y
        tracker = VelocityTracker.obtain()
        track(ev)
    }

    private fun track(ev: MotionEvent) { tracker?.addMovement(ev) }

    private fun maybeStart(ev: MotionEvent) {
        val l = listener ?: return
        if (!l.isGestureEnabled()) return
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (abs(dy) <= slop || abs(dy) <= abs(dx) * 1.2f) return
        if (dy > 0 && !l.canScrollUp()) {
            mode = Mode.CLOSE
            startY = ev.y
            parent?.requestDisallowInterceptTouchEvent(true)
            l.onCloseDragStart()
        } else if (dy < 0 && l.pullToSearchEnabled() && !l.canScrollDown()) {
            mode = Mode.PULL
            startY = ev.y
            parent?.requestDisallowInterceptTouchEvent(true)
        }
    }

    private fun reset() {
        mode = Mode.NONE
        tracker?.recycle()
        tracker = null
    }
}
