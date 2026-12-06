package org.openlauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import androidx.appcompat.widget.AppCompatTextView

/**
 * The shared icon-with-label view used on the desktop, dock, drawer, folders and search results
 * (the equivalent of Launcher3's BubbleTextView). Feature code should use this rather than
 * building its own so icon size, labels, badges and press feedback stay consistent.
 *
 * [tag] is free for the owner (typically the LayoutItem or AppInfo it shows).
 */
class IconView(context: Context) : AppCompatTextView(context) {

    /** Base icon size in px at 100%; scaled by [iconScalePercent]. */
    var baseIconSizePx: Int = (48 * resources.displayMetrics.density).toInt()
        set(value) { field = value; applyIcon() }

    var iconScalePercent: Int = 100
        set(value) { field = value; applyIcon() }

    var showLabel: Boolean = true
        set(value) { field = value; applyLabelVisibility() }

    /** Optional overlay drawn over the icon's top-right corner (notification badges). */
    var badge: Drawable? = null
        set(value) { field = value; invalidate() }

    private var icon: Drawable? = null
    private var labelText: CharSequence = ""

    val iconSizePx: Int get() = baseIconSizePx * iconScalePercent / 100

    init {
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        compoundDrawablePadding = (4 * resources.displayMetrics.density).toInt()
        includeFontPadding = false
        setTextColor(Color.WHITE)
        isClickable = true
        isLongClickable = true
        isFocusable = true
    }

    /** Desktop style: white label with a soft shadow for legibility on any wallpaper. */
    fun useDesktopStyle() {
        setTextColor(Color.WHITE)
        setShadowLayer(4f * resources.displayMetrics.density, 0f, 1f, 0x99000000.toInt())
    }

    /** Surface style (drawer, folder window, search): label in [color], no shadow. */
    fun useSurfaceStyle(color: Int) {
        setTextColor(color)
        setShadowLayer(0f, 0f, 0f, 0)
    }

    fun bind(icon: Drawable, label: CharSequence) {
        this.icon = icon
        this.labelText = label
        contentDescription = label
        applyIcon()
        applyLabelVisibility()
    }

    fun iconDrawable(): Drawable? = icon

    private fun applyIcon() {
        val d = icon ?: return
        val s = iconSizePx
        d.setBounds(0, 0, s, s)
        setCompoundDrawables(null, d, null, null)
    }

    private fun applyLabelVisibility() {
        text = if (showLabel) labelText else ""
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val b = badge ?: return
        val s = iconSizePx
        val left = (width - s) / 2
        val bs = s / 3
        b.setBounds(left + s - bs, paddingTop, left + s, paddingTop + bs)
        b.draw(canvas)
    }
}
