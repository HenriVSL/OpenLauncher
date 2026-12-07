package org.openlauncher.feed

import android.view.MotionEvent
import android.view.View
import kotlinx.coroutines.flow.StateFlow

/**
 * The feed page (DESIGN.md → Feed page): an optional page left of the first home page holding a
 * vertical column of app widgets, with an optional search bar on top.
 *
 * [FeedControllerImpl] hosts the page itself in a layer above home and drives the swipe:
 *  - from page 0 a rightward swipe pulls the feed in ("Show before first page");
 *  - with Edge swipe on, a swipe starting at the left screen edge pulls it in on any page;
 *  - a leftward swipe on the feed, Back, or Home closes it.
 * Hosts that prefer to scroll it as a real page can instead drive [setProgress]/[settle].
 */
interface FeedController {
    /** Feed → Show before first page. */
    val isEnabled: Boolean
    /** True while the feed is (even partly) on screen. */
    val isOpen: Boolean
    /** The page view, or null while the feed is disabled. */
    val view: View?
    /** 0 = hidden … 1 = fully shown; follows the finger during swipes (for transition effects). */
    val progress: StateFlow<Float>

    fun open(animate: Boolean = true)
    fun close(animate: Boolean = true)
    /** The FEED launcher action. Returns false when the feed is disabled. */
    fun toggle(): Boolean

    /** Returns true when it consumed Back (closing the feed). */
    fun onBackPressed(): Boolean
    /** Re-reads feed settings; cheap when nothing feed-related changed. */
    fun reloadSettings()

    /**
     * Launcher.dispatchTouchEvent hook, called before normal dispatch (after the drag
     * interceptor). Returns true while the feed owns the gesture; the views underneath then
     * receive ACTION_CANCEL once and nothing more until the next ACTION_DOWN.
     */
    fun dispatchTouchEvent(ev: MotionEvent): Boolean

    /** Manual driving: sets the reveal fraction (0…1) without animating. */
    fun setProgress(progress: Float)
    /** Manual driving: animates to open or closed from the current progress and fling velocity (px/s, + = rightwards). */
    fun settle(velocityX: Float)

    /** Called by the host when the feed became fully visible / fully hidden (also invoked internally). */
    fun onShown()
    fun onHidden()

    /** Add widget: the widget picker; the chosen widget is bound and appended to the feed. */
    fun showAddWidget()
    /** Whether the feed widget [itemId] can move by [delta] (−1 up, +1 down). */
    fun canMoveWidget(itemId: Long, delta: Int): Boolean
    fun moveWidget(itemId: Long, delta: Int)
    /** Shows the resize frame (bottom handle) on the feed widget [itemId]. */
    fun startResize(itemId: Long)

    fun destroy()
}
