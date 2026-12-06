package org.openlauncher.settings.framework

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import org.openlauncher.data.PaddingStep

/**
 * Miniature home screen for the grid and padding dialogs: the wallpaper (or its colours when the
 * image itself is not readable) with a rows × columns grid of icon dots inset by the padding.
 */
class GridPreviewView(context: Context) : View(context) {
    var rows = 6; set(v) { field = v; invalidate() }
    var cols = 5; set(v) { field = v; invalidate() }
    var padH = PaddingStep.NONE; set(v) { field = v; invalidate() }
    var padV = PaddingStep.NONE; set(v) { field = v; invalidate() }

    private val background: Drawable = loadWallpaper(context)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1).toFloat()
        color = 0x66FFFFFF
    }
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = context.dp(240)
        setMeasuredDimension(resolveSize((h * 0.5f).toInt(), widthMeasureSpec), h)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val left = (width - h * 0.5f) / 2f
        background.setBounds(left.toInt(), 0, (left + h * 0.5f).toInt(), height)
        canvas.save()
        canvas.clipRect(left, 0f, left + h * 0.5f, h)
        background.draw(canvas)
        val pw = h * 0.5f
        val insetX = pw * fraction(padH)
        val insetY = h * fraction(padV)
        val top = h * 0.08f + insetY
        val bottom = h * 0.80f - insetY
        val l = left + pw * 0.04f + insetX
        val r = left + pw * 0.96f - insetX
        rect.set(l, top, r, bottom)
        canvas.drawRoundRect(rect, 8f, 8f, frame)
        if (rows > 0 && cols > 0) {
            val cw = (r - l) / cols; val ch = (bottom - top) / rows
            val radius = minOf(cw, ch) * 0.3f
            for (y in 0 until rows) for (x in 0 until cols) {
                canvas.drawCircle(l + cw * (x + 0.5f), top + ch * (y + 0.5f), radius, dot)
            }
        }
        // Dock row
        val dockY = h * 0.89f
        val dcw = (pw * 0.92f) / 5
        for (x in 0 until 5) canvas.drawCircle(left + pw * 0.04f + dcw * (x + 0.5f), dockY, minOf(dcw * 0.3f, h * 0.03f), dot)
        canvas.restore()
        if (w <= 0) return
    }

    companion object {
        fun fraction(step: PaddingStep): Float = when (step) {
            PaddingStep.NONE -> 0f
            PaddingStep.SMALL -> 0.03f
            PaddingStep.MEDIUM -> 0.06f
            PaddingStep.LARGE -> 0.09f
            PaddingStep.XLARGE -> 0.12f
            PaddingStep.AUTO -> 0.045f
        }

        /** [allowImage] false gives the colour gradient only, for wide strips where an image would stretch. */
        @android.annotation.SuppressLint("MissingPermission") // SecurityException is caught; colours are the fallback
        fun loadWallpaper(context: Context, allowImage: Boolean = true): Drawable {
            val wm = WallpaperManager.getInstance(context)
            // Reading the image needs storage permissions on most versions; fall back to its colours.
            if (allowImage) runCatching { wm.peekDrawable() }.getOrNull()?.let { return it }
            if (Build.VERSION.SDK_INT >= 27) {
                val colors = runCatching { wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
                if (colors != null) {
                    val a = colors.primaryColor.toArgb()
                    val b = (colors.secondaryColor ?: colors.primaryColor).toArgb()
                    return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(a, b))
                }
            }
            return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF37474F.toInt(), 0xFF102027.toInt()))
        }
    }
}
