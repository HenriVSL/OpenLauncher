package org.openlauncher.feed

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.settings.FeedTransition
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.theme.SystemBars
import org.openlauncher.widgets.GridMetrics
import org.openlauncher.widgets.WidgetExtras

/**
 * Hosts the [FeedView] in [container] (a full-screen layer the Launcher stacks between home and
 * the drawer) and drives its reveal from swipes, the FEED action, Back and Home. Also owns the
 * feed's widgets: layout items in [Container.FEED] (order in cellX, height in extras "h"), added
 * through the widget picker and bound with the desktop's AppWidgetHost.
 *
 * Transition animation (Feed settings): Page moves home ([Launcher.homeLayer]) together with the
 * feed, Slide moves only the feed over home, Fade cross-fades the feed in.
 */
class FeedControllerImpl(private val launcher: Launcher, private val container: FrameLayout) : FeedController {

    private companion object {
        /** Height of the left-edge strip taken from the system Back gesture (platform limit 200 dp). */
        const val EDGE_EXCLUSION_DP = 200f
    }

    private val app = launcher.app
    private val prefs = app.prefs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dp = launcher.resources.displayMetrics.density

    /** Everything the page is built from; a change rebuilds the view. */
    private data class Config(
        val enabled: Boolean,
        val night: Boolean,
        val colors: FeedColors,
        val searchBar: Boolean,
        val spacingDp: Int,
        val radiusDp: Int,
        val searchKey: List<Any>,
    )

    private var config: Config? = null
    private var feedView: FeedView? = null
    private val _progress = MutableStateFlow(0f)
    override val progress: StateFlow<Float> = _progress
    private var shown = false
    private var anim: ValueAnimator? = null
    /** Whether the feed covers enough of home to set the system bar tint. */
    private var barsOverFeed = false

