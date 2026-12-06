package org.openlauncher.search

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.format.DateFormat
import java.util.Date
import java.util.Locale

/** A filled circle with a centred initial: contact avatars and providers without an app icon. */
class LetterDrawable(text: String, private val bg: Int, private val fg: Int) : Drawable() {
    private val letter = text.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fg
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val r = minOf(b.width(), b.height()) / 2f
        canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r, bgPaint)
        fgPaint.textSize = r
        val y = b.exactCenterY() - (fgPaint.descent() + fgPaint.ascent()) / 2f
        canvas.drawText(letter, b.exactCenterX(), y, fgPaint)
    }

    override fun setAlpha(alpha: Int) { bgPaint.alpha = alpha; fgPaint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { bgPaint.colorFilter = colorFilter; fgPaint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Folder result icon: a rounded plate with up to four of the folder's app icons in a 2×2 grid. */
class FolderPreviewDrawable(private val icons: List<Drawable>, bg: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        rect.set(b)
        val radius = b.width() * 0.3f
        canvas.drawRoundRect(rect, radius, radius, paint)
        val pad = b.width() * 0.14f
        val gap = b.width() * 0.06f
        val cell = (b.width() - 2 * pad - gap) / 2f
        icons.take(4).forEachIndexed { i, d ->
            val x = b.left + pad + (i % 2) * (cell + gap)
            val y = b.top + pad + (i / 2) * (cell + gap)
            d.setBounds(x.toInt(), y.toInt(), (x + cell).toInt(), (y + cell).toInt())
            d.draw(canvas)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Today's date as a compact label ("Mon, Dec 7") for the search bar's Date right-hand icon. The
 * text is computed when created; the styler recreates it on date and time-zone changes.
 */
class DateDrawable(color: Int, textSizePx: Float) : Drawable() {
    private val text: String = DateFormat.format(
        DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), Date()
    ).toString()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = textSizePx
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    override fun getIntrinsicWidth() = paint.measureText(text).toInt() + 2
    override fun getIntrinsicHeight() = (paint.fontSpacing).toInt()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val y = b.exactCenterY() - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(text, b.left.toFloat(), y, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
