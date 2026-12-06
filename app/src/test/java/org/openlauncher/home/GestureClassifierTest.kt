package org.openlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openlauncher.actions.Gesture
import kotlin.math.cos
import kotlin.math.sin

class GestureClassifierTest {

    private fun classifier() = GestureClassifier(
        GestureClassifier.Config(
            touchSlop = 10f, swipeDistance = 100f, flingVelocity = 1000f,
            doubleTapTimeout = 300, doubleTapSlop = 50f, twoFingerSwipeDistance = 120f,
        )
    )

    /** One finger from (x0,y0) to (x1,y1) in [steps] moves over [ms] ms, starting at [t0]. */
    private fun GestureClassifier.swipe(t0: Long, x0: Float, y0: Float, x1: Float, y1: Float, ms: Long = 200, steps: Int = 10, tappable: Boolean = true): Gesture? {
        down(t0, 0, x0, y0, tappable)
        for (i in 1..steps) {
            val f = i / steps.toFloat()
            move(t0 + ms * i / steps, 0, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f)
        }
        return up(t0 + ms)
    }

    private fun GestureClassifier.tap(t0: Long, x: Float, y: Float, tappable: Boolean = true): Gesture? {
        down(t0, 0, x, y, tappable)
        return up(t0 + 50)
    }

    /** Two fingers, each moving along its own path given as start/end. */
    private fun GestureClassifier.two(a0: FloatArray, a1: FloatArray, b0: FloatArray, b1: FloatArray, steps: Int = 10): Gesture? {
        down(0, 0, a0[0], a0[1])
        pointerDown(5, 1, b0[0], b0[1])
        for (i in 1..steps) {
            val f = i / steps.toFloat()
            val t = 5L + i * 20
            move(t, 0, a0[0] + (a1[0] - a0[0]) * f, a0[1] + (a1[1] - a0[1]) * f)
            move(t, 1, b0[0] + (b1[0] - b0[0]) * f, b0[1] + (b1[1] - b0[1]) * f)
        }
        pointerUp(300, 1)
        return up(310)
    }

    @Test fun swipesByDirection() {
        val c = classifier()
        assertEquals(Gesture.SWIPE_UP, c.swipe(0, 500f, 1500f, 510f, 1000f))
        assertEquals(Gesture.SWIPE_DOWN, c.swipe(1000, 500f, 500f, 480f, 1000f))
        assertEquals(Gesture.SWIPE_LEFT, c.swipe(2000, 800f, 500f, 300f, 520f))
        assertEquals(Gesture.SWIPE_RIGHT, c.swipe(3000, 300f, 500f, 800f, 480f))
    }

    @Test fun shortSlowMoveIsNothing() {
        val c = classifier()
        assertNull(c.swipe(0, 500f, 500f, 500f, 450f, ms = 1000))
    }

    @Test fun shortFastFlingCounts() {
        val c = classifier()
        assertEquals(Gesture.SWIPE_UP, c.swipe(0, 500f, 500f, 500f, 440f, ms = 30, steps = 3))
    }

    @Test fun doubleTap() {
        val c = classifier()
        assertNull(c.tap(0, 500f, 500f))
        assertEquals(Gesture.DOUBLE_TAP, c.tap(200, 510f, 505f))
        // A third tap starts over.
        assertNull(c.tap(400, 510f, 505f))
    }

    @Test fun slowSecondTapIsNotDoubleTap() {
        val c = classifier()
        c.tap(0, 500f, 500f)
        assertNull(c.tap(600, 500f, 500f))
    }

    @Test fun farSecondTapIsNotDoubleTap() {
        val c = classifier()
        c.tap(0, 500f, 500f)
        assertNull(c.tap(150, 700f, 500f))
    }

    @Test fun tapOnIconDoesNotArmDoubleTap() {
        val c = classifier()
        c.tap(0, 500f, 500f, tappable = false)
        assertNull(c.tap(150, 500f, 500f))
    }

    @Test fun doubleTapSwipe() {
        val c = classifier()
        c.tap(0, 500f, 1000f)
        assertEquals(Gesture.DOUBLE_TAP_SWIPE_UP, c.swipe(200, 500f, 1000f, 500f, 700f))
        c.tap(1000, 500f, 1000f)
        assertEquals(Gesture.DOUBLE_TAP_SWIPE_DOWN, c.swipe(1200, 500f, 1000f, 500f, 1300f))
    }

    @Test fun pinchInAndOut() {
        val c = classifier()
        assertEquals(Gesture.PINCH_IN, c.two(floatArrayOf(200f, 500f), floatArrayOf(450f, 500f), floatArrayOf(900f, 500f), floatArrayOf(650f, 500f)))
        assertEquals(Gesture.PINCH_OUT, c.two(floatArrayOf(450f, 500f), floatArrayOf(200f, 500f), floatArrayOf(650f, 500f), floatArrayOf(900f, 500f)))
    }

    @Test fun twoFingerSwipe() {
        val c = classifier()
        assertEquals(Gesture.TWO_FINGER_SWIPE_UP, c.two(floatArrayOf(400f, 1500f), floatArrayOf(400f, 1100f), floatArrayOf(700f, 1500f), floatArrayOf(700f, 1100f)))
        assertEquals(Gesture.TWO_FINGER_SWIPE_DOWN, c.two(floatArrayOf(400f, 500f), floatArrayOf(400f, 900f), floatArrayOf(700f, 500f), floatArrayOf(700f, 900f)))
    }

    private fun rotated(cx: Float, cy: Float, r: Float, deg: Double) =
        floatArrayOf(cx + r * cos(Math.toRadians(deg)).toFloat(), cy + r * sin(Math.toRadians(deg)).toFloat())

    @Test fun rotation() {
        val c = classifier()
        // Screen coordinates (y down): increasing angle turns clockwise on screen.
        assertEquals(Gesture.ROTATE_CW, c.two(rotated(500f, 800f, 200f, 180.0), rotated(500f, 800f, 200f, 240.0), rotated(500f, 800f, 200f, 0.0), rotated(500f, 800f, 200f, 60.0)))
        assertEquals(Gesture.ROTATE_CCW, c.two(rotated(500f, 800f, 200f, 180.0), rotated(500f, 800f, 200f, 120.0), rotated(500f, 800f, 200f, 0.0), rotated(500f, 800f, 200f, -60.0)))
    }

    @Test fun twoFingersBarelyMovingIsNothing() {
        val c = classifier()
        assertNull(c.two(floatArrayOf(400f, 500f), floatArrayOf(405f, 510f), floatArrayOf(700f, 500f), floatArrayOf(698f, 505f)))
    }
}
