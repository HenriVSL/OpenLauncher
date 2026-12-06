package org.openlauncher.icons

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import org.openlauncher.data.IconShape

/** Snapshot of the icon style settings that affect rendering; part of every cache key. */
data class IconStyle(
    val shape: IconShape,
    val customRadiusPct: Int,
    val reshapeLegacy: Boolean,
    val shadow: Boolean,
    val legacy71: Boolean,
    val pack: String,
)

/**
 * Renders any drawable into a square bitmap in the launcher's icon style: adaptive icons and
 * (optionally) legacy icons clipped to the chosen shape, plus a soft drop shadow.
 */
class IconRenderer(private val sizePx: Int) {

    enum class Kind {
        /** An app's own icon: adaptive icons are shaped, legacy ones reshaped if enabled. */
        APP,
        /** An icon-pack drawable: drawn as designed (packs ship their own shapes). */
        AS_IS,
        /** A user image: centre-cropped and clipped to the shape. */
        IMAGE,
    }

    private val inset = (sizePx * 0.04f).toInt()
    private val content = sizePx - 2 * inset

    fun render(d: Drawable, kind: Kind, style: IconStyle): Bitmap {
        val fg = createBitmap(content, content)
        val c = Canvas(fg)
        val s = content
        val path = shapePath(style, s.toFloat())
        val adaptive = d as? AdaptiveIconDrawable
        when {
            // Android 7.1 icons: no launcher masking for adaptive icons; draw them with the
            // system's own mask (the legacy asset itself isn't reachable through Resources on 26+).
            adaptive != null && style.legacy71 -> drawFit(c, d, s)
            adaptive != null -> {
                c.save()
                c.clipPath(path)
                val e = s / 4
                adaptive.background?.let { it.setBounds(-e, -e, s + e, s + e); it.draw(c) }
                adaptive.foreground?.let { it.setBounds(-e, -e, s + e, s + e); it.draw(c) }
                c.restore()
            }
            kind == Kind.IMAGE -> {
                c.save()
                c.clipPath(path)
                drawCrop(c, d, s)
                c.restore()
            }
            kind == Kind.APP && style.reshapeLegacy -> {
                c.save()
                c.clipPath(path)
                c.drawColor(Color.WHITE)
                val inner = (s * LEGACY_SCALE).toInt()
                val o = (s - inner) / 2
                c.translate(o.toFloat(), o.toFloat())
                drawFit(c, d, inner)
                c.restore()
            }
            else -> drawFit(c, d, s)
        }
        val out = createBitmap(sizePx, sizePx)
        val oc = Canvas(out)
        if (style.shadow) drawShadow(oc, fg)
        oc.drawBitmap(fg, inset.toFloat(), inset.toFloat(), null)
        fg.recycle()
        return out
    }

    /** Renders [d] as-is into a full-size bitmap (used to flatten badged drawables). */
    fun flatten(d: Drawable): Bitmap {
        val out = createBitmap(sizePx, sizePx)
        d.setBounds(0, 0, sizePx, sizePx)
        d.draw(Canvas(out))
        return out
    }

    private fun shapePath(style: IconStyle, size: Float): Path {
        val shape = if (style.shape == IconShape.ADAPTIVE) IconShape.ROUND else style.shape
        return IconShapes.path(shape, size, style.customRadiusPct)
    }

    private fun drawShadow(c: Canvas, fg: Bitmap) {
        val blur = (sizePx * 0.03f).coerceAtLeast(1f)
        val offset = IntArray(2)
        val alpha = fg.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }, offset)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x48000000 }
        c.drawBitmap(alpha, (inset + offset[0]).toFloat(), (inset + offset[1] + sizePx * 0.015f), p)
        alpha.recycle()
    }

    /** Fits [d] inside an s×s box keeping its aspect ratio. */
    private fun drawFit(c: Canvas, d: Drawable, s: Int) {
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: s
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: s
        val scale = minOf(s / w.toFloat(), s / h.toFloat())
        val dw = (w * scale).toInt(); val dh = (h * scale).toInt()
        val l = (s - dw) / 2; val t = (s - dh) / 2
        d.setBounds(l, t, l + dw, t + dh)
        d.draw(c)
    }

    /** Covers an s×s box with [d], cropping the overflow. */
    private fun drawCrop(c: Canvas, d: Drawable, s: Int) {
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: s
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: s
        val scale = maxOf(s / w.toFloat(), s / h.toFloat())
        val dw = (w * scale).toInt(); val dh = (h * scale).toInt()
        val l = (s - dw) / 2; val t = (s - dh) / 2
        d.setBounds(l, t, l + dw, t + dh)
        d.draw(c)
    }

    companion object {
        /** Legacy icons inside a reshaped background keep this fraction of the side. */
        const val LEGACY_SCALE = 0.72f
    }
}
