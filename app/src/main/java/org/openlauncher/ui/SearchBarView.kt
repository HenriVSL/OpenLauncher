package org.openlauncher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The pill-shaped search bar used on the desktop, in the drawer and in the feed. It is not an
 * EditText: tapping it opens the search window (`launcher.search.open()`), so owners just set
 * click listeners. The search package owns styling (logo, right-hand icon, colours, radius) and
 * may extend this class; keep the public API stable for home and drawer.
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

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = (16 * dp).toInt()
        setPadding(pad, 0, pad, 0)
        minimumHeight = (48 * dp).toInt()
        isClickable = true
        isFocusable = true
        val icon = (24 * dp).toInt()
        logo.setImageResource(android.R.drawable.ic_menu_search)
        addView(logo, LayoutParams(icon, icon))
        hint.text = "Search"
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        hint.setTextColor(Color.DKGRAY)
        hint.setPadding((12 * dp).toInt(), 0, 0, 0)
        addView(hint, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        rightIcon.setImageResource(android.R.drawable.ic_btn_speak_now)
        addView(rightIcon, LayoutParams(icon, icon))
        applyBackground()
    }

    private fun applyBackground() {
        background = GradientDrawable().apply {
            setColor(surfaceColor)
            cornerRadius = cornerRadiusDp * dp
        }
    }
}