    // Declared before init {} (which calls reloadSettings) so they are set when first used.
    // With gesture navigation the system Back gesture owns the left edge, so Edge swipe never
    // reached us. Exclude a strip there (the platform allows up to 200 dp per edge).
    private val edgeLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyEdgeExclusion() }
    private var edgeExcluded = false

    override val isEnabled: Boolean get() = prefs[Prefs.FEED_ENABLED]
    override val isOpen: Boolean get() = _progress.value > 0f
    override val view: View? get() = feedView

    private val transition: FeedTransition get() = prefs[SettingsExtraPrefs.FEED_TRANSITION]
    private val animationsOff: Boolean get() = prefs[Prefs.LF_DISABLE_ANIMATIONS]

    init {
        container.visibility = View.GONE
        SystemBars.setExtraSurface(launcher) { config?.takeIf { barsOverFeed && it.enabled }?.colors?.wantsLightBars }
        reloadSettings()
        scope.launch {
            app.layout.items.map { all -> feedItems(all) }.distinctUntilChanged().collect { feedView?.bindWidgets(it) }
        }
    }

    private fun feedItems(all: List<LayoutItem> = app.layout.items.value): List<LayoutItem> =
        all.filter { it.container == Container.FEED }.sortedWith(compareBy({ it.cellX }, { it.id }))

    // ---- Settings / view lifecycle ----

    override fun reloadSettings() {
        updateEdgeExclusion()
        val enabled = prefs[Prefs.FEED_ENABLED]
        if (!enabled) {
            if (config?.enabled != false) {
                close(false)
                removeView()
                config = Config(false, false, config?.colors ?: dummyColors(), false, 0, 0, emptyList())
            }
            return
        }
        val night = FeedTheming.isNight(launcher, prefs)
        val themed = FeedTheming.themedContext(launcher, night)
        val next = Config(
            enabled = true,
            night = night,
            colors = FeedColors.resolve(themed),
            searchBar = prefs[Prefs.FEED_SEARCH_BAR],
            spacingDp = prefs[Prefs.FEED_WIDGET_SPACING].coerceIn(0, 64),
            // Hosted views take the radius when created, so a change rebuilds the page.
            radiusDp = prefs[Prefs.HOME_WIDGET_RADIUS],
            searchKey = listOf(org.openlauncher.search.SearchBarStyler.styleFor(prefs, org.openlauncher.search.SearchBarStyler.Bar.FEED)),
        )
        val old = config
        config = next
        if (old == next && feedView != null) return
        buildView(themed, next)
    }


    private fun updateEdgeExclusion() {
        val want = prefs[Prefs.FEED_ENABLED] && prefs[Prefs.FEED_EDGE_SWIPE]
        if (want == edgeExcluded) return
        edgeExcluded = want
        val root = launcher.root
        if (want) root.addOnLayoutChangeListener(edgeLayoutListener) else root.removeOnLayoutChangeListener(edgeLayoutListener)
        applyEdgeExclusion()
    }

    private fun applyEdgeExclusion() {
        val root = launcher.root
        val rects = if (edgeExcluded && root.height > 0) {
            val r = FeedLogic.edgeExclusion(root.width, root.height, FeedLogic.EDGE_DP * dp, EDGE_EXCLUSION_DP * dp)
            listOf(android.graphics.Rect(r[0], r[1], r[2], r[3]))
        } else emptyList()
        ViewCompat.setSystemGestureExclusionRects(root, rects)
    }

    private fun dummyColors() = FeedColors(0, 0, 0, 0, 0, 0, 0, 0)

    private fun buildView(themed: android.content.Context, c: Config) {
        val keepProgress = _progress.value
        removeView()
        val v = FeedView(themed, launcher, c.colors, c.searchBar, c.spacingDp, c.radiusDp, ViewListener())
        container.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // A rebuilt page missed the window's last inset dispatch.
        ViewCompat.requestApplyInsets(v)
        feedView = v
        v.bindWidgets(feedItems())
        applyProgress(keepProgress)
        if (barsOverFeed) SystemBars.apply(launcher)
    }

    private fun removeView() {
        feedView?.let {
            it.endModes()
            container.removeView(it)
        }
        feedView = null
    }

    override fun destroy() {
        SystemBars.setExtraSurface(launcher, null)
        launcher.root.removeOnLayoutChangeListener(edgeLayoutListener)
        cancelAnim()
        applyProgress(0f)
        removeView()
        scope.cancel()
    }

    // ---- Widgets ----

    // A class, not a property: buildView runs from init {}, before later properties are set.
    private inner class ViewListener : FeedView.Listener {
        override fun onAddWidget() = showAddWidget()
        override fun onWidgetLongPress(itemId: Long, anchor: View) {
            val item = app.layout.get(itemId) ?: return
            launcher.popup.showForWidget(item, anchor)
        }
        override fun onReordered(ids: List<Long>) = applyOrder(ids)
        override fun onResized(itemId: Long, heightDp: Int) {
            val item = app.layout.get(itemId) ?: return
            if (WidgetExtras.feedHeightDp(item.extras) == heightDp) return
            app.layout.update(item.copy(extras = WidgetExtras.withFeedHeight(item.extras, heightDp)))
        }
    }

    override fun showAddWidget() {
        launcher.widgets.showPicker { info -> addWidget(info) }
    }

    private fun addWidget(info: android.appwidget.AppWidgetProviderInfo) {
        val dm = launcher.resources.displayMetrics
        val grid = GridMetrics.estimate(launcher)
        val heightDp = FeedLayout.initialHeightDp(
            targetCellHeight = if (android.os.Build.VERSION.SDK_INT >= 31) info.targetCellHeight else 0,
            minHeightDp = (info.minHeight / dm.density).toInt(),
            cellHeightDp = (grid.cellHeightPx / dm.density).toInt(),
            maxDp = (dm.heightPixels * 0.9f / dm.density).toInt(),
        )
        val template = LayoutItem(
            type = ItemType.WIDGET,
            container = Container.FEED,
            cellX = FeedLayout.nextOrder(feedItems().map { it.cellX }),
            extras = WidgetExtras.withFeedHeight(null, heightDp),
        )
        launcher.widgets.bindWidget(info, template, GridMetrics.feedWidthDp(launcher), heightDp) { stored ->
            // Show the new widget at the bottom of the page.
            if (stored != null) feedView?.let { v -> v.post { v.scrollToWidget(stored.id) } }
        }
    }

    private fun applyOrder(ids: List<Long>) {
        val byId = feedItems().associateBy { it.id }
        val changed = ids.mapIndexedNotNull { i, id -> byId[id]?.takeIf { it.cellX != i }?.copy(cellX = i) }
        app.layout.updateAll(changed)
    }

    override fun canMoveWidget(itemId: Long, delta: Int): Boolean = FeedLayout.canMove(feedItems().map { it.id }, itemId, delta)

    override fun moveWidget(itemId: Long, delta: Int) {
        val ids = feedItems().map { it.id }
        if (!FeedLayout.canMove(ids, itemId, delta)) return
        applyOrder(FeedLayout.move(ids, itemId, delta))
    }

    override fun startResize(itemId: Long) {
        feedView?.startResize(itemId)
    }

    // ---- Progress / transitions ----

    override fun setProgress(progress: Float) {
        if (!isEnabled) return
        cancelAnim()
        applyProgress(progress)
    }

    private fun applyProgress(p: Float) {
        val v = feedView
        val value = if (v == null) 0f else p.coerceIn(0f, 1f)
        val w = container.width.takeIf { it > 0 } ?: launcher.resources.displayMetrics.widthPixels
        val t = FeedLogic.transform(transition, value, w.toFloat())
        if (v != null) {
            v.translationX = t.feedTranslationX
            v.alpha = t.feedAlpha
        }
        launcher.homeLayer.translationX = t.homeTranslationX
        container.visibility = if (value > 0f) View.VISIBLE else View.GONE
        updateBars(value)
        _progress.value = value
        if (value >= 1f && !shown) onShown()
        if (value <= 0f && shown) onHidden()
    }

    private fun updateBars(p: Float) {
        val over = p >= 0.5f
        if (over == barsOverFeed) return
        barsOverFeed = over
        SystemBars.apply(launcher)
    }

    private fun cancelAnim() {
        anim?.cancel()
        anim = null
    }

    private fun animateTo(target: Float, animate: Boolean) {
        cancelAnim()
        val from = _progress.value
        if (!animate || animationsOff || from == target || !container.isLaidOut) {
            applyProgress(target)
            return
        }
        anim = ValueAnimator.ofFloat(from, target).apply {
            duration = (120 + 200 * kotlin.math.abs(target - from)).toLong()
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { applyProgress(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    // A finished animator must not linger in [anim]: the swipe-in tracker and
                    // toggle() treat a non-null [anim] as "still animating" and ignore input.
                    if (anim === animation) anim = null
                    if (!cancelled) applyProgress(target)
                }
            })
            start()
        }
    }

    override fun settle(velocityX: Float) =
        settleWith(velocityX, ViewConfiguration.get(launcher).scaledMinimumFlingVelocity * 3f, startedOpen = _progress.value >= 0.5f)

    private fun settleWith(velocityX: Float, minFling: Float, startedOpen: Boolean) {
        animateTo(if (FeedLogic.settleOpen(_progress.value, velocityX, minFling, startedOpen)) 1f else 0f, true)
    }

    override fun open(animate: Boolean) {
        if (!isEnabled) return
        if (feedView == null) reloadSettings()
        if (feedView == null) return
        animateTo(1f, animate)
    }

    override fun close(animate: Boolean) {
        if (_progress.value <= 0f && anim == null) return
        animateTo(0f, animate)
    }

    override fun toggle(): Boolean {
        if (!isEnabled) return false
        if (isOpen && anim == null) close() else open()
        return true
    }

    override fun onBackPressed(): Boolean {
        if (!isOpen) return false
        if (feedView?.isResizing == true) {
            feedView?.endResize()
            return true
        }
        close()
        return true
    }

    override fun onShown() {
        if (shown) return
        shown = true
        // Follow-system theme may have flipped while hidden (uiMode changes don't touch prefs).
        val c = config
        if (c != null && c.enabled && FeedTheming.isNight(launcher, prefs) != c.night) {
            reloadSettings()
        }
        // Show keyboard only applies with the feed's search bar.
        if (prefs[Prefs.FEED_SHOW_KEYBOARD] && prefs[Prefs.FEED_SEARCH_BAR]) launcher.search.open()
    }

    override fun onHidden() {
        if (!shown) return
        shown = false
        feedView?.endModes()
        feedView?.scrollToTop()
    }

    // ---- Swipe gestures (Launcher.dispatchTouchEvent hook) ----
    //
    // Both directions are recognised here from the raw touch stream: a rightward swipe on home
    // opens the feed, a leftward swipe on the open feed closes it. Doing the close here too (not
    // inside the feed's vertical scroller, which grabs any gesture that drifts a few pixels
    // vertically) keeps leaving the feed as easy as entering it.

    private val slop = ViewConfiguration.get(launcher).scaledTouchSlop.toFloat()
    private val minFling = ViewConfiguration.get(launcher).scaledMinimumFlingVelocity * 3f
    private var tracking = false
    private var dragging = false
    /** Direction of the tracked gesture: true = closing an open feed, false = opening. */
    private var closing = false
    private var downX = 0f
    private var downY = 0f
    private var originX = 0f
    private var velocity: VelocityTracker? = null

    private fun homeIsTop(): Boolean = with(launcher) {
        !drawer.isOpen && !search.isOpen && !popup.isShowing && !folders.isOpen &&
            !widgets.isSheetShowing && !home.isInEditMode && !drag.isDragging
    }

    /** Nothing (drawer, search, popup, folder, drag) is covering the open feed. */
    private fun feedIsTop(): Boolean = with(launcher) {
        !drawer.isOpen && !search.isOpen && !popup.isShowing && !folders.isOpen && !drag.isDragging &&
            !widgets.isSheetShowing && feedView?.isBusy != true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                downX = ev.rawX; downY = ev.rawY
                val view = feedView
                val idle = isEnabled && anim == null && view != null
                closing = idle && _progress.value >= 1f
                tracking = when {
                    !idle -> false
                    closing -> feedIsTop() && !view!!.startsOnHorizontalScroller(ev.rawX, ev.rawY)
                    else -> !isOpen && homeIsTop() &&
                        FeedLogic.mayStart(ev.rawX, FeedLogic.EDGE_DP * dp, launcher.home.currentPage, prefs[Prefs.HOME_INFINITE_SCROLL], prefs[Prefs.FEED_EDGE_SWIPE])
                }
                velocity?.recycle()
                velocity = if (tracking) VelocityTracker.obtain().also { it.addMovement(ev) } else null
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                // A long-press popup, widget drag or resize took over this gesture.
                if (!dragging && closing && (launcher.popup.isShowing || feedView?.isBusy == true)) {
                    tracking = false
                    return false
                }
                velocity?.addMovement(ev)
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (!dragging) {
                    val recognised = if (closing) FeedLogic.isCloseSwipe(dx, dy, slop) else FeedLogic.isOpenSwipe(dx, dy, slop)
                    when {
                        ev.pointerCount > 1 -> { tracking = false; return false }
                        recognised -> {
                            dragging = true
                            originX = ev.rawX
                            cancelAnim()
                            cancelUnderlying(ev)
                        }
                        FeedLogic.abandons(dx, dy, slop, opening = !closing) -> { tracking = false; return false }
                        else -> return false
                    }
                }
                val w = container.width.toFloat().coerceAtLeast(1f)
                val start = if (closing) 1f else 0f
                applyProgress((start + (ev.rawX - originX) / w).coerceIn(0f, 1f))
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (dragging) return true
                tracking = false
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = dragging
                var vx = 0f
                if (was && ev.actionMasked == MotionEvent.ACTION_UP) velocity?.let { it.computeCurrentVelocity(1000); vx = it.xVelocity }
                tracking = false
                dragging = false
                velocity?.recycle()
                velocity = null
                if (was) settleWith(vx, minFling, startedOpen = closing)
                return was
            }
        }
        return dragging
    }

    /** Ends the gesture for home (workspace paging, gesture detection, long-press) underneath. */
    private fun cancelUnderlying(ev: MotionEvent) {
        val cancel = MotionEvent.obtain(ev)
        cancel.action = MotionEvent.ACTION_CANCEL
        launcher.window.superDispatchTouchEvent(cancel)
        cancel.recycle()
    }
}
