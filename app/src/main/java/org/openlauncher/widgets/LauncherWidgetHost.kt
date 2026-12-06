package org.openlauncher.widgets

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Outline
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider

/** The launcher's single AppWidgetHost. All widget ids are allocated under [HOST_ID]. */
class LauncherWidgetHost(context: Context) : AppWidgetHost(context.applicationContext, HOST_ID) {

    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        LauncherWidgetHostView(context)

    companion object {
        /** Never change: the system keys every allocated widget id to this host id. */
        const val HOST_ID = 1024
    }
}

/**
 * Hosted widget view with rounded clipping, an optional "no built-in padding" mode, size
 * reporting, and long-press detection that works even though the widget's children consume touches:
 * the home package just sets an OnLongClickListener on this view.
 */
class LauncherWidgetHostView(context: Context) : AppWidgetHostView(context) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()

    var cornerRadiusPx: Float = 16 * density
        set(value) {
            field = value
            invalidateOutline()
        }

    /** When true, the default widget padding the framework applies is dropped (Padding toggle). */
    var ignoreDefaultPadding = false
        set(value) {
            field = value
            if (value) super.setPadding(0, 0, 0, 0)
        }

    private var downX = 0f
    private var downY = 0f
    private var longPressFired = false
    private val longPressRunnable = Runnable {
        if (parent != null && hasWindowFocus() && performLongClick()) {
            longPressFired = true
            // Cancel whatever the widget's child started on ACTION_DOWN.
            val now = android.os.SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            for (i in 0 until childCount) getChildAt(i).dispatchTouchEvent(cancel)
            cancel.recycle()
        }
    }

    init {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
            }
        }
        clipToOutline = true
        isLongClickable = true
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        if (ignoreDefaultPadding) super.setPadding(0, 0, 0, 0) else super.setPadding(left, top, right, bottom)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (longPressFired) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y
                longPressFired = false
                removeCallbacks(longPressRunnable)
                postDelayed(longPressRunnable, longPressTimeout)
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.abs(ev.x - downX) > touchSlop || Math.abs(ev.y - downY) > touchSlop) removeCallbacks(longPressRunnable)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPressRunnable)
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        // Reached when no child consumed the stream (or after a long press fired).
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!longPressFired) {
                    downX = ev.x; downY = ev.y
                    removeCallbacks(longPressRunnable)
                    postDelayed(longPressRunnable, longPressTimeout)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.abs(ev.x - downX) > touchSlop || Math.abs(ev.y - downY) > touchSlop) removeCallbacks(longPressRunnable)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                longPressFired = false
            }
        }
        return true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(longPressRunnable)
            longPressFired = false
        }
        return handled
    }

    override fun cancelLongPress() {
        super.cancelLongPress()
        removeCallbacks(longPressRunnable)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0 || appWidgetId <= 0) return
        // Tell the provider the size it actually got so it can pick a responsive layout.
        val wDp = w / density
        val hDp = h / density
        post {
            runCatching {
                if (Build.VERSION.SDK_INT >= 31) {
                    updateAppWidgetSize(Bundle(), listOf(SizeF(wDp, hDp)))
                } else {
                    @Suppress("DEPRECATION")
                    updateAppWidgetSize(Bundle(), wDp.toInt(), hDp.toInt(), wDp.toInt(), hDp.toInt())
                }
            }
        }
    }
}
