package org.openlauncher.drawer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.openlauncher.R

/**
 * Window for a drawer-only folder, shown inside the drawer above the list. Drawer folders group
 * apps without removing them from the alphabetical list, so they are not layout items and do not
 * use the home FolderController.
 */
@SuppressLint("ViewConstructor")
class DrawerFolderWindow(context: Context, private val cells: DrawerCells) : FrameLayout(context) {
    private val dp = resources.displayMetrics.density
    private fun dp(v: Int) = (v * dp).toInt()

    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(16), dp(12), dp(12))
        isClickable = true // taps inside the card must not dismiss
    }
    private val title = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, dp(12))
    }
    private val list = MaxHeightRecyclerView(context)
    private val empty = TextView(context).apply {
        setText(R.string.drawer_folder_empty)
        gravity = Gravity.CENTER
        setPadding(0, dp(24), 0, dp(24))
    }
    private var adapter: DrawerAdapter? = null

    var isShowing = false
        private set

    init {
        visibility = GONE
        isClickable = true
        setOnClickListener { dismiss(true) }
        card.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        card.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        card.addView(empty, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(card, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply { setMargins(dp(20), dp(24), dp(20), dp(24)) })
        list.overScrollMode = OVER_SCROLL_NEVER
    }

    fun show(folder: DrawerFolder, columns: Int, colors: DrawerColors, radiusDp: Int, transparency: Int, animate: Boolean) {
        val bgAlpha = (255 * (100 - transparency.coerceIn(0, 100)) / 100f).toInt()
        card.background = GradientDrawable().apply {
            setColor(ColorUtils.setAlphaComponent(colors.surfaceOpaque, bgAlpha))
            cornerRadius = dp(radiusDp).toFloat()
        }
        card.elevation = dp(8).toFloat()
        setBackgroundColor(0x66000000)
        title.text = folder.name
        title.setTextColor(colors.text)
        empty.setTextColor(colors.textSecondary)

        val a = DrawerAdapter(cells, listStyle = false)
        adapter = a
        list.layoutManager = GridLayoutManager(context, columns.coerceAtLeast(1)).also { it.spanSizeLookup = a.spanLookup(columns) }
        list.adapter = a
        a.submit(folder.apps.map { DrawerItem.App(it) })
        list.maxHeight = (resources.displayMetrics.heightPixels * 0.6f).toInt()
        empty.visibility = if (folder.apps.isEmpty()) VISIBLE else GONE
        list.visibility = if (folder.apps.isEmpty()) GONE else VISIBLE

        isShowing = true
        visibility = VISIBLE
        animate().cancel()
        card.animate().cancel()
        if (animate) {
            alpha = 0f
            card.scaleX = 0.9f; card.scaleY = 0.9f
            animate().alpha(1f).setDuration(180).start()
            card.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        } else {
            alpha = 1f; card.scaleX = 1f; card.scaleY = 1f
        }
    }

    fun dismiss(animate: Boolean) {
        if (!isShowing) return
        isShowing = false
        animate().cancel()
        if (animate) {
            animate().alpha(0f).setDuration(150).withEndAction { finishDismiss() }.start()
        } else finishDismiss()
    }

    private fun finishDismiss() {
        visibility = GONE
        alpha = 1f
        list.adapter = null
        adapter = null
    }

    /** RecyclerView that wraps its content up to [maxHeight], then scrolls. */
    private class MaxHeightRecyclerView(context: Context) : RecyclerView(context) {
        var maxHeight = Int.MAX_VALUE
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
        }
    }
}
