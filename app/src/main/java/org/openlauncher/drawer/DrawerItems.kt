package org.openlauncher.drawer

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import org.openlauncher.model.AppInfo

/** A drawer-only folder (user group or category folder) resolved to its visible apps. */
data class DrawerFolder(val id: String, val name: String, val apps: List<AppInfo>)

/** One row/cell of the drawer list. */
sealed class DrawerItem {
    data class Chips(val chips: List<ShortcutChip>) : DrawerItem()
    data class Frequent(val apps: List<AppInfo>) : DrawerItem()
    data object Divider : DrawerItem()
    /** Feed cards with "App drawer" among their surfaces (one shared CardsHost view). */
    data object Cards : DrawerItem()
    data class App(val app: AppInfo) : DrawerItem()
    data class Folder(val folder: DrawerFolder) : DrawerItem()
    /** "Search everywhere for …" at the end of filtered results (also the no-results state). */
    data class SearchEverywhere(val query: String, val noResults: Boolean) : DrawerItem()

    /** Grid cells take one span; everything else spans the full row. */
    val isCell: Boolean get() = this is App || this is Folder
}

/** Folder icon: a filled circle with up to four app icons in a 2×2 grid. */
class FolderPreviewDrawable(icons: List<Drawable>, private val fill: Int) : Drawable() {
    // Private copies: icon drawables from IconCache are shared and bounds are per-use.
    private val icons = icons.take(4).map { it.constantState?.newDrawable()?.mutate() ?: it }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = minOf(b.width(), b.height()).toFloat()
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        canvas.drawCircle(cx, cy, size / 2f, paint)
        val cell = size * 0.30f
        val gap = size * 0.04f
        val total = cell * 2 + gap
        val left0 = cx - total / 2
        val top0 = cy - total / 2
        icons.forEachIndexed { i, d ->
            val l = left0 + (i % 2) * (cell + gap)
            val t = top0 + (i / 2) * (cell + gap)
            d.setBounds(l.toInt(), t.toInt(), (l + cell).toInt(), (t + cell).toInt())
            d.draw(canvas)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; icons.forEach { it.alpha = alpha } }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth() = 192
    override fun getIntrinsicHeight() = 192
}
