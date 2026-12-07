package org.openlauncher.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.IconShape

class ShapeMathTest {

    private val drawable = listOf(
        IconShape.ROUND, IconShape.ROUNDED_SQUARE, IconShape.SQUIRCLE, IconShape.FLOWER, IconShape.CUSTOM,
        IconShape.TEARDROP, IconShape.PEBBLE, IconShape.CYLINDER, IconShape.SQUARE,
    )
    /** Every shape with its own geometry (the hexagon is narrower than its box, see below). */
    private val all = drawable + IconShape.HEXAGON

    @Test
    fun everyShapeIsClosedAndStartsWithMove() {
        for (shape in all) {
            val ops = ShapeMath.ops(shape, 100f)
            assertTrue("$shape starts with MoveTo", ops.first() is PathOp.MoveTo)
            assertEquals("$shape ends with Close", PathOp.Close, ops.last())
        }
    }

    @Test
    fun everyShapeStaysInsideItsBoxAndTouchesTheEdges() {
        for (shape in drawable) {
            val b = ShapeMath.bounds(ShapeMath.ops(shape, 200f))
            assertTrue("$shape minX", b[0] >= -0.01f)
            assertTrue("$shape minY", b[1] >= -0.01f)
            assertTrue("$shape maxX", b[2] <= 200.01f)
            assertTrue("$shape maxY", b[3] <= 200.01f)
            // Fills the box: reaches (close to) every edge.
            assertTrue("$shape fills width", b[2] - b[0] > 195f)
            assertTrue("$shape fills height", b[3] - b[1] > 195f)
        }
    }

    @Test
    fun customRadiusZeroIsASquare() {
        val ops = ShapeMath.ops(IconShape.CUSTOM, 10f, customRadiusPct = 0)
        assertEquals(5, ops.size)
        assertTrue(ShapeMath.contains(IconShape.CUSTOM, 0.99, 0.99, customRadiusPct = 0))
    }

    @Test
    fun customRadiusHundredIsACircle() {
        assertEquals(ShapeMath.circle(50f), ShapeMath.ops(IconShape.CUSTOM, 50f, customRadiusPct = 100))
    }

    @Test
    fun customRadiusIsClamped() {
        assertEquals(ShapeMath.ops(IconShape.CUSTOM, 50f, 100), ShapeMath.ops(IconShape.CUSTOM, 50f, 250))
    }

    @Test
    fun centreIsInsideEveryShape() {
        for (shape in all) assertTrue("$shape centre", ShapeMath.contains(shape, 0.0, 0.0))
    }

    @Test
    fun cornersOrderShapesByRoundness() {
        // Point near the corner: outside the circle, inside the squircle's fuller corner? Check ordering.
        val x = 0.75; val y = 0.75
        assertFalse(ShapeMath.contains(IconShape.ROUND, x, y))
        assertTrue(ShapeMath.contains(IconShape.SQUIRCLE, x, y))
        assertTrue(ShapeMath.contains(IconShape.CUSTOM, 0.95, 0.95, customRadiusPct = 0))
        assertFalse(ShapeMath.contains(IconShape.ROUNDED_SQUARE, 0.95, 0.95))
    }

    @Test
    fun squircleRadiusIsOneOnAxesAndLargerOnDiagonal() {
        assertEquals(1.0, ShapeMath.superellipseRadius(0.0, 4.0), 1e-9)
        assertEquals(1.0, ShapeMath.superellipseRadius(Math.PI / 2, 4.0), 1e-9)
        val diag = ShapeMath.superellipseRadius(Math.PI / 4, 4.0)
        assertTrue(diag > 1.0 && diag < Math.sqrt(2.0))
    }

    @Test
    fun flowerPeaksTouchTheUnitCircleAndValleysDip() {
        assertEquals(1.0, ShapeMath.flowerRadius(0.0), 1e-9)
        val valley = ShapeMath.flowerRadius(Math.PI / ShapeMath.FLOWER_PETALS)
        assertEquals(1.0 - 2 * ShapeMath.FLOWER_DEPTH, valley, 1e-9)
    }

    @Test
    fun outsidePointsAreOutside() {
        for (shape in all) assertFalse("$shape outside", ShapeMath.contains(shape, 1.01, 0.0))
    }

    @Test
    fun polygonVerticesLieOnTheContainsBoundary() {
        // Every sampled vertex of the squircle/flower should be (just) inside the analytic shape.
        for (shape in listOf(IconShape.SQUIRCLE, IconShape.FLOWER)) {
            for (op in ShapeMath.ops(shape, 2f)) {
                val (x, y) = when (op) {
                    is PathOp.MoveTo -> op.x to op.y
                    is PathOp.LineTo -> op.x to op.y
                    else -> continue
                }
                val nx = (x - 1.0) * 0.999; val ny = (y - 1.0) * 0.999
                assertTrue("$shape vertex ($x,$y)", ShapeMath.contains(shape, nx, ny))
            }
        }
    }

