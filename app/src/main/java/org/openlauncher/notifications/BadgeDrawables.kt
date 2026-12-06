package org.openlauncher.notifications

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import org.openlauncher.data.BadgeSize
import org.openlauncher.data.BadgeStyle

/**
 * Badge drawables for Settings → Notification badges → Style/Size. Each is sized from the icon
 * size it decorates ([BadgeSizing]) and drawn anchored to the top-right corner of its bounds, so
 * it works with IconView's badge slot (bounds = the icon's top-right third) or any other bounds.
 */
object BadgeDrawables {

    /**
     * Builds the badge for [style]. [color] tints dots and pills (app's dominant colour or accent);
     * [avatar] and [smallIcon] feed Dynamic badges (avatar first, else the small icon on [color]).
     */
    fun create(
        style: BadgeStyle,
        size: BadgeSize,
        iconSizePx: Int,
        count: Int,
        color: Int,
        avatar: Bitmap? = null,
        smallIcon: Drawable? = null,
    ): Drawable = when (style) {
        BadgeStyle.DOTS -> DotBadge(iconSizePx, size, color)
        BadgeStyle.NUMERIC -> NumericBadge(iconSizePx, size, color, BadgeRules.label(count))
        BadgeStyle.DYNAMIC -> DynamicBadge(iconSizePx, size, color, avatar, smallIcon)
    }

    /** Base: positions the badge's own rect at the top-right of the bounds. */
    abstract class Badge(private val iconSizePx: Int, private val style: BadgeStyle, private val size: BadgeSize) : Drawable() {
        protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        protected val rect = RectF()
        protected var alphaValue = 255

        /** Sets the paint colour keeping [setAlpha]'s value (Paint.setColor resets alpha). */
        protected fun Paint.fill(c: Int) {
            color = c
            alpha = (c ushr 24) * alphaValue / 255
        }

        protected fun heightPx(): Int {
            val icon = if (iconSizePx > 0) iconSizePx else bounds.width() * 3
            return BadgeSizing.heightPx(icon, style, size)
        }

        protected open fun widthPx(h: Int): Int = h

        protected fun layoutRect() {
            val h = heightPx()
            val w = widthPx(h)
            rect.set((bounds.right - w).toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), (bounds.top + h).toFloat())
        }

        override fun getIntrinsicHeight(): Int = if (iconSizePx > 0) heightPx() else -1
        override fun getIntrinsicWidth(): Int = if (iconSizePx > 0) widthPx(heightPx()) else -1
        override fun setAlpha(alpha: Int) { alphaValue = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Android 8-style dot. */
    class DotBadge(iconSizePx: Int, size: BadgeSize, val color: Int) : Badge(iconSizePx, BadgeStyle.DOTS, size) {
        override fun draw(canvas: Canvas) {
            layoutRect()
            val r = rect.width() / 2f
            paint.fill(color)
            paint.setShadowLayer(r * 0.25f, 0f, r * 0.1f, 0x40000000)
            canvas.drawCircle(rect.centerX(), rect.centerY(), r * 0.9f, paint)
        }
    }

    /** Unread count in a pill ("99+" cap). */
    class NumericBadge(iconSizePx: Int, size: BadgeSize, val color: Int, val label: String) : Badge(iconSizePx, BadgeStyle.NUMERIC, size) {
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        override fun widthPx(h: Int): Int {
            textPaint.textSize = h * 0.62f
            return BadgeSizing.pillWidthPx(h, label, textPaint.measureText("0"))
        }

        override fun draw(canvas: Canvas) {
            layoutRect()
            val h = rect.height()
            paint.fill(color)
            paint.setShadowLayer(h * 0.1f, 0f, h * 0.04f, 0x40000000)
            canvas.drawRoundRect(rect, h / 2f, h / 2f, paint)
            textPaint.textSize = h * 0.62f
            textPaint.fill(BadgeColors.onColor(color))
            val baseline = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, rect.centerX(), baseline, textPaint)
        }
    }

    /** Circular avatar (or the notification's small icon on [color]) inside a white ring. */
    class DynamicBadge(
        iconSizePx: Int,
        size: BadgeSize,
        val color: Int,
        private val avatar: Bitmap?,
        private val smallIcon: Drawable?,
    ) : Badge(iconSizePx, BadgeStyle.DYNAMIC, size) {
        private val shaderMatrix = Matrix()
        private val avatarPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            avatar?.let { shader = BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        }

        override fun draw(canvas: Canvas) {
            layoutRect()
            val ring = BadgeSizing.ringPx(rect.height().toInt())
            val cx = rect.centerX(); val cy = rect.centerY()
            val outer = rect.width() / 2f
            val inner = outer - ring

            paint.fill(0xFFFFFFFF.toInt())
            paint.setShadowLayer(outer * 0.15f, 0f, outer * 0.06f, 0x40000000)
            canvas.drawCircle(cx, cy, outer, paint)
            paint.clearShadowLayer()

            val bmp = avatar
            if (bmp != null) {
                val scale = (inner * 2f) / minOf(bmp.width, bmp.height)
                shaderMatrix.setScale(scale, scale)
                shaderMatrix.postTranslate(cx - bmp.width * scale / 2f, cy - bmp.height * scale / 2f)
                avatarPaint.shader.setLocalMatrix(shaderMatrix)
                avatarPaint.alpha = alphaValue
                canvas.drawCircle(cx, cy, inner, avatarPaint)
                return
            }
            paint.fill(color)
            canvas.drawCircle(cx, cy, inner, paint)
            smallIcon?.let { icon ->
                val half = (inner * 0.62f).toInt()
                icon.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
                icon.colorFilter = PorterDuffColorFilter(BadgeColors.onColor(color), PorterDuff.Mode.SRC_IN)
                icon.draw(canvas)
            }
        }
    }
}
