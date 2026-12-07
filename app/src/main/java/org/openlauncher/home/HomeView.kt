package org.openlauncher.home

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import org.openlauncher.actions.Gesture
import org.openlauncher.data.PageIndicatorStyle
import org.openlauncher.data.PaddingStep
import org.openlauncher.data.SearchBarPlacement
import org.openlauncher.model.LayoutItem
import org.openlauncher.ui.SearchBarView
import kotlin.math.abs

/**
 * Root of the home layer: workspace, page indicator, dock (+ background), desktop search bar,
 * shadows and the edit mode bar. Lays them out edge to edge from window insets and detects
 * gestures on empty desktop space (feeding [GestureClassifier]).
 */
class HomeView(context: Context) : ViewGroup(context) {

    interface Callbacks {
        fun onGesture(gesture: Gesture)
        /** A vertical swipe that started on an item; return true when the item handled it. */
        fun onItemSwipe(item: LayoutItem, up: Boolean): Boolean
        fun onEmptyLongPress()
        val gesturesEnabled: Boolean
    }

    var callbacks: Callbacks? = null
    private val dp = resources.displayMetrics.density

    val workspace = Workspace(context)
    val indicator = PageIndicatorView(context)
    val dock = PagedView(context)
    val dockBackground = View(context)
    val searchBar = SearchBarView(context)
    private val shadowTop = View(context)
    private val shadowBottom = View(context)
    val editBar = EditModeBar(context)

    /**
     * Zero-height marker at the top of whatever covers the bottom of the screen (dock, search bar,
     * page indicator, or the widget sheet in edit mode). The undo bar anchors to it so it never
     * covers the dock.
     */
    val undoAnchor = View(context)

    var config: HomeConfig? = null
        set(value) { field = value; applyConfig(); requestLayout() }

    /** Dock hidden by the toggle-dock action (or by default in overlay mode). */
    var dockHidden = false
        set(value) { field = value; requestLayout() }

    var editMode = false
        private set

    // Insets
    var insetTop = 0; private set
    var insetBottom = 0; private set
    private var insetLeft = 0
    private var insetRight = 0