    // ---- More shapes ----

    @Test
    fun moreShapesAreAppendedSoStoredOrdinalsKeepTheirMeaning() {
        val names = IconShape.entries.map { it.name }
        assertEquals(
            listOf("ROUND", "ROUNDED_SQUARE", "SQUIRCLE", "FLOWER", "CUSTOM", "PLATFORM", "ADAPTIVE", "TEARDROP", "HEXAGON", "PEBBLE", "CYLINDER", "SQUARE"),
            names,
        )
    }

    @Test
    fun moreShapesDifferFromEachOtherAndFromRound() {
        val opsByShape = (all + IconShape.ROUND).associateWith { ShapeMath.ops(it, 100f) }
        assertEquals(opsByShape.size, opsByShape.values.toSet().size)
    }

    @Test
    fun squareHasSharpCornersAndMatchesCustomZero() {
        assertEquals(ShapeMath.ops(IconShape.CUSTOM, 40f, customRadiusPct = 0), ShapeMath.ops(IconShape.SQUARE, 40f))
        assertTrue(ShapeMath.contains(IconShape.SQUARE, 0.99, -0.99))
        assertFalse(ShapeMath.contains(IconShape.SQUARE, 1.01, 0.5))
    }

    @Test
    fun teardropIsRoundExceptTheBottomRightCorner() {
        val p = 0.9
        assertTrue("bottom-right point", ShapeMath.contains(IconShape.TEARDROP, p, p))
        assertFalse("top-left", ShapeMath.contains(IconShape.TEARDROP, -p, -p))
        assertFalse("top-right", ShapeMath.contains(IconShape.TEARDROP, p, -p))
        assertFalse("bottom-left", ShapeMath.contains(IconShape.TEARDROP, -p, p))
    }

    @Test
    fun pebbleIsRounderOnOneDiagonal() {
        val p = 0.85
        assertFalse(ShapeMath.contains(IconShape.PEBBLE, -p, -p))
        assertFalse(ShapeMath.contains(IconShape.PEBBLE, p, p))
        assertTrue(ShapeMath.contains(IconShape.PEBBLE, p, -p))
        assertTrue(ShapeMath.contains(IconShape.PEBBLE, -p, p))
    }

    @Test
    fun cylinderHasStraightSidesAndCurvedCaps() {
        // Straight sides: the side midpoints and points just above/below stay inside.
        assertTrue(ShapeMath.contains(IconShape.CYLINDER, 0.99, 0.5))
        assertTrue(ShapeMath.contains(IconShape.CYLINDER, -0.99, -0.5))
        // Caps: top/bottom centre touches the box, corners don't.
        assertTrue(ShapeMath.contains(IconShape.CYLINDER, 0.0, 0.99))
        assertFalse(ShapeMath.contains(IconShape.CYLINDER, 0.95, 0.95))
        assertFalse(ShapeMath.contains(IconShape.CYLINDER, -0.95, -0.95))
    }

    @Test
    fun hexagonIsPointyTopAndCentred() {
        val b = ShapeMath.bounds(ShapeMath.ops(IconShape.HEXAGON, 200f))
        assertTrue("height fills the box", b[3] - b[1] > 180f && b[1] >= -0.01f && b[3] <= 200.01f)
        val width = b[2] - b[0]
        assertEquals("width is sqrt(3)/2 of the side", 200 * Math.sqrt(3.0) / 2, width.toDouble(), 1.0)
        assertEquals("horizontally centred", 100f, (b[0] + b[2]) / 2f, 0.01f)
        assertTrue(ShapeMath.contains(IconShape.HEXAGON, 0.0, 0.95))
        assertTrue(ShapeMath.contains(IconShape.HEXAGON, 0.85, 0.0))
        assertFalse(ShapeMath.contains(IconShape.HEXAGON, 0.9, 0.0))
        assertFalse(ShapeMath.contains(IconShape.HEXAGON, 0.8, 0.8))
    }

    @Test
    fun roundedPolygonWithoutRoundingIsThePolygon() {
        val pts = listOf(0f to 0f, 10f to 0f, 10f to 10f)
        assertEquals(
            listOf(PathOp.MoveTo(0f, 0f), PathOp.LineTo(10f, 0f), PathOp.LineTo(10f, 10f), PathOp.Close),
            ShapeMath.roundedPolygon(pts, 0f),
        )
    }

    @Test
    fun perCornerRadiiOnlyRoundTheirCorner() {
        val ops = ShapeMath.roundedRect(10f, 0f, 0f, 5f, 0f)
        assertEquals(1, ops.count { it is PathOp.CubicTo })
        val b = ShapeMath.bounds(ops)
        assertEquals(0f, b[0]); assertEquals(0f, b[1]); assertEquals(10f, b[2]); assertEquals(10f, b[3])
    }
}
