package org.openlauncher.home

import org.openlauncher.actions.Gesture
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Classifies one touch sequence on empty desktop space into a [Gesture]. Pure Kotlin: feed it
 * pointer events (times in ms, coordinates in px) and read the result from [up].
 *
 * Single finger: swipe up/down/left/right by dominant direction once past [Config.swipeDistance]
 * (or a fast fling past the touch slop). Tap memory across sequences gives double tap and
 * double tap + swipe. Two fingers: pinch, rotation and two-finger swipe compete; the strongest
 * relative to its threshold wins.
 */
class GestureClassifier(private val config: Config) {

    data class Config(
        val touchSlop: Float,
        val swipeDistance: Float,
        /** px per second. */
        val flingVelocity: Float,
        val doubleTapTimeout: Long = 300,
        val doubleTapSlop: Float,
        /** Scale ratio (>1) for pinch: final/initial span beyond this (or below its inverse). */
        val pinchRatio: Float = 1.35f,
        val rotationDegrees: Float = 35f,
        val twoFingerSwipeDistance: Float,
    )

    private class Track(var x0: Float, var y0: Float, var x: Float, var y: Float)

    private val tracks = LinkedHashMap<Int, Track>()
    private var downTime = 0L
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastMoveTime = 0L
    private var prevX = 0f
    private var prevY = 0f
    private var prevTime = 0L
    private var maxPointers = 0
    private var tappable = false
    private var afterTap = false

    // Two-finger snapshot: first two pointers' start and latest positions while both were down.
    private var twoStart: FloatArray? = null
    private var twoLatest: FloatArray? = null
    private var twoIds: Pair<Int, Int>? = null

    // Previous tap, for double tap detection.
    private var lastTapTime = -1L
    private var lastTapX = 0f
    private var lastTapY = 0f

    /** Whether [down] was the second touch of a double tap; useful to hold off other handling. */
    val isSecondTap: Boolean get() = afterTap

    /** Starts a sequence. [tappable] marks touches on empty space that may form a double tap. */
    fun down(time: Long, id: Int, x: Float, y: Float, tappable: Boolean = true) {
        tracks.clear()
        tracks[id] = Track(x, y, x, y)
        downTime = time; downX = x; downY = y
        lastX = x; lastY = y; lastMoveTime = time
        prevX = x; prevY = y; prevTime = time
        maxPointers = 1
        this.tappable = tappable
        twoStart = null; twoLatest = null; twoIds = null
        afterTap = tappable && lastTapTime >= 0 && time - lastTapTime <= config.doubleTapTimeout &&
            hypot(x - lastTapX, y - lastTapY) <= config.doubleTapSlop
    }

    fun pointerDown(time: Long, id: Int, x: Float, y: Float) {
        tracks[id] = Track(x, y, x, y)
        maxPointers = maxOf(maxPointers, tracks.size)
        if (twoIds == null && tracks.size >= 2) {
            val ids = tracks.keys.take(2)
            twoIds = ids[0] to ids[1]
            val a = tracks.getValue(ids[0]); val b = tracks.getValue(ids[1])
            twoStart = floatArrayOf(a.x, a.y, b.x, b.y)
            twoLatest = twoStart!!.copyOf()
        }
    }

    fun move(time: Long, id: Int, x: Float, y: Float) {
        val t = tracks[id] ?: return
        t.x = x; t.y = y
        if (id == tracks.keys.first()) {
            prevX = lastX; prevY = lastY; prevTime = lastMoveTime
            lastX = x; lastY = y; lastMoveTime = time
        }
        val ids = twoIds ?: return
        val a = tracks[ids.first]; val b = tracks[ids.second]
        if (a != null && b != null) twoLatest = floatArrayOf(a.x, a.y, b.x, b.y)
    }

    fun pointerUp(time: Long, id: Int) {
        tracks.remove(id)
    }

