package org.openlauncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import org.openlauncher.data.PageIndicatorStyle
import kotlin.math.abs
import kotlin.math.floor

/** Page indicator drawn above the dock: None, Circle (rings), Dot, or Line (sliding segment). */
class PageIndicatorView(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    var style: PageIndicatorStyle = PageIndicatorStyle.LINE
        set(value) { field = value; invalidate() }
    var count = 1
        set(value) { field = value; invalidate() }
    private var pos = 0f

    fun setPosition(p: Float) { pos = p; invalidate() }

    override fun onDraw(canvas: Canvas) {
        if (count <= 1 || style == PageIndicatorStyle.NONE) return
        val cy = height / 2f
        when (style) {
            PageIndicatorStyle.LINE -> {
                val total = (count * 24 * dp).coerceAtMost(width * 0.6f)
                val left = (width - total) / 2
                val seg = total / count
                paint.style = Paint.Style.FILL
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 2.5f * dp
                paint.color = 0x55FFFFFF
                canvas.drawLine(left, cy, left + total, cy, paint)
                paint.color = 0xEEFFFFFF.toInt()
                val p = wrapped()
                val x = left + p * seg
                canvas.drawLine(x, cy, (x + seg).coerceAtMost(left + total), cy, paint)
                // Wrapping from the last page to the first: draw the overflowing part at the start.
                if (x + seg > left + total) canvas.drawLine(left, cy, left + (x + seg - left - total), cy, paint)
            }
            PageIndicatorStyle.DOT, PageIndicatorStyle.CIRCLE -> {
                val gap = 14 * dp
                val r = if (style == PageIndicatorStyle.DOT) 3 * dp else 4 * dp
                val left = (width - (count - 1) * gap) / 2
                val p = wrapped()
                for (i in 0 until count) {
                    val x = left + i * gap
                    // Closeness of this dot to the scroll position, 1 = current.
                    val near = (1f - minOf(abs(p - i), abs(p - i - count), abs(p - i + count))).coerceIn(0f, 1f)
                    if (style == PageIndicatorStyle.DOT) {
                        paint.style = Paint.Style.FILL
                        paint.color = blend(0x66FFFFFF, 0xFFFFFFFF.toInt(), near)
                        canvas.drawCircle(x, cy, r * (1f + 0.3f * near), paint)
                    } else {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 1.5f * dp
                        paint.color = 0xCCFFFFFF.toInt()
                        canvas.drawCircle(x, cy, r, paint)
                        if (near > 0f) {
                            paint.style = Paint.Style.FILL
                            paint.color = blend(0x00FFFFFF, 0xFFFFFFFF.toInt(), near)
                            canvas.drawCircle(x, cy, r, paint)
                        }
                    }
                }
            }
            PageIndicatorStyle.NONE -> {}
        }
    }

    private fun wrapped(): Float = pos - count * floor(pos / count)

    private fun blend(a: Int, b: Int, f: Float): Int {
        fun ch(s: Int) = ((a shr s and 0xFF) + ((b shr s and 0xFF) - (a shr s and 0xFF)) * f).toInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
}
