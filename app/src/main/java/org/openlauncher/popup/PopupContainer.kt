package org.openlauncher.popup

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import kotlin.math.hypot

/** One tappable popup entry. */
class PopupEntry(val label: String, val icon: Int, val onClick: (View) -> Unit)

/**
 * One app-shortcut row: tap runs it, dragging the handle (or long-press) pins it. A null [onDrag]
 * (layout locked, or a shortcut that can't be pinned) shows the row without a drag handle.
 */
class ShortcutEntry(
    val label: String,
    val icon: Drawable?,
    val onClick: (View) -> Unit,
    val onDrag: ((View, Float, Float) -> Unit)?,
)

/**
 * The popup: a full-overlay transparent catcher (outside tap dismisses) holding a column of cards
 * positioned above or below the anchor. Styled per Look & feel → Popup menu.
 */
@SuppressLint("ViewConstructor")
class PopupContainer(private val launcher: Launcher, private val onDismissed: () -> Unit) : FrameLayout(launcher) {

    private val style = PopupStyle(launcher)
    private val column = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
    private val cardBackground = launcher.app.prefs[Prefs.POPUP_CARD_BACKGROUND]
    private val groupShortcuts = launcher.app.prefs[Prefs.POPUP_GROUP_SHORTCUTS]
    private val radius = style.radiusPx
    private var anchorRect = Rect()
    var dismissing = false; private set

