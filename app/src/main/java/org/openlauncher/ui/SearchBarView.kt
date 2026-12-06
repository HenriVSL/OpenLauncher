package org.openlauncher.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.openlauncher.R

/**
 * The pill-shaped search bar used on the desktop, in the drawer and in the feed. It is not an
 * EditText: tapping it opens the search window (`launcher.search.open()`), so owners just set
 * click listeners. The search package owns styling (logo, right-hand icon, colours, radius) and
 * may extend this class; keep the public API stable for home and drawer.
 *
 * Apply the user's search-bar settings with `org.openlauncher.search.SearchBarStyler.apply(bar, launcher)`.
 */
class SearchBarView(context: Context) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    val logo = ImageView(context)
    val hint = TextView(context)
    val rightIcon = ImageView(context)

    var cornerRadiusDp: Int = 22
        set(value) { field = value; applyBackground() }
    var surfaceColor: Int = 0xE6FFFFFF.toInt()
        set(value) { field = value; applyBackground() }

    /** Tint for the monochrome logo and right-hand glyphs. */
    var iconColor: Int = 0xFF5F6368.toInt()
        set(value) {
            field = value
            logo.imageTintList = ColorStateList.valueOf(value)
            if (rightIconIsGlyph) rightIcon.imageTintList = ColorStateList.valueOf(value)
        }

    /** False when [rightIcon] shows a full-colour app icon that must not be tinted. */
    var rightIconIsGlyph: Boolean = true
        set(value) {
            field = value
            rightIcon.imageTintList = if (value) ColorStateList.valueOf(iconColor) else null
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = (16 * dp).toInt()
        setPadding(pad, 0, (12 * dp).toInt(), 0)
        minimumHeight = (48 * dp).toInt()
        isClickable = true
        isFocusable = true
        val icon = (24 * dp).toInt()
        logo.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.search_ic_search))
        logo.imageTintList = ColorStateList.valueOf(iconColor)
        addView(logo, LayoutParams(icon, icon))
        hint.text = context.getString(R.string.search_hint)
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        hint.setTextColor(0xFF444746.toInt())
        hint.maxLines = 1
        hint.setPadding((12 * dp).toInt(), 0, 0, 0)
        addView(hint, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        rightIcon.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.search_ic_mic))
        rightIcon.imageTintList = ColorStateList.valueOf(iconColor)
        rightIcon.scaleType = ImageView.ScaleType.FIT_CENTER
        rightIcon.contentDescription = context.getString(R.string.search_voice)
        addView(rightIcon, LayoutParams(icon, icon))
        val tv = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true) && tv.resourceId != 0) {
            foreground = ContextCompat.getDrawable(context, tv.resourceId)
        }
        applyBackground()
    }

    private fun applyBackground() {
        background = GradientDrawable().apply {
            setColor(surfaceColor)
            cornerRadius = cornerRadiusDp * dp
        }
        // Keep the press ripple inside the pill.
        clipToOutline = true
    }
}
