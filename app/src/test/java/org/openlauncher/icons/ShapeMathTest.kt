package org.openlauncher.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.data.IconShape

class ShapeMathTest {

    private val drawable = listOf(IconShape.ROUND, IconShape.ROUNDED_SQUARE, IconShape.SQUIRCLE, IconShape.FLOWER, IconShape.CUSTOM)

    @Test
    fun everyShapeIsClosedAndStartsWithMove() {
        for (shape in drawable) {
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
        for (shape in drawable) assertTrue("$shape centre", ShapeMath.contains(shape, 0.0, 0.0))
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
        for (shape in drawable) assertFalse("$shape outside", ShapeMath.contains(shape, 1.01, 0.0))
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
}