    init {
        clipChildren = false
        addView(shadowTop)
        addView(shadowBottom)
        addView(workspace)
        addView(dockBackground)
        addView(dock)
        addView(indicator)
        addView(searchBar)
        addView(editBar)
        addView(undoAnchor)
        editBar.visibility = GONE
        shadowTop.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x50000000, 0x00000000))
        shadowBottom.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x50000000, 0x00000000))
        searchBar.setOnTouchListener { _, ev -> if (ev.actionMasked == MotionEvent.ACTION_DOWN) touchedSomething = true; false }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val bars = if (android.os.Build.VERSION.SDK_INT >= 30) {
            // Ignoring visibility keeps the layout stable when the status bar is hidden on home.
            val b = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
            val c = insets.getInsets(WindowInsets.Type.displayCutout())
            intArrayOf(maxOf(b.left, c.left), maxOf(b.top, c.top), maxOf(b.right, c.right), maxOf(b.bottom, c.bottom))
        } else {
            @Suppress("DEPRECATION")
            intArrayOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
        insetLeft = bars[0]; insetTop = bars[1]; insetRight = bars[2]; insetBottom = bars[3]
        requestLayout()
        return insets
    }

    private fun applyConfig() {
        val c = config ?: return
        val showShadow = c.showShadow
        shadowTop.visibility = if (showShadow) VISIBLE else GONE
        shadowBottom.visibility = if (showShadow) VISIBLE else GONE
        indicator.style = c.indicator
        searchBar.cornerRadiusDp = c.searchRadius
        dockBackground.background = GradientDrawable().apply {
            setColor(c.dockBgColor)
            val r = c.dockRadii.map { it * dp }
            cornerRadii = floatArrayOf(r[0], r[0], r[1], r[1], r[2], r[2], r[3], r[3])
        }
    }

    val searchBarInDock: Boolean
        get() = config?.searchPlacement == SearchBarPlacement.DOCK_ABOVE || config?.searchPlacement == SearchBarPlacement.DOCK_BELOW
    val searchBarPersistent: Boolean get() = config?.searchPlacement == SearchBarPlacement.PERSISTENT

    /** Height of one dock row (or width of the dock column in landscape). */
    fun dockRowHeight(c: HomeConfig): Int {
        val icon = 48 * dp * c.effectiveDockIconSize / 100
        val label = if (c.dockLabels) 20 * dp else 0f
        val pad = HomeConfig.paddingDp(c.dockPaddingV, 12) * dp
        return (icon + label + pad + 8 * dp).toInt()
    }

    private val dockVisible: Boolean get() = config?.dockEnabled == true && !dockHidden

    /** Phone in landscape: the dock becomes a column at the side instead of a squat bottom row. */
    var sideDock = false
        private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        layoutChildren(w, h, measureOnly = true)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        layoutChildren(r - l, b - t, measureOnly = false)
    }

    /** Workspace bounds (in this view) at the last layout, used to place edit mode cards. */
    var workspaceTop = 0; private set
    var workspaceBottom = 0; private set

    private fun place(v: View, l: Int, t: Int, r: Int, b: Int, measureOnly: Boolean) {
        val w = (r - l).coerceAtLeast(0)
        val h = (b - t).coerceAtLeast(0)
        if (measureOnly) {
            v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        } else {
            v.layout(l, t, l + w, t + h)
        }
    }

    private fun layoutChildren(w: Int, h: Int, measureOnly: Boolean) {
        val c = config ?: return
        val landscape = w > h
        sideDock = landscape && minOf(w, h) < 600 * dp && c.dockEnabled
        val left = insetLeft
        var right = w - insetRight
        var bottom = h - insetBottom
        // Landscape phones have little height: a slimmer search bar.
        val searchH = ((if (landscape) 52 else 64) * dp).toInt()
        val barSide = (16 * dp).toInt()
        val indicatorH = (if (c.indicator == PageIndicatorStyle.NONE) 8 else if (landscape) 14 else 20) * dp

        val searchShown = searchBarInDock || searchBarPersistent
        searchBar.visibility = if (searchShown && !editMode) VISIBLE else GONE
        val dockPages = dock.pages()
        dockPages.forEach { it.vertical = sideDock }
        // -1 = AUTO, resolved per layout below.
        val dockPadH = HomeConfig.paddingDp(c.dockPaddingH, -1).let { if (it >= 0) it * dp else -1f }

        val dockTop: Int
        if (sideDock) {
            // Dock column on the right; the search bar and indicator stay under the workspace.
            val colW = dockRowHeight(c).coerceAtMost(w / 5)
            val dockLeft = right - colW
            val pad = (if (dockPadH >= 0f) dockPadH else 8 * dp).toInt()
            dockPages.forEach { it.setPadding(0, pad, 0, pad) }
            place(dock, dockLeft, insetTop, right, h - insetBottom, measureOnly)
            if (!measureOnly) dock.visibility = if (dockVisible && !editMode) VISIBLE else GONE
            val bgInset = (h * c.dockBgPaddingPct / 100f / 2f).toInt()
            val bgRight = if (c.dockBgBehindNav) w else right
            place(dockBackground, dockLeft, insetTop + bgInset, bgRight, h - insetBottom - bgInset, measureOnly)
            dockBackground.visibility = if (c.dockBackground && dockVisible && !editMode) VISIBLE else GONE
            if (!c.dockOverlay && !dockHidden) right = dockLeft
            if (searchBarInDock) {
                place(searchBar, left + barSide, bottom - searchH + (6 * dp).toInt(), right - barSide, bottom - (6 * dp).toInt(), measureOnly)
                bottom -= searchH
            }
            dockTop = bottom
        } else {
            // Bottom stack: [search below] [dock] [search above] [indicator]
            if (c.searchPlacement == SearchBarPlacement.DOCK_BELOW) {
                place(searchBar, left + barSide, bottom - searchH + (8 * dp).toInt(), right - barSide, bottom - (8 * dp).toInt(), measureOnly)
                bottom -= searchH
            }
            // Never let the dock eat more than a fifth of the height (landscape tablets, huge icons).
            val dockH = if (c.dockEnabled) dockRowHeight(c).coerceAtMost(h / 5) else 0
            dockTop = bottom - dockH
            val padPx = if (dockPadH >= 0f) dockPadH.toInt() else autoDockPadding(c, right - left, h)
            dockPages.forEach { it.setPadding(padPx, 0, padPx, 0) }
            place(dock, left, dockTop, right, bottom, measureOnly)
            if (!measureOnly) dock.visibility = if (dockVisible && !editMode) VISIBLE else GONE
            // Dock background panel, inset by the configured padding percentage.
            val bgInset = (w * c.dockBgPaddingPct / 100f / 2f).toInt()
            val bgBottom = if (c.dockBgBehindNav) h else bottom
            place(dockBackground, left + bgInset, dockTop, right - bgInset, bgBottom, measureOnly)
            dockBackground.visibility = if (c.dockBackground && dockVisible && !editMode) VISIBLE else GONE
            // In overlay mode the dock is drawn over the page instead of taking space.
            if (!c.dockOverlay && !dockHidden) bottom = dockTop
            if (c.searchPlacement == SearchBarPlacement.DOCK_ABOVE) {
                place(searchBar, left + barSide, bottom - searchH + (8 * dp).toInt(), right - barSide, bottom - (8 * dp).toInt(), measureOnly)
                bottom -= searchH
            }
        }
        place(indicator, left, (bottom - indicatorH).toInt(), right, bottom, measureOnly)
        indicator.visibility = if (editMode) INVISIBLE else VISIBLE
        bottom -= indicatorH.toInt()

        var top = insetTop
        if (c.searchPlacement == SearchBarPlacement.PERSISTENT) {
            place(searchBar, left + barSide, top + (8 * dp).toInt(), right - barSide, top + searchH - (8 * dp).toInt(), measureOnly)
            top += searchH
        }
        workspaceTop = top
        workspaceBottom = bottom
        val ph = workspacePadding(c.paddingH, horizontal = true, right - left, bottom - top, c)
        val pv = workspacePadding(c.paddingV, horizontal = false, right - left, bottom - top, c)
        workspace.pages.forEach { it.setPadding(ph, pv, ph, pv) }
        place(workspace, left, top, right, bottom, measureOnly)
        if (!measureOnly) capDockIcons(c)

        place(shadowTop, 0, 0, w, insetTop + (56 * dp).toInt(), measureOnly)
        place(shadowBottom, 0, h - insetBottom - (120 * dp).toInt(), w, h, measureOnly)
        place(editBar, left, insetTop, right, insetTop + (64 * dp).toInt(), measureOnly)
        val anchorY = if (editMode) editSheetTop(h) else minOf(bottom + indicatorH.toInt(), dockTop)
        place(undoAnchor, left, anchorY, right, anchorY, measureOnly)
    }

    /**
     * Desktop padding in px. AUTO evens out lopsided cells: very wide cells (landscape) get side
     * padding, very tall ones get top/bottom padding, otherwise a small margin.
     */
    private fun workspacePadding(step: PaddingStep, horizontal: Boolean, w: Int, h: Int, c: HomeConfig): Int {
        if (step != PaddingStep.AUTO) return (HomeConfig.paddingDp(step, 0) * dp).toInt()
        return HomeLayoutMath.autoPadding(horizontal, w.toFloat(), h.toFloat(), c.columns, c.rows, dp).toInt()
    }

    /** Dock AUTO side padding: dock slots as wide as desktop cells, so icons line up with columns. */
    private fun autoDockPadding(c: HomeConfig, w: Int, h: Int): Int {
        val ph = workspacePadding(c.paddingH, true, w, (h - insetTop - insetBottom).coerceAtLeast(1), c)
        return HomeLayoutMath.dockSidePadding(w.toFloat(), ph.toFloat(), c.columns, c.dockIcons).toInt()
    }

    /**
     * Drop targets (Look & feel): shrink the desktop towards the bottom so the targets at the top
     * do not sit over the first row.
     */
    /**
     * Drop-target zoom. [onFrame] runs on every animation frame (and once when not animating) so
     * the drag can re-resolve its drop preview against the zoomed geometry while the finger rests.
     */
    fun setDragZoom(on: Boolean, animate: Boolean, onFrame: (() -> Unit)? = null) {
        val ws = workspace
        val wsH = ws.height.toFloat()
        if (wsH <= 0f) return
        val need = (insetTop + 64 * dp - workspaceTop).coerceAtLeast(24 * dp)
        val target = if (on) (1f - need / wsH).coerceIn(0.8f, 0.96f) else 1f
        ws.pivotX = ws.width / 2f
        ws.pivotY = wsH
        ws.animate().cancel()
        if (animate) {
            ws.animate().scaleX(target).scaleY(target).setDuration(200)
                .setUpdateListener(onFrame?.let { f -> android.animation.ValueAnimator.AnimatorUpdateListener { f() } })
                .start()
        } else {
            ws.scaleX = target; ws.scaleY = target
            onFrame?.invoke()
        }
    }

    /** Dock icons that match the desktop size never come out larger than the fitted desktop icons. */
    private fun capDockIcons(c: HomeConfig) {
        val page = workspace.pages.firstOrNull()
        val base = (48 * dp).toInt()
        val cap = if (c.dockIconSize < 0 && page != null && page.width > 0) {
            page.fittedIconPx(base * c.iconSize / 100, c.labels)
        } else Int.MAX_VALUE
        dock.pages().forEach { it.iconCapPx = cap }
    }

    /**
     * Top of the edit mode widget sheet in this view: the sheet (widgets package) peeks at 42% of
     * displayMetrics.heightPixels, which on edge-to-edge devices is less than this view's height.
     */
    fun editSheetTop(h: Int = height): Int = h - (resources.displayMetrics.heightPixels * 0.42f).toInt()

    fun setEditMode(on: Boolean) {
        editMode = on
        editBar.visibility = if (on) VISIBLE else GONE
        requestLayout()
    }

    // ---- Gesture detection on empty space ----

    private val vc = ViewConfiguration.get(context)
    private val slop = vc.scaledTouchSlop
    val classifier = GestureClassifier(
        GestureClassifier.Config(
            touchSlop = slop.toFloat(),
            swipeDistance = 64 * dp,
            flingVelocity = vc.scaledMinimumFlingVelocity * 4f,
            doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong(),
            doubleTapSlop = vc.scaledDoubleTapSlop.toFloat(),
            twoFingerSwipeDistance = 80 * dp,
        )
    )

    /** Item view under the finger for the current touch, set by item views on ACTION_DOWN. */
    var touchedItem: LayoutItem? = null
    /** True when the touch started on a widget or the search bar (not empty space). */
    var touchedSomething = false
    /** True when the touch started on a widget part that scrolls vertically: it keeps vertical drags. */
    var touchedWidget = false
    /** Set when a long-press on an item fired; suppresses gestures until the next DOWN. */
    var suppressGestures = false

    private var intercepting = false
    private var downX = 0f
    private var downY = 0f
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val emptyLongPress = Runnable {
        if (touchedItem == null && !touchedSomething && !suppressGestures && callbacks?.gesturesEnabled == true && !workspace.isScrolling) {
            suppressGestures = true
            classifier.cancel()
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            callbacks?.onEmptyLongPress()
        }
    }

    private val onEmpty: Boolean get() = touchedItem == null && !touchedSomething

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (editMode || callbacks?.gesturesEnabled != true) {
            removeCallbacks(emptyLongPress)
            return false
        }
        observe(ev)
        return intercepting
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (editMode || callbacks?.gesturesEnabled != true) return false
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            // Nobody below took the DOWN (it was already observed while intercepting): the rest
            // of the stream comes straight here, so own it.
            intercepting = true
            return true
        }
        observe(ev)
        return true
    }

    private fun observe(ev: MotionEvent) {
        val t = ev.eventTime
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                intercepting = false
                suppressGestures = false
                touchedItem = null
                touchedSomething = false
                touchedWidget = false
                downX = ev.x; downY = ev.y
                // Children have not seen the DOWN yet; whether it hit an item is decided later.
                classifier.down(t, ev.getPointerId(0), ev.x, ev.y, tappable = true)
                postDelayed(emptyLongPress, longPressTimeout)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(emptyLongPress)
                val i = ev.actionIndex
                classifier.pointerDown(t, ev.getPointerId(i), ev.getX(i), ev.getY(i))
                if (!suppressGestures) intercepting = true
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) classifier.move(t, ev.getPointerId(i), ev.getX(i), ev.getY(i))
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (abs(dx) > slop || abs(dy) > slop) removeCallbacks(emptyLongPress)
                if (!intercepting && !suppressGestures && ev.pointerCount == 1 && abs(dy) > slop &&
                    abs(dy) > abs(dx) && !touchedWidget && !workspace.isScrolling
                ) {
                    intercepting = true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> classifier.pointerUp(t, ev.getPointerId(ev.actionIndex))
            MotionEvent.ACTION_UP -> {
                removeCallbacks(emptyLongPress)
                if (suppressGestures) { classifier.cancel(); intercepting = false; return }
                val item = touchedItem
                val g = if (onEmpty || intercepting) classifier.up(t) else { classifier.cancel(); null }
                val wasIntercepting = intercepting
                intercepting = false
                if (g == null) return
                // Horizontal swipes are the workspace's (it reports edge swipes itself).
                if (g == Gesture.SWIPE_LEFT || g == Gesture.SWIPE_RIGHT) return
                if (g == Gesture.DOUBLE_TAP && !onEmpty) return
                if (!wasIntercepting && g != Gesture.DOUBLE_TAP) return
                if (item != null && (g == Gesture.SWIPE_UP || g == Gesture.SWIPE_DOWN)) {
                    if (callbacks?.onItemSwipe(item, g == Gesture.SWIPE_UP) == true) return
                }
                callbacks?.onGesture(g)
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(emptyLongPress)
                classifier.cancel()
                intercepting = false
            }
        }
    }
}

/** Child pages of a PagedView that are grid pages. */
fun PagedView.pages(): List<CellLayout> = (0 until childCount).mapNotNull { getChildAt(it) as? CellLayout }
