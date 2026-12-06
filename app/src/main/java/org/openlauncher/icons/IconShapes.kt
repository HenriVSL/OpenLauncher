package org.openlauncher.icons

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import org.openlauncher.data.IconShape
import org.openlauncher.data.IntPref

/** Settings the icons area adds on top of Prefs (key prefix "icons_"). */
object IconsExtraPrefs {
    /** Corner radius for Icon shape → Custom, percent of half the icon side. */
    val CUSTOM_RADIUS = IntPref("icons_custom_radius", 30)
}

/** Converts [ShapeMath] outlines into android Paths, resolving the device-dependent shapes. */
object IconShapes {

    /** Path for [shape] filling a [size]×[size] square at the origin. */
    fun path(shape: IconShape, size: Float, customRadiusPct: Int = 30): Path {
        if (shape == IconShape.PLATFORM) platformPath(size)?.let { return it }
        return toPath(ShapeMath.ops(shape, size, customRadiusPct))
    }

    fun toPath(ops: List<PathOp>): Path {
        val p = Path()
        for (op in ops) when (op) {
            is PathOp.MoveTo -> p.moveTo(op.x, op.y)
            is PathOp.LineTo -> p.lineTo(op.x, op.y)
            is PathOp.CubicTo -> p.cubicTo(op.x1, op.y1, op.x2, op.y2, op.x, op.y)
            PathOp.Close -> p.close()
        }
        return p
    }

    /** The system's adaptive icon mask (device OEM shape), scaled from its 100×100 space. */
    private fun platformPath(size: Float): Path? = runCatching {
        val mask = AdaptiveIconDrawable(ColorDrawable(0), ColorDrawable(0)).iconMask
        val out = Path(mask)
        out.transform(Matrix().apply { setScale(size / 100f, size / 100f) })
        out
    }.getOrNull()
}
