package org.openlauncher.icons

import org.openlauncher.data.IconShape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Icon outline geometry, kept free of android.graphics so it can be unit-tested. [IconShapes]
 * turns the ops into an android Path.
 *
 * All coordinates are in a square of side [size] with the origin at the top-left.
 */
sealed class PathOp {
    data class MoveTo(val x: Float, val y: Float) : PathOp()
    data class LineTo(val x: Float, val y: Float) : PathOp()
    data class CubicTo(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x: Float, val y: Float) : PathOp()
    data object Close : PathOp()
}

object ShapeMath {
    /** Control-point distance for approximating a quarter circle with one cubic. */
    const val KAPPA = 0.5522848f

    /** Corner radius of Rounded square, as a fraction of half the side. */
    const val ROUNDED_SQUARE_RADIUS = 0.5f

    /** Superellipse exponent for Squircle (4 = classic squircle). */
    const val SQUIRCLE_EXPONENT = 4.0

    const val FLOWER_PETALS = 8
    const val FLOWER_DEPTH = 0.10

    private const val SAMPLES = 96

    /**
     * Ops for [shape] at [size]. [customRadiusPct] (0..100) is the corner radius as a percentage of
     * half the side, used by [IconShape.CUSTOM]. PLATFORM and ADAPTIVE must be resolved by the caller
     * (they depend on the device / another setting); here they fall back to Round.
     */
    fun ops(shape: IconShape, size: Float, customRadiusPct: Int = 30): List<PathOp> = when (shape) {
        IconShape.ROUNDED_SQUARE -> roundedRect(size, size / 2f * ROUNDED_SQUARE_RADIUS)
        IconShape.CUSTOM -> roundedRect(size, size / 2f * customRadiusPct.coerceIn(0, 100) / 100f)
        IconShape.SQUIRCLE -> polar(size) { t -> superellipseRadius(t, SQUIRCLE_EXPONENT) }
        IconShape.FLOWER -> polar(size) { t -> flowerRadius(t) }
        else -> circle(size)
    }

    fun circle(size: Float): List<PathOp> = roundedRect(size, size / 2f)

    /** Rounded square of side [size] with corner radius [r] (clamped to size/2). */
    fun roundedRect(size: Float, r: Float): List<PathOp> {
        val rr = r.coerceIn(0f, size / 2f)
        val k = rr * KAPPA
        val s = size
        if (rr == 0f) {
            return listOf(PathOp.MoveTo(0f, 0f), PathOp.LineTo(s, 0f), PathOp.LineTo(s, s), PathOp.LineTo(0f, s), PathOp.Close)
        }
        return listOf(
            PathOp.MoveTo(rr, 0f),
            PathOp.LineTo(s - rr, 0f),
            PathOp.CubicTo(s - rr + k, 0f, s, rr - k, s, rr),
            PathOp.LineTo(s, s - rr),
            PathOp.CubicTo(s, s - rr + k, s - rr + k, s, s - rr, s),
            PathOp.LineTo(rr, s),
            PathOp.CubicTo(rr - k, s, 0f, s - rr + k, 0f, s - rr),
            PathOp.LineTo(0f, rr),
            PathOp.CubicTo(0f, rr - k, rr - k, 0f, rr, 0f),
            PathOp.Close,
        )
    }

    /** Polygon through [SAMPLES] points of a closed polar curve r(θ) in units of half the side. */
    private fun polar(size: Float, radius: (Double) -> Double): List<PathOp> {
        val h = size / 2.0
        val out = ArrayList<PathOp>(SAMPLES + 2)
        for (i in 0 until SAMPLES) {
            val t = 2 * PI * i / SAMPLES
            val r = radius(t) * h
            val x = (h + r * cos(t)).toFloat()
            val y = (h + r * sin(t)).toFloat()
            out += if (i == 0) PathOp.MoveTo(x, y) else PathOp.LineTo(x, y)
        }
        out += PathOp.Close
        return out
    }

    /** Radius of |x|^n + |y|^n = 1 at angle [t]. */
    fun superellipseRadius(t: Double, n: Double): Double {
        val c = abs(cos(t)).pow(n)
        val s = abs(sin(t)).pow(n)
        return (c + s).pow(-1.0 / n)
    }

    /** Scalloped circle; peaks touch the unit circle so the flower fills its box. */
    fun flowerRadius(t: Double): Double = 1.0 - FLOWER_DEPTH + FLOWER_DEPTH * cos(FLOWER_PETALS * t)

    /**
     * Point-in-shape test in normalized coordinates (-1..1 on both axes, 0 = centre). Used by tests
     * and by hit-testing; matches [ops] up to polygon sampling error.
     */
    fun contains(shape: IconShape, nx: Double, ny: Double, customRadiusPct: Int = 30): Boolean {
        val d = sqrt(nx * nx + ny * ny)
        return when (shape) {
            IconShape.ROUNDED_SQUARE -> inRoundedSquare(nx, ny, ROUNDED_SQUARE_RADIUS.toDouble())
            IconShape.CUSTOM -> inRoundedSquare(nx, ny, customRadiusPct.coerceIn(0, 100) / 100.0)
            IconShape.SQUIRCLE -> abs(nx).pow(SQUIRCLE_EXPONENT) + abs(ny).pow(SQUIRCLE_EXPONENT) <= 1.0
            IconShape.FLOWER -> d == 0.0 || d <= flowerRadius(kotlin.math.atan2(ny, nx))
            else -> d <= 1.0
        }
    }

    /** [r] = corner radius as a fraction of half the side. */
    private fun inRoundedSquare(nx: Double, ny: Double, r: Double): Boolean {
        val ax = abs(nx); val ay = abs(ny)
        if (ax > 1 || ay > 1) return false
        val inner = 1 - r
        if (ax <= inner || ay <= inner) return true
        val dx = ax - inner; val dy = ay - inner
        return dx * dx + dy * dy <= r * r
    }

    /** Axis-aligned bounds of the points in [ops] as [minX, minY, maxX, maxY] (control points included). */
    fun bounds(ops: List<PathOp>): FloatArray {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        fun add(x: Float, y: Float) { minX = minOf(minX, x); minY = minOf(minY, y); maxX = maxOf(maxX, x); maxY = maxOf(maxY, y) }
        for (op in ops) when (op) {
            is PathOp.MoveTo -> add(op.x, op.y)
            is PathOp.LineTo -> add(op.x, op.y)
            is PathOp.CubicTo -> { add(op.x1, op.y1); add(op.x2, op.y2); add(op.x, op.y) }
            PathOp.Close -> {}
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }
}
