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

    /** Teardrop: a circle whose bottom-right corner is pulled out to this small radius. */
    const val TEARDROP_CORNER = 0.3f

    /** Pebble: soft square, rounder on one diagonal (TL/BR) than the other (TR/BL). */
    const val PEBBLE_ROUND = 0.9f
    const val PEBBLE_FLAT = 0.5f

    /** Cylinder: height of the elliptical top and bottom caps, as a fraction of half the side. */
    const val CYLINDER_CAP = 0.4f

    /** Hexagon corner rounding, as a fraction of the edge length cut off each side of a vertex. */
    const val HEXAGON_ROUNDING = 0.12f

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
        IconShape.TEARDROP -> (size / 2f).let { r -> roundedRect(size, r, r, r * TEARDROP_CORNER, r) }
        IconShape.PEBBLE -> (size / 2f).let { r -> roundedRect(size, r * PEBBLE_ROUND, r * PEBBLE_FLAT, r * PEBBLE_ROUND, r * PEBBLE_FLAT) }
        IconShape.SQUARE -> roundedRect(size, 0f)
        IconShape.CYLINDER -> cylinder(size)
        IconShape.HEXAGON -> roundedPolygon(hexagonPoints(size), HEXAGON_ROUNDING)
        else -> circle(size)
    }

    fun circle(size: Float): List<PathOp> = roundedRect(size, size / 2f)

    /** Rounded square of side [size] with corner radius [r] (clamped to size/2). */
    fun roundedRect(size: Float, r: Float): List<PathOp> = roundedRect(size, r, r, r, r)

    /** Square of side [size] with per-corner radii (top-left, top-right, bottom-right, bottom-left). */
    fun roundedRect(size: Float, tl: Float, tr: Float, br: Float, bl: Float): List<PathOp> {
        val s = size
        val a = tl.coerceIn(0f, s / 2f); val b = tr.coerceIn(0f, s / 2f)
        val c = br.coerceIn(0f, s / 2f); val d = bl.coerceIn(0f, s / 2f)
        if (a == 0f && b == 0f && c == 0f && d == 0f) {
            return listOf(PathOp.MoveTo(0f, 0f), PathOp.LineTo(s, 0f), PathOp.LineTo(s, s), PathOp.LineTo(0f, s), PathOp.Close)
        }
        val out = ArrayList<PathOp>(10)
        out += PathOp.MoveTo(a, 0f)
        out += PathOp.LineTo(s - b, 0f)
        if (b > 0f) out += PathOp.CubicTo(s - b + b * KAPPA, 0f, s, b - b * KAPPA, s, b)
        out += PathOp.LineTo(s, s - c)
        if (c > 0f) out += PathOp.CubicTo(s, s - c + c * KAPPA, s - c + c * KAPPA, s, s - c, s)
        out += PathOp.LineTo(d, s)
        if (d > 0f) out += PathOp.CubicTo(d - d * KAPPA, s, 0f, s - d + d * KAPPA, 0f, s - d)
        out += PathOp.LineTo(0f, a)
        if (a > 0f) out += PathOp.CubicTo(0f, a - a * KAPPA, a - a * KAPPA, 0f, a, 0f)
        out += PathOp.Close
        return out
    }

    /** Straight sides with elliptical top and bottom caps ([CYLINDER_CAP] tall). */
    fun cylinder(size: Float): List<PathOp> {
        val s = size; val h = s / 2f
        val cap = h * CYLINDER_CAP
        val kx = h * KAPPA; val ky = cap * KAPPA
        return listOf(
            PathOp.MoveTo(0f, cap),
            PathOp.CubicTo(0f, cap - ky, h - kx, 0f, h, 0f),
            PathOp.CubicTo(h + kx, 0f, s, cap - ky, s, cap),
            PathOp.LineTo(s, s - cap),
            PathOp.CubicTo(s, s - cap + ky, h + kx, s, h, s),
            PathOp.CubicTo(h - kx, s, 0f, s - cap + ky, 0f, s - cap),
            PathOp.Close,
        )
    }

    /** Pointy-top regular hexagon: full height, width = sqrt(3)/2 of the side, centred. */
    fun hexagonPoints(size: Float): List<Pair<Float, Float>> {
        val h = size / 2.0
        return (0 until 6).map { i ->
            val t = -PI / 2 + i * PI / 3
            (h + h * cos(t)).toFloat() to (h + h * sin(t)).toFloat()
        }
    }

    /**
     * Closed convex polygon through [pts] with each corner replaced by a curve starting
     * [rounding] (fraction of the edge length) before the vertex and ending as far after it.
     */
    fun roundedPolygon(pts: List<Pair<Float, Float>>, rounding: Float): List<PathOp> {
        val n = pts.size
        val f = rounding.coerceIn(0f, 0.5f)
        fun lerp(p: Pair<Float, Float>, q: Pair<Float, Float>, t: Float) = (p.first + (q.first - p.first) * t) to (p.second + (q.second - p.second) * t)
        val out = ArrayList<PathOp>(2 * n + 2)
        for (i in 0 until n) {
            val prev = pts[(i + n - 1) % n]; val v = pts[i]; val next = pts[(i + 1) % n]
            val start = lerp(v, prev, f)
            val end = lerp(v, next, f)
            out += if (i == 0) PathOp.MoveTo(start.first, start.second) else PathOp.LineTo(start.first, start.second)
            if (f > 0f) {
                // Cubic equivalent of the quadratic with control point at the vertex.
                val c1 = lerp(start, v, 2f / 3f); val c2 = lerp(end, v, 2f / 3f)
                out += PathOp.CubicTo(c1.first, c1.second, c2.first, c2.second, end.first, end.second)
            }
        }
        out += PathOp.Close
        return out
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
            IconShape.TEARDROP -> inCorners(nx, ny, 1.0, 1.0, TEARDROP_CORNER.toDouble(), 1.0)
            IconShape.PEBBLE -> inCorners(nx, ny, PEBBLE_ROUND.toDouble(), PEBBLE_FLAT.toDouble(), PEBBLE_ROUND.toDouble(), PEBBLE_FLAT.toDouble())
            IconShape.SQUARE -> abs(nx) <= 1 && abs(ny) <= 1
            IconShape.CYLINDER -> inCylinder(nx, ny)
            IconShape.HEXAGON -> inHexagon(nx, ny)
            else -> d <= 1.0
        }
    }

    /** Per-corner rounded square; radii as fractions of half the side (TL, TR, BR, BL; y down). */
    private fun inCorners(nx: Double, ny: Double, tl: Double, tr: Double, br: Double, bl: Double): Boolean {
        val r = when {
            nx < 0 && ny < 0 -> tl
            nx >= 0 && ny < 0 -> tr
            nx >= 0 -> br
            else -> bl
        }
        return inRoundedSquare(nx, ny, r)
    }

    private fun inCylinder(nx: Double, ny: Double): Boolean {
        if (abs(nx) > 1 || abs(ny) > 1) return false
        val cap = CYLINDER_CAP.toDouble()
        val dy = abs(ny) - (1 - cap)
        if (dy <= 0) return true
        val ey = dy / cap
        return nx * nx + ey * ey <= 1.0
    }

    /** Sharp pointy-top hexagon with circumradius 1 (rounding only trims the corners further). */
    private fun inHexagon(nx: Double, ny: Double): Boolean {
        val ax = abs(nx); val ay = abs(ny)
        val half = sqrt(3.0) / 2
        return ax <= half && ay <= 1 - ax / sqrt(3.0)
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
