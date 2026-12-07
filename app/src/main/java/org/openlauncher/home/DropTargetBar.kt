package org.openlauncher.home

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.openlauncher.R

/** Remove / Uninstall / App info targets shown at the top while dragging (Look & feel → Drop targets). */
class DropTargetBar(context: Context) : LinearLayout(context) {
    enum class Target { REMOVE, UNINSTALL, APP_INFO }

    private val dp = resources.displayMetrics.density
    private val views = LinkedHashMap<Target, TextView>()
    private var hovered: Target? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        // White labels must stay readable over light wallpapers: a soft scrim from the top edge.
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x88000000.toInt(), 0x44000000, 0))
        add(Target.REMOVE, R.string.home_drop_remove)
        add(Target.UNINSTALL, R.string.home_drop_uninstall)
        add(Target.APP_INFO, R.string.home_drop_app_info)
    }

    private fun add(t: Target, label: Int) {
        val tv = TextView(context).apply {
            text = context.getString(label)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            val p = (12 * dp).toInt()
            setPadding(p, p, p, p)
            setShadowLayer(4 * dp, 0f, 1f, 0x99000000.toInt())
        }
        views[t] = tv
        addView(tv, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    /**
     * Shows only targets that apply to the dragged thing: Remove for desktop/dock items, Uninstall
     * for apps, App info for apps and app shortcuts.
     */
    fun configure(canRemove: Boolean, isApp: Boolean, hasAppInfo: Boolean = isApp) {
        views[Target.REMOVE]?.visibility = if (canRemove) View.VISIBLE else View.GONE
        views[Target.UNINSTALL]?.visibility = if (isApp) View.VISIBLE else View.GONE
        views[Target.APP_INFO]?.visibility = if (hasAppInfo) View.VISIBLE else View.GONE
        setHover(null)
    }

    val hasTargets: Boolean get() = views.values.any { it.visibility == View.VISIBLE }

    fun viewFor(t: Target): View? = views[t]

    /** Target under the raw screen point, or null; highlights it. */
    fun hitTest(rawX: Float, rawY: Float): Target? {
        val r = Rect()
        var hit: Target? = null
        for ((t, v) in views) {
            if (v.visibility != View.VISIBLE) continue
            if (v.getGlobalVisibleRect(r) && r.contains(rawX.toInt(), rawY.toInt())) hit = t
        }
        setHover(hit)
        return hit
    }

    private fun setHover(t: Target?) {
        if (t == hovered) return
        hovered = t
        for ((k, v) in views) {
            v.background = if (k == t) GradientDrawable().apply {
                cornerRadius = 12 * dp
                setColor(if (k == Target.REMOVE) 0x66000000 else 0x66B00020)
            } else null
        }
    }
}