    /** Total movement of the primary pointer so far. */
    fun distance(): Float = hypot(lastX - downX, lastY - downY)

    fun dx() = lastX - downX
    fun dy() = lastY - downY
    val pointerCount: Int get() = maxPointers

    /** Ends the sequence and returns the recognised gesture, or null. */
    fun up(time: Long): Gesture? {
        val result = if (maxPointers >= 2) classifyTwo() else classifyOne(time)
        tracks.clear()
        return result
    }

    /** Abandons the sequence (cancel, or another handler took over). */
    fun cancel() {
        tracks.clear()
        lastTapTime = -1
        afterTap = false
    }

    private fun classifyOne(time: Long): Gesture? {
        val dx = lastX - downX
        val dy = lastY - downY
        val dist = hypot(dx, dy)
        val dt = (lastMoveTime - prevTime).coerceAtLeast(1)
        val vx = (lastX - prevX) * 1000f / dt
        val vy = (lastY - prevY) * 1000f / dt
        // Stale velocity (finger rested before lifting) does not count as a fling.
        val fresh = time - lastMoveTime < 100
        val fling = fresh && hypot(vx, vy) >= config.flingVelocity && dist > config.touchSlop

        if (dist <= config.touchSlop) {
            if (!tappable) { lastTapTime = -1; return null }
            if (afterTap) {
                lastTapTime = -1
                afterTap = false
                return Gesture.DOUBLE_TAP
            }
            lastTapTime = time; lastTapX = downX; lastTapY = downY
            return null
        }
        val wasAfterTap = afterTap
        afterTap = false
        lastTapTime = -1
        if (dist < config.swipeDistance && !fling) return null
        val vertical = abs(dy) >= abs(dx)
        if (wasAfterTap) {
            return if (!vertical) null else if (dy < 0) Gesture.DOUBLE_TAP_SWIPE_UP else Gesture.DOUBLE_TAP_SWIPE_DOWN
        }
        return if (vertical) {
            if (dy < 0) Gesture.SWIPE_UP else Gesture.SWIPE_DOWN
        } else {
            if (dx < 0) Gesture.SWIPE_LEFT else Gesture.SWIPE_RIGHT
        }
    }

    private fun classifyTwo(): Gesture? {
        lastTapTime = -1
        afterTap = false
        val s = twoStart ?: return null
        val e = twoLatest ?: return null
        val span0 = hypot(s[2] - s[0], s[3] - s[1]).coerceAtLeast(1f)
        val span1 = hypot(e[2] - e[0], e[3] - e[1]).coerceAtLeast(1f)
        val scale = span1 / span0
        val a0 = atan2(s[3] - s[1], s[2] - s[0])
        val a1 = atan2(e[3] - e[1], e[2] - e[0])
        var rot = Math.toDegrees((a1 - a0).toDouble()).toFloat()
        while (rot > 180f) rot -= 360f
        while (rot < -180f) rot += 360f
        val cdx = (e[0] + e[2] - s[0] - s[2]) / 2f
        val cdy = (e[1] + e[3] - s[1] - s[3]) / 2f

        val pinchStrength = abs(ln(scale)) / ln(config.pinchRatio)
        val rotStrength = abs(rot) / config.rotationDegrees
        val swipeStrength = if (abs(cdy) >= abs(cdx)) abs(cdy) / config.twoFingerSwipeDistance else 0f
        val best = maxOf(pinchStrength, rotStrength, swipeStrength)
        if (best < 1f) return null
        return when (best) {
            // Screen y grows downward, so a growing angle is a clockwise turn.
            rotStrength -> if (rot > 0) Gesture.ROTATE_CW else Gesture.ROTATE_CCW
            pinchStrength -> if (scale < 1f) Gesture.PINCH_IN else Gesture.PINCH_OUT
            else -> if (cdy < 0) Gesture.TWO_FINGER_SWIPE_UP else Gesture.TWO_FINGER_SWIPE_DOWN
        }
    }
}
