package org.openlauncher.popup

import android.annotation.SuppressLint
import android.appwidget.AppWidgetProviderInfo
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface

/**
 * Bottom sheet listing one app's widgets with their sizes (popup → Widgets). Lives in the overlay
 * layer rather than a dialog window so a long-press drag can hand the touch stream to the drag
 * controller. The full widget sheet (all apps, built-in items) is the widgets package's.
 */
@SuppressLint("ViewConstructor")
class AppWidgetsSheet(
    private val launcher: Launcher,
    appLabel: String,
    providers: List<AppWidgetProviderInfo>,
    private val surface: Surface,
    private val onClosed: () -> Unit,
) : FrameLayout(launcher) {

    private val style = PopupStyle(launcher)
    private val panel = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
    private var closing = false

    init {
        setBackgroundColor(0x66000000)
        isClickable = true
        val top = style.radiusPx.coerceAtLeast(style.dpf(16f))
        panel.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(style.surface)
            cornerRadii = floatArrayOf(top, top, top, top, 0f, 0f, 0f, 0f)
        }
        panel.setPadding(style.dp(16), style.dp(16), style.dp(16), style.dp(16))
        panel.isClickable = true
        panel.addView(TextView(launcher).apply {
            text = context.getString(R.string.popup_app_widgets_title, appLabel)
            setTextColor(style.onSurface)
            textSize = 18f
        })
        panel.addView(TextView(launcher).apply {
            text = context.getString(R.string.popup_widget_hint)
            setTextColor(style.onSurfaceVariant)
            textSize = 13f
            setPadding(0, style.dp(2), 0, style.dp(12))
        })
        val list = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
        providers.forEach { list.addView(row(it)) }
        panel.addView(ScrollView(launcher).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(panel, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            panel.setPadding(style.dp(16) + bars.left, style.dp(16), style.dp(16) + bars.right, style.dp(16) + bars.bottom)
            (panel.layoutParams as LayoutParams).topMargin = bars.top + style.dp(48)
            insets
        }
    }

    private fun row(info: AppWidgetProviderInfo): View {
        val dm = resources.displayMetrics
        val (sx, sy) = spans(info)
        val row = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, style.dp(8), 0, style.dp(8))
            background = style.ripple(style.dpf(12f))
        }
        val preview = ImageView(launcher).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val d = runCatching { info.loadPreviewImage(launcher, dm.densityDpi) }.getOrNull()
                ?: runCatching { info.loadIcon(launcher, dm.densityDpi) }.getOrNull()
            setImageDrawable(d)
            background = style.rounded(style.surfaceHigh, style.dpf(12f))
            setPadding(style.dp(6), style.dp(6), style.dp(6), style.dp(6))
        }
        row.addView(preview, LinearLayout.LayoutParams(style.dp(96), style.dp(72)))
        val texts = LinearLayout(launcher).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), 0, 0, 0)
        }
        texts.addView(TextView(launcher).apply {
            text = runCatching { info.loadLabel(launcher.packageManager) }.getOrNull() ?: info.provider.className
            setTextColor(style.onSurface)
            textSize = 15f
        })
        texts.addView(TextView(launcher).apply {
            text = context.getString(R.string.popup_widget_size, sx, sy)
            setTextColor(style.onSurfaceVariant)
            textSize = 13f
        })
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.setOnTouchListener(LongPressDrag(
            onClick = { Toast.makeText(launcher, R.string.popup_widget_hint, Toast.LENGTH_SHORT).show() },
            onLongPress = null,
            onDragStart = { _, x, y ->
                launcher.drag.startDrag(DragPayload.Widget(info, sx, sy), preview, x, y, surface)
                close(animate = false)
            },
        ))
        return row
    }

    private fun spans(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val d = resources.displayMetrics.density
        val tx = if (Build.VERSION.SDK_INT >= 31) info.targetCellWidth else 0
        val ty = if (Build.VERSION.SDK_INT >= 31) info.targetCellHeight else 0
        return Shortcuts.spanFor((info.minWidth / d).toInt(), tx) to Shortcuts.spanFor((info.minHeight / d).toInt(), ty)
    }

    fun show() {
        launcher.overlayLayer.addView(this, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        ViewCompat.requestApplyInsets(this)
        if (!PopupStyle.animationsOff(launcher)) {
            panel.translationY = style.dpf(400f)
            panel.animate().translationY(0f).setDuration(200).start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) close(true)
        return true
    }

    fun close(animate: Boolean) {
        if (closing) return
        closing = true
        onClosed()
        val remove = { (parent as? ViewGroup)?.removeView(this) }
        if (animate && !PopupStyle.animationsOff(launcher)) {
            panel.animate().translationY(panel.height.toFloat()).setDuration(150).withEndAction { remove() }.start()
        } else remove()
    }
}
