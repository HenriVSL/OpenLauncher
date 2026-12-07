package org.openlauncher.home

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.openlauncher.R
import org.openlauncher.theme.SurfaceColors

/** Edit mode controls above the page card: Wallpapers, the default-page house, Settings. */
class EditModeBar(context: Context) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density

    val wallpapers = button(R.drawable.home_ic_wallpaper, R.string.home_wallpapers)
    val house = ImageView(context).apply {
        val p = (10 * dp).toInt()
        setPadding(p, p, p, p)
        contentDescription = context.getString(R.string.home_default_page)
        background = pill()
        isClickable = true
    }
    val settings = button(R.drawable.home_ic_settings, R.string.home_settings)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        val side = (12 * dp).toInt()
        addView(wallpapers, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = side; marginEnd = side })
        addView(house, LayoutParams((48 * dp).toInt(), (48 * dp).toInt()))
        addView(settings, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = side; marginEnd = side })
    }

    fun setDefault(isDefault: Boolean) {
        house.setImageResource(if (isDefault) R.drawable.home_ic_home else R.drawable.home_ic_home_outline)
        house.isSelected = isDefault
    }

    /** Style → Home screen colours: pills in the Home surface, labels and glyphs in its text colour. */
    fun applyColors(c: SurfaceColors) {
        val glyphs = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()), intArrayOf(c.accent, c.text),
        )
        for (b in listOf(wallpapers, settings)) {
            (b.background as? GradientDrawable)?.setColor(c.background)
            b.setTextColor(c.text)
            b.compoundDrawablesRelative.filterNotNull().forEach { it.setTintList(glyphs) }
        }
        (house.background as? GradientDrawable)?.setColor(c.background)
        house.imageTintList = glyphs
    }

    private fun pill() = GradientDrawable().apply {
        cornerRadius = 24 * dp
        setColor(0x33000000)
    }

    private fun button(icon: Int, label: Int) = TextView(context).apply {
        text = context.getString(label)
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        val d = context.getDrawable(icon)?.mutate()
        val s = (20 * dp).toInt()
        d?.setBounds(0, 0, s, s)
        setCompoundDrawablesRelative(d, null, null, null)
        compoundDrawablePadding = (8 * dp).toInt()
        val p = (12 * dp).toInt()
        setPadding(p, p, p, p)
        background = pill()
        isClickable = true
    }
}
