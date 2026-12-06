package org.openlauncher.home

import android.content.Context
import android.graphics.Outline
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Hosts a widget view on the desktop: clips it to the widget corner radius and detects
 * long-press itself, because hosted widget views consume their own touches.
 */
class WidgetFrame(context: Context, radiusDp: Int) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    var onDown: ((MotionEvent) -> Unit)? = null

    private val longPress = Runnable {
        longPressed = true
        // Cancels the hosted view's own handling of this touch.
        performLongClick()
    }

    init {
        val r = radiusDp * resources.displayMetrics.density
        if (r > 0f) {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
            }
            clipToOutline = true
        }
        isLongClickable = true
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onDown?.invoke(ev)
                downX = ev.x; downY = ev.y
                longPressed = false
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(longPress)
        }
        return longPressed
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        // Reached when no hosted child took the touch, or after a long-press stole the stream.
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Intercept already saw this DOWN and armed the long-press.
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }
}
