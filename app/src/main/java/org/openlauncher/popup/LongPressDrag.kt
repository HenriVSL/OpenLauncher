package org.openlauncher.popup

import android.annotation.SuppressLint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Touch handling for items in launcher-owned panels (folder windows, the per-app widget sheet):
 * tap → [onClick]; hold → [onLongPress] (typically a popup); hold and move past slop →
 * [onDragStart] with raw screen coordinates, after which the drag controller owns the gesture
 * (it keeps receiving the stream through Launcher.touchInterceptor).
 */
class LongPressDrag(
    private val onClick: (View) -> Unit,
    private val onLongPress: ((View) -> Unit)?,
    private val onDragStart: (View, Float, Float) -> Unit,
) : View.OnTouchListener {
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private var dragging = false
    private var target: View? = null
    private val longPress = Runnable {
        val v = target ?: return@Runnable
        longPressed = true
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        v.isPressed = false
        // From here on moves belong to us (drag), not to a scrolling parent.
        v.parent?.requestDisallowInterceptTouchEvent(true)
        onLongPress?.invoke(v)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, ev: MotionEvent): Boolean {
        val slop = ViewConfiguration.get(v.context).scaledTouchSlop
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                target = v
                downX = ev.rawX; downY = ev.rawY
                longPressed = false; dragging = false
                v.isPressed = true
                v.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val moved = hypot(ev.rawX - downX, ev.rawY - downY) > slop
                if (!longPressed && moved) {
                    // Plain swipe: let the parent (pager/scroll) take it.
                    v.removeCallbacks(longPress)
                    v.isPressed = false
                    return false
                }
                if (longPressed && !dragging && moved) {
                    dragging = true
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    onDragStart(v, ev.rawX, ev.rawY)
                }
            }
            MotionEvent.ACTION_UP -> {
                v.removeCallbacks(longPress)
                v.isPressed = false
                if (!longPressed && !dragging) onClick(v)
            }
            MotionEvent.ACTION_CANCEL -> {
                v.removeCallbacks(longPress)
                v.isPressed = false
            }
        }
        return true
    }
}
