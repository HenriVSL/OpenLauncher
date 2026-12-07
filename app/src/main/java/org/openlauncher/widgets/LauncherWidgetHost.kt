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
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import org.openlauncher.R
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.ThemeSurface

/** The launcher's single AppWidgetHost. All widget ids are allocated under [HOST_ID]. */
class LauncherWidgetHost(context: Context) : AppWidgetHost(context.applicationContext, HOST_ID) {

    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        LauncherWidgetHostView(RemoteViewsInflationContext.wrap(context))

    companion object {
        /** Never change: the system keys every allocated widget id to this host id. */
        const val HOST_ID = 1024
    }
}

/**
 * Context for inflating other apps' RemoteViews. The Launcher is an AppCompatActivity, whose
 * LayoutInflater carries AppCompat's factory; RemoteViews clones the host view's inflater, so
 * widget layouts were built from AppCompat views that read OpenLauncher's attribute ids against
 * the widget app's resources. On a real phone that made LineageOS Clock's Digital clock fail with
 * Resources.NotFoundException ("Couldn't add widget"). This wrapper keeps the activity as base
 * (theme, startActivity) but hands out a plain platform inflater.
 */
class RemoteViewsInflationContext private constructor(base: Context) : android.content.ContextWrapper(base) {
    private val inflater: android.view.LayoutInflater by lazy {
        android.view.LayoutInflater.from(base.applicationContext).cloneInContext(this)
    }

    override fun getSystemService(name: String): Any? =
        if (name == LAYOUT_INFLATER_SERVICE) inflater else super.getSystemService(name)

    companion object {
        fun wrap(context: Context): Context = context as? RemoteViewsInflationContext ?: RemoteViewsInflationContext(context)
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

    /**
     * Widget popup → Padding. On: the platform's default widget padding, or 8 dp when the platform
     * gives none (Android 12+ leaves padding to the widget), so the toggle is always visible.
     * Off: no padding at all. Padding set by the framework itself is overridden either way.
     */
    var paddingEnabled = true
        set(value) {
            field = value
            applyPadding()
        }

    private fun applyPadding() {
        setPaddingInternal()
        if (width > 0 && height > 0 && appWidgetId > 0) reportSize(width, height)
    }

    private fun setPaddingInternal() {
        if (!paddingEnabled) { super.setPadding(0, 0, 0, 0); return }
        val info = appWidgetInfo
        val r = if (info != null) runCatching { getDefaultPaddingForWidget(context, info.provider, null) }.getOrNull() else null
        if (r != null && (r.left or r.top or r.right or r.bottom) != 0) {
            super.setPadding(r.left, r.top, r.right, r.bottom)
        } else {
            val p = (8 * density).toInt()
            super.setPadding(p, p, p, p)
        }
    }

    /**
     * Shown when the widget's RemoteViews can't be inflated. The platform's default is dark-grey
     * text on translucent grey, unreadable on dark wallpapers; this uses the Home surface colours.
     */
    override fun getErrorView(): View {
        val c = LauncherTheme.get(context).colors(ThemeSurface.HOME)
        val p = (8 * density).toInt()
        return TextView(context).apply {
            setText(R.string.widgets_error_couldnt_add)
            gravity = Gravity.CENTER
            setTextColor(c.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                cornerRadius = cornerRadiusPx
                setColor(c.container)
            }
        }
    }

    override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
        super.setAppWidget(appWidgetId, info)
        applyPadding()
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

    // The framework pads hosted views itself on some versions; ours (applyPadding) wins.
    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) = applyPadding()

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
        reportSize(w, h)
    }

    /**
     * Tells the provider the size it actually got so it can pick a responsive layout. The API takes
     * the content size, without our padding: reporting the full view made LineageOS Clock's Digital
     * clock size its text for 16 dp more than it had and clip the last digit.
     */
    private fun reportSize(w: Int, h: Int) {
        val wDp = maxOf(1, w - paddingLeft - paddingRight) / density
        val hDp = maxOf(1, h - paddingTop - paddingBottom) / density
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
