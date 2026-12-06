package org.openlauncher.home

import org.openlauncher.data.WallpaperScrolling
import kotlin.math.floor

/** Page index arithmetic for the workspace and edit mode. Pure Kotlin; unit tested. */
object PageMath {

    fun wrap(page: Int, count: Int): Int = if (count <= 0) 0 else Math.floorMod(page, count)

    /**
     * Visual offset of page [index] from the scroll position [pos] (in pages). With [infinite]
     * the offset wraps into (-count/2, count/2] so the first page follows the last one.
     */
    fun offsetOf(index: Int, pos: Float, count: Int, infinite: Boolean): Float {
        var o = index - pos
        if (infinite && count > 1) {
            o -= count * floor((o + count / 2f) / count)
            if (o <= -count / 2f) o += count
        }
        return o
    }

    /** Wallpaper x-offset (0..1) for scroll position [pos] over [count] pages. */
    fun wallpaperOffset(pos: Float, count: Int, mode: WallpaperScrolling): Float {
        if (mode == WallpaperScrolling.OFF || count <= 1) return 0.5f
        val p = (pos / (count - 1)).coerceIn(0f, 1f)
        return if (mode == WallpaperScrolling.REVERSE) 1f - p else p
    }

    /** Old screen index -> new screen index after moving page [from] to position [to]. */
    fun moveMapping(from: Int, to: Int, count: Int): IntArray {
        val order = (0 until count).toMutableList()
        val moved = order.removeAt(from)
        order.add(to.coerceIn(0, count - 1), moved)
        val map = IntArray(count)
        order.forEachIndexed { newIndex, old -> map[old] = newIndex }
        return map
    }

    /** Old screen index -> new index after removing [removed]; the removed page maps to -1. */
    fun removeMapping(removed: Int, count: Int): IntArray =
        IntArray(count) { i -> when { i < removed -> i; i == removed -> -1; else -> i - 1 } }

    /** Default page after a page move. */
    fun defaultAfterMove(default: Int, from: Int, to: Int, count: Int): Int =
        if (default in 0 until count) moveMapping(from, to, count)[default] else 0

    /** Default page after removing [removed] from [count] pages. */
    fun defaultAfterRemove(default: Int, removed: Int, count: Int): Int = when {
        default == removed -> 0.coerceAtMost(count - 2).coerceAtLeast(0)
        default > removed -> default - 1
        else -> default
    }

    /** The page a released drag settles on, given the scroll position and fling direction. */
    fun settlePage(pos: Float, flingDirection: Int, count: Int, infinite: Boolean): Int {
        val base = floor(pos).toInt()
        val target = when {
            flingDirection > 0 -> base + 1
            flingDirection < 0 -> if (pos - base < 0.0001f) base - 1 else base
            else -> Math.round(pos)
        }
        return if (infinite) target else target.coerceIn(0, maxOf(count - 1, 0))
    }
}