    init {
        isClickable = true
        addView(column, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        column.clipChildren = false
        clipChildren = false
    }

    /**
     * Fills the popup. [header] is the notifications hook (null until badges exist), then either an
     * icon row (with shortcuts) or a text list, then shortcut rows.
     */
    fun build(header: View?, iconRow: List<PopupEntry>, textList: List<PopupEntry>, shortcuts: List<ShortcutEntry>) {
        val groups = ArrayList<List<View>>()
        header?.let { groups += listOf(it) }
        if (iconRow.isNotEmpty()) groups += listOf(iconRowView(iconRow))
        if (textList.isNotEmpty()) groups += textList.map { textRow(it) }
        val shortcutViews = shortcuts.map { shortcutRow(it) }
        if (cardBackground) {
            val main = card()
            groups.forEachIndexed { i, g ->
                if (i > 0) main.addView(divider())
                g.forEach { main.addView(it) }
            }
            if (shortcutViews.isNotEmpty()) {
                if (groupShortcuts) {
                    val sc = card()
                    shortcutViews.forEach { sc.addView(it) }
                    addCard(main); addCard(sc, gap = true)
                } else {
                    if (main.childCount > 0) main.addView(divider())
                    shortcutViews.forEach { main.addView(it) }
                    addCard(main)
                }
            } else {
                addCard(main)
            }
        } else {
            // No card: every row floats as its own small bubble.
            var first = true
            for (v in groups.flatten() + shortcutViews) {
                val bubble = card()
                bubble.addView(v)
                addCard(bubble, gap = !first)
                first = false
            }
        }
    }

    private fun card(): LinearLayout = LinearLayout(launcher).apply {
        orientation = LinearLayout.VERTICAL
        background = style.rounded(style.surface, radius)
        elevation = style.dpf(6f)
        clipToOutline = true
        minimumWidth = style.dp(200)
    }

    private fun addCard(v: View, gap: Boolean = false) {
        column.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (gap) topMargin = style.dp(6) })
    }

    private fun divider() = View(launcher).apply {
        setBackgroundColor(style.outline)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, style.dp(1) / 2))
    }

    private fun iconRowView(entries: List<PopupEntry>): View {
        val row = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(style.dp(4), style.dp(4), style.dp(4), style.dp(4))
        }
        for (e in entries) {
            val b = ImageView(launcher).apply {
                setImageResource(e.icon)
                imageTintList = ColorStateList.valueOf(style.onSurfaceVariant)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = e.label
                tooltipText = e.label
                background = style.ripple(style.dpf(24f))
                setOnClickListener { e.onClick(it) }
            }
            row.addView(b, LinearLayout.LayoutParams(style.dp(48), style.dp(48)))
        }
        // More buttons than fit: scroll sideways instead of clipping.
        return HorizontalScrollView(launcher).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(row, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun textRow(e: PopupEntry): View = TextView(launcher).apply {
        text = e.label
        setTextColor(style.onSurface)
        textSize = 15f
        gravity = Gravity.CENTER_VERTICAL
        minHeight = style.dp(48)
        setPadding(style.dp(20), 0, style.dp(20), 0)
        background = style.ripple()
        setOnClickListener { e.onClick(it) }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun shortcutRow(e: ShortcutEntry): View {
        val row = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = style.dp(52)
            setPadding(style.dp(16), 0, style.dp(4), 0)
            background = style.ripple()
        }
        val icon = ImageView(launcher).apply { setImageDrawable(e.icon) }
        row.addView(icon, LinearLayout.LayoutParams(style.dp(28), style.dp(28)))
        val label = TextView(launcher).apply {
            text = e.label
            setTextColor(style.onSurface)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(style.dp(14), 0, style.dp(8), 0)
        }
        row.addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.setOnClickListener { e.onClick(it) }
        val onDrag = e.onDrag
        if (onDrag == null) {
            row.setPadding(style.dp(16), 0, style.dp(16), 0)
            return row
        }
        val handle = ImageView(launcher).apply {
            setImageResource(org.openlauncher.R.drawable.popup_ic_drag)
            imageTintList = ColorStateList.valueOf(style.onSurfaceVariant)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(org.openlauncher.R.string.popup_drag_to_pin)
        }
        row.addView(handle, LinearLayout.LayoutParams(style.dp(44), style.dp(44)))
        row.setOnLongClickListener { false }
        // Dragging the handle starts a pin drag right away; the row itself needs a long-press first.
        handle.setOnTouchListener(DragStarter(armed = true) { x, y -> onDrag(icon, x, y) })
        row.setOnTouchListener(DragStarter(armed = false) { x, y -> onDrag(icon, x, y) })
        return row
    }

    /** Starts [onDrag] once the finger travels past touch slop (after a long-press unless [armed]). */
    private inner class DragStarter(private val armed: Boolean, private val onDrag: (Float, Float) -> Unit) : OnTouchListener {
        private val slop = ViewConfiguration.get(launcher).scaledTouchSlop
        private var downX = 0f; private var downY = 0f
        private var ready = false
        private var fired = false
        private val longPress = Runnable { ready = true }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; fired = false; ready = armed
                    if (!armed) v.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    return armed
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!fired && ready && hypot(ev.rawX - downX, ev.rawY - downY) > slop) {
                        fired = true
                        v.removeCallbacks(longPress)
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        onDrag(ev.rawX, ev.rawY)
                        return true
                    }
                    return fired
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPress)
                    return fired || armed
                }
            }
            return false
        }
    }

    /** Places the column above the anchor if it fits, else below, clamped inside the safe area. */
    fun showAt(anchor: View) {
        anchorRect = PopupStyle.rectIn(anchor, this.parent as View)
        val parentView = parent as View
        val insets = ViewCompat.getRootWindowInsets(parentView)?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val margin = style.dp(8)
        val pw = parentView.width; val ph = parentView.height
        val maxW = (pw - 2 * margin - (insets?.left ?: 0) - (insets?.right ?: 0)).coerceAtLeast(style.dp(200))
        column.measure(
            MeasureSpec.makeMeasureSpec(minOf(maxW, style.dp(320)), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(ph, MeasureSpec.AT_MOST),
        )
        val w = column.measuredWidth; val h = column.measuredHeight
        val top0 = (insets?.top ?: 0) + margin
        val bottom0 = ph - (insets?.bottom ?: 0) - margin
        val gap = style.dp(4)
        val above = anchorRect.top - gap - h >= top0
        var top = if (above) anchorRect.top - gap - h else anchorRect.bottom + gap
        if (top + h > bottom0) top = (bottom0 - h).coerceAtLeast(top0)
        var left = anchorRect.centerX() - w / 2
        left = left.coerceIn((insets?.left ?: 0) + margin, (pw - (insets?.right ?: 0) - margin - w).coerceAtLeast(margin))
        column.layoutParams = LayoutParams(w, WRAP_CONTENT).apply { leftMargin = left; topMargin = top }
        column.pivotX = (anchorRect.centerX() - left).toFloat().coerceIn(0f, w.toFloat())
        column.pivotY = if (above) h.toFloat() else 0f
        if (!PopupStyle.animationsOff(launcher)) {
            column.alpha = 0f; column.scaleX = 0.9f; column.scaleY = 0.9f
            column.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140).start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val r = Rect(); column.getHitRect(r)
            if (!r.contains(event.x.toInt(), event.y.toInt())) dismiss(true)
        }
        return true
    }

    fun dismiss(animate: Boolean) {
        if (dismissing) return
        dismissing = true
        onDismissed()
        val remove = { (parent as? ViewGroup)?.removeView(this) }
        if (animate && !PopupStyle.animationsOff(launcher)) {
            column.animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setDuration(100).withEndAction { remove() }.start()
        } else {
            remove()
        }
    }
}
