package org.openlauncher.feed

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.model.LayoutItem
import org.openlauncher.search.SearchBarStyler
import org.openlauncher.ui.SearchBarView
import org.openlauncher.widgets.GridMetrics
import org.openlauncher.widgets.WidgetExtras
import kotlin.math.roundToInt

/**
 * The feed page (DESIGN.md → Feed page): an optional search bar, a vertical column of app widgets
 * and the Add widget button, in a vertical scroller. [context] is the feed-themed context (see
 * [FeedTheming.themedContext]); [launcher] creates the widget views and runs popups and search.
 *
 * The leftward close swipe is recognised by [FeedControllerImpl] from the raw touch stream, the
 * same way as the opening swipe, so neither the scroller nor the widgets can swallow it.
 */
@SuppressLint("ViewConstructor")
class FeedView(
    context: Context,
    private val launcher: Launcher,
    val colors: FeedColors,
    showSearchBar: Boolean,
    private val spacingDp: Int,
    /** Home screen → Widget corner radius. */
    private val radiusDp: Int,
    private val listener: Listener,
) : FrameLayout(context) {

    interface Listener {
        fun onAddWidget()
        fun onWidgetLongPress(itemId: Long, anchor: View)
        /** The user dragged widgets into a new order (item ids, top to bottom). */
        fun onReordered(ids: List<Long>)
        fun onResized(itemId: Long, heightDp: Int)
    }

    private val dp = resources.displayMetrics.density
    private val scroll = NestedScrollView(context)
    private val content = LinearLayout(context)
    val searchBar: SearchBarView? = if (showSearchBar) SearchBarView(context) else null
    private val widgetsBox = LinearLayout(context)
    private val empty = TextView(context)
    private val addButton = pill(R.drawable.feed_ic_add, R.string.feed_add_widget) { listener.onAddWidget() }

    /** Frames by item id, in display order. */
    private val frames = LinkedHashMap<Long, FeedWidgetFrame>()
    private var items: List<LayoutItem> = emptyList()

    init {
        background = ColorDrawable(colors.background)
        content.orientation = LinearLayout.VERTICAL
        val side = px(GridMetrics.FEED_SIDE_PADDING_DP)
        content.setPadding(side, side, side, side)

        searchBar?.let { bar ->
            // Feed colours first (they follow the feed's light/dark theme), then the Feed bar's own
            // radius, logo, right-hand icon and search interface.
            bar.surfaceColor = colors.searchBarSurface
            bar.hint.setTextColor(colors.searchBarText)
            bar.iconColor = colors.searchBarIcon
            SearchBarStyler.apply(bar, launcher, SearchBarStyler.Bar.FEED, colors = false)
            content.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(16) })
        }

        widgetsBox.orientation = LinearLayout.VERTICAL
        // A dragged widget may move past the column's ends while reordering.
        widgetsBox.clipChildren = false
        content.addView(widgetsBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        empty.apply {
            setText(R.string.feed_empty)
            setTextColor(colors.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(px(24), px(48), px(24), px(16))
        }
        content.addView(empty, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        content.addView(addButton, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = px(16)
        })

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(scroll, LayoutParams(MATCH_PARENT, MATCH_PARENT))

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            content.setPadding(side + bars.left, side + bars.top, side + bars.right, side + bars.bottom)
            insets
        }
        // Swallow taps on empty feed space so they never reach home underneath.
        isClickable = true
        updateEmpty()
    }

    private fun px(v: Int) = (v * dp).roundToInt()

    private fun pill(icon: Int, label: Int, onClick: (View) -> Unit) = TextView(context).apply {
        setText(label)
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER_VERTICAL
        val d = ContextCompat.getDrawable(context, icon)?.mutate()
        d?.setTintList(ColorStateList.valueOf(colors.accent))
        d?.setBounds(0, 0, px(18), px(18))
        setCompoundDrawablesRelative(d, null, null, null)
        compoundDrawablePadding = px(8)
        setPadding(px(16), px(10), px(18), px(10))
        background = GradientDrawable().apply { cornerRadius = 100 * dp; setColor(this@FeedView.colors.buttonBackground) }
        setOnClickListener(onClick)
    }

    private fun updateEmpty() {
        empty.visibility = if (frames.isEmpty()) VISIBLE else GONE
    }

    fun scrollToTop() = scroll.scrollTo(0, 0)

    /** Scrolls so the widget [itemId] is fully visible (after adding it). */
    fun scrollToWidget(itemId: Long) {
        val f = frames[itemId] ?: return
        val top = widgetsBox.top + f.top
        val bottom = widgetsBox.top + f.bottom
        val visible = scroll.height - scroll.paddingTop - scroll.paddingBottom
        val y = when {
            bottom - scroll.scrollY > visible -> bottom - visible + px(24)
            top < scroll.scrollY -> top
            else -> return
        }
        scroll.smoothScrollTo(0, y.coerceAtLeast(0))
    }

    // ---- Widgets ----

    /** Height of [item] in px (extras "h" in dp, or the default for items without one). */
    private fun heightPx(item: LayoutItem): Int =
        px(WidgetExtras.feedHeightDp(item.extras).takeIf { it > 0 } ?: FeedLayout.DEFAULT_HEIGHT_DP)

    /** What a hosted view depends on; a resize or reorder keeps the view. */
    private fun viewKey(item: LayoutItem): Any = Triple(item.type, item.appWidgetId, WidgetExtras.withoutFeedHeight(item.extras))

    /** Shows [list] (the feed items, top to bottom), reusing hosted views that are still valid. */
    fun bindWidgets(list: List<LayoutItem>) {
        if (reorder != null) endReorder(commit = false)
        items = list
        val ids = list.map { it.id }.toSet()
        resizingFrame?.let { if (it.itemId !in ids) endResize() }
        val gone = frames.keys.filter { it !in ids }
        for (id in gone) frames.remove(id)?.let { widgetsBox.removeView(it) }

        val ordered = ArrayList<FeedWidgetFrame>(list.size)
        for (item in list) {
            val key = viewKey(item)
            val frame = frames[item.id]?.takeIf { it.viewKey == key } ?: newFrame(item, key).also { fresh ->
                frames.remove(item.id)?.let { widgetsBox.removeView(it) }
            }
            frames[item.id] = frame
            ordered += frame
        }
        // Re-add only when the order differs: removing a hosted view detaches it for nothing.
        val current = (0 until widgetsBox.childCount).map { widgetsBox.getChildAt(it) }
        if (current != ordered) {
            widgetsBox.removeAllViews()
            for (f in ordered) widgetsBox.addView(f)
        }
        frames.clear()
        for (f in ordered) frames[f.itemId] = f
        for ((i, item) in list.withIndex()) {
            val f = ordered[i]
            val lp = (f.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(MATCH_PARENT, 0)
            val h = heightPx(item)
            val top = if (i == 0) 0 else px(spacingDp)
            // A frame being resized keeps the height under the finger.
            if (lp.height != h && f !== resizingFrame || lp.topMargin != top) {
                if (f !== resizingFrame) lp.height = h
                lp.topMargin = top
                f.layoutParams = lp
            }
        }
        updateEmpty()
    }

    private fun newFrame(item: LayoutItem, key: Any): FeedWidgetFrame {
        val frame = FeedWidgetFrame(context, item.id, frameCallbacks, colors.accent, radiusDp)
        frame.viewKey = key
        val v = launcher.widgets.createWidgetView(item)
        frame.addView(v, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        frame.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, heightPx(item))
        return frame
    }

    private val frameCallbacks = object : FeedWidgetFrame.Callbacks {
        override fun onLongPress(frame: FeedWidgetFrame) = listener.onWidgetLongPress(frame.itemId, frame)
        override fun onReorderStart(frame: FeedWidgetFrame, rawY: Float) = startReorder(frame, rawY)
        override fun onReorderMove(rawY: Float) = moveReorder(rawY)
        override fun onReorderEnd() = endReorder(commit = true)
        override fun onResize(frame: FeedWidgetFrame, heightPx: Int, done: Boolean) = resize(frame, heightPx, done)
        override fun onResizeEnd() = endResize()
    }

    /** True while a widget is being dragged or resized: the feed's close swipe stays out of it. */
    val isBusy: Boolean get() = reorder != null || resizingFrame != null

    // ---- Resize ----

    private var resizingFrame: FeedWidgetFrame? = null

    fun startResize(itemId: Long): Boolean {
        val f = frames[itemId] ?: return false
        endResize()
        resizingFrame = f
        f.resizing = true
        // Bring the handle on screen.
        f.post {
            val bottom = f.bottom + widgetsBox.top - scroll.scrollY
            if (bottom > scroll.height - px(24)) scroll.smoothScrollBy(0, bottom - scroll.height + px(48))
        }
        return true
    }

    fun endResize() {
        val f = resizingFrame ?: return
        resizingFrame = null
        f.resizing = false
    }

    val isResizing: Boolean get() = resizingFrame != null

    private val maxHeightPx: Int get() = (resources.displayMetrics.heightPixels * 0.9f).toInt()

    private fun resize(frame: FeedWidgetFrame, heightPx: Int, done: Boolean) {
        val maxDp = (maxHeightPx / dp).toInt()
        val hDp = FeedLayout.clampHeight((heightPx / dp).roundToInt(), maxDp)
        val lp = frame.layoutParams
        val h = px(hDp)
        if (lp.height != h) {
            lp.height = h
            frame.layoutParams = lp
        }
        if (done) listener.onResized(frame.itemId, hDp)
    }

    /** A touch outside the frame being resized ends resizing (and is swallowed). */
    private var swallowGesture = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            swallowGesture = false
            val f = resizingFrame
            if (f != null && !hits(f, ev.rawX, ev.rawY)) {
                endResize()
                swallowGesture = true
            }
        }
        if (swallowGesture) return true
        return super.dispatchTouchEvent(ev)
    }

    private val loc = IntArray(2)
    private fun hits(v: View, rawX: Float, rawY: Float): Boolean {
        v.getLocationOnScreen(loc)
        return rawX >= loc[0] && rawX < loc[0] + v.width && rawY >= loc[1] && rawY < loc[1] + v.height
    }

    // ---- Drag to reorder ----

    private class Reorder(
        val frame: FeedWidgetFrame,
        val order: List<FeedWidgetFrame>,
        val from: Int,
        val tops: List<Int>,
        val heights: List<Int>,
        val startRawY: Float,
        val startScrollY: Int,
    ) {
        var to = from
        var lastRawY = startRawY
    }

    private var reorder: Reorder? = null

    private val autoScroll = object : Runnable {
        override fun run() {
            val r = reorder ?: return
            val edge = px(72)
            scroll.getLocationOnScreen(loc)
            val top = loc[1] + px(24)
            val bottom = loc[1] + scroll.height - px(24)
            val step = when {
                r.lastRawY < top + edge -> -px(12)
                r.lastRawY > bottom - edge -> px(12)
                else -> 0
            }
            if (step != 0 && scroll.canScrollVertically(if (step > 0) 1 else -1)) {
                scroll.scrollBy(0, step)
                applyReorder(r)
            }
            postOnAnimation(this)
        }
    }

    private fun startReorder(frame: FeedWidgetFrame, rawY: Float) {
        launcher.popup.dismiss()
        endResize()
        val order = (0 until widgetsBox.childCount).map { widgetsBox.getChildAt(it) as FeedWidgetFrame }
        val from = order.indexOf(frame)
        if (from < 0 || order.size < 2) return
        val r = Reorder(frame, order, from, order.map { it.top }, order.map { it.height }, rawY, scroll.scrollY)
        reorder = r
        frame.animate().cancel()
        // Lift it above its neighbours without a shadow: the frame has no background, so the
        // shadow would be a box around the widget's transparent padding.
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            frame.outlineAmbientShadowColor = 0
            frame.outlineSpotShadowColor = 0
        }
        frame.translationZ = 8 * dp
        frame.animate().scaleX(1.03f).scaleY(1.03f).alpha(0.9f).setDuration(120).start()
        postOnAnimation(autoScroll)
    }

    private fun moveReorder(rawY: Float) {
        val r = reorder ?: return
        r.lastRawY = rawY
        applyReorder(r)
    }

    private fun applyReorder(r: Reorder) {
        val dy = r.lastRawY - r.startRawY + (scroll.scrollY - r.startScrollY)
        r.frame.translationY = dy
        val center = r.tops[r.from] + dy + r.heights[r.from] / 2f
        val to = FeedLayout.dropIndex(r.tops, r.heights, r.from, center)
        if (to == r.to) return
        r.to = to
        val slot = r.heights[r.from] + px(spacingDp)
        for ((i, f) in r.order.withIndex()) {
            if (i == r.from) continue
            f.animate().translationY(FeedLayout.shiftFor(i, r.from, to, slot).toFloat()).setDuration(150).start()
        }
    }

    private fun endReorder(commit: Boolean) {
        val r = reorder ?: return
        reorder = null
        removeCallbacks(autoScroll)
        for (f in r.order) {
            f.animate().cancel()
            f.translationY = 0f
        }
        r.frame.translationZ = 0f
        r.frame.scaleX = 1f
        r.frame.scaleY = 1f
        r.frame.alpha = 1f
        if (commit && r.to != r.from) {
            val ids = FeedLayout.reorder(r.order.map { it.itemId }, r.from, r.to)
            // Show the new order now; the layout update that follows then finds it in place.
            widgetsBox.removeView(r.frame)
            widgetsBox.addView(r.frame, r.to)
            for (i in 0 until widgetsBox.childCount) {
                val f = widgetsBox.getChildAt(i)
                val lp = f.layoutParams as LinearLayout.LayoutParams
                lp.topMargin = if (i == 0) 0 else px(spacingDp)
                f.layoutParams = lp
            }
            listener.onReordered(ids)
        }
    }

    /** Ends resize and drag modes (the feed is closing or being rebuilt). */
    fun endModes() {
        endResize()
        endReorder(commit = false)
    }

    // ---- Close swipe support ----

    /**
     * Whether a touch at raw ([rawX], [rawY]) lands on something that scrolls horizontally (a
     * horizontally scrolling widget). Such views scroll themselves, so the controller doesn't treat
     * a leftward swipe that starts there as closing the feed.
     */
    fun startsOnHorizontalScroller(rawX: Float, rawY: Float): Boolean =
        scrollsHorizontally(this, rawX, rawY)

    private fun scrollsHorizontally(v: View, rawX: Float, rawY: Float): Boolean {
        if (v !== this && (v.canScrollHorizontally(1) || v.canScrollHorizontally(-1))) return true
        if (v is ViewGroup) {
            for (i in v.childCount - 1 downTo 0) {
                val c = v.getChildAt(i)
                if (c.visibility == VISIBLE && hits(c, rawX, rawY) && scrollsHorizontally(c, rawX, rawY)) return true
            }
        }
        return false
    }
}
