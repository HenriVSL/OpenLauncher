package org.openlauncher.feed

import org.openlauncher.drawer.DrawerLogic
import org.openlauncher.settings.FeedTransition
import kotlin.math.abs

/** Pure feed rules: swipe recognition, settle decisions, transition transforms and row ranking. */
object FeedLogic {

    /** Distance from the left screen edge (dp) where an edge swipe may start. */
    const val EDGE_DP = 32f

    /** A rightward horizontal swipe past [slop] that is clearly more horizontal than vertical. */
    fun isOpenSwipe(dx: Float, dy: Float, slop: Float): Boolean = dx > slop && dx > abs(dy) * 1.2f

    /** A leftward horizontal swipe on the open feed. */
    fun isCloseSwipe(dx: Float, dy: Float, slop: Float): Boolean = -dx > slop && -dx > abs(dy) * 1.2f

    /** The gesture is not ours once it went vertical or the wrong way. */
    fun abandons(dx: Float, dy: Float, slop: Float, opening: Boolean): Boolean =
        abs(dy) > slop && abs(dy) > abs(dx) || (if (opening) dx < -slop else dx > slop)

    /** Whether a gesture starting at ([x]) on [page] may open the feed. */
    fun mayStart(x: Float, edgePx: Float, page: Int, infiniteScroll: Boolean, edgeSwipe: Boolean): Boolean =
        (page == 0 && !infiniteScroll) || (edgeSwipe && x <= edgePx)

    /**
     * The left-edge strip (left, top, right, bottom) excluded from the system Back gesture so
     * Edge swipe works with gesture navigation: [edgePx] wide, [heightPx] tall, vertically centred.
     */
    fun edgeExclusion(width: Int, height: Int, edgePx: Float, heightPx: Float): IntArray {
        val h = heightPx.toInt().coerceAtMost(height)
        val top = (height - h) / 2
        return intArrayOf(0, top, edgePx.toInt().coerceAtMost(width), top + h)
    }

    /**
     * Fraction of the screen width a drag must travel to commit without a fling. Matches the
     * workspace's page-change threshold so entering and leaving the feed feel like changing pages.
     */
    const val COMMIT_FRACTION = 0.35f

    /**
     * Open (true) or closed after a release at [progress] with horizontal [velocity] (px/s,
     * + = towards open). [startedOpen] is the state the drag began in: the gesture commits once it
     * has travelled [COMMIT_FRACTION] away from that state, in either direction.
     */
    fun settleOpen(progress: Float, velocity: Float, minFling: Float, startedOpen: Boolean): Boolean = when {
        velocity > minFling -> true
        velocity < -minFling -> false
        startedOpen -> progress > 1f - COMMIT_FRACTION
        else -> progress >= COMMIT_FRACTION
    }

    data class Transform(
        val feedTranslationX: Float,
        val feedAlpha: Float,
        /** Home layer translation; non-zero only for the Page transition. */
        val homeTranslationX: Float,
    )

    /** Feed → Transition animation: Page (both move), Slide (feed slides over home), Fade. */
    fun transform(t: FeedTransition, progress: Float, width: Float): Transform {
        val p = progress.coerceIn(0f, 1f)
        return when (t) {
            FeedTransition.PAGE -> Transform(-(1 - p) * width, 1f, p * width)
            FeedTransition.SLIDE -> Transform(-(1 - p) * width, 1f, 0f)
            FeedTransition.FADE -> Transform(0f, p, 0f)
        }
    }

    /** App usage keys from UsageStore, without the shortcut keys ("sc:…"). */
    fun isAppKey(key: String) = !key.startsWith(DrawerLogic.SHORTCUT_PREFIX)

    fun isShortcutKey(key: String) = key.startsWith(DrawerLogic.SHORTCUT_PREFIX)

    /**
     * The first [limit] of [rankedKeys] that resolve through [resolve] (null = uninstalled, hidden
     * or otherwise unavailable), keeping order.
     */
    fun <T> pickResolvable(rankedKeys: List<String>, limit: Int, resolve: (String) -> T?): List<T> {
        if (limit <= 0) return emptyList()
        val out = ArrayList<T>(limit)
        for (k in rankedKeys) {
            if (out.size >= limit) break
            resolve(k)?.let { out += it }
        }
        return out
    }
}
