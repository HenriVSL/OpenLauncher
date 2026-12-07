package org.openlauncher.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import org.openlauncher.data.PageTransition
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Horizontally swiped pages with fling/snap, optional infinite wrap and transition effects.
 *
 * Every child is laid out full size at (0,0); the scroll position [scrollPos] (in pages) is
 * turned into per-child transforms, so transitions, wrap-around and edit mode card scaling are
 * all just different transforms. Used for the desktop (see [Workspace]) and the dock.
 */
open class PagedView(context: Context) : ViewGroup(context) {

    interface Listener {
        fun onScroll(pos: Float) {}
        fun onPageSettled(page: Int) {}
        /** A horizontal swipe towards [next] (true = left swipe) where there was no page to go to. */
        fun onEdgeSwipe(next: Boolean) {}
    }

    var listener: Listener? = null
    var effect: PageTransition = PageTransition.SIMPLE
    var infinite = false
    var animationsEnabled = true
    var swipeEnabled = true

    /** Distance between neighbouring pages as a fraction of the width (edit mode < 1). */
    var pageSpacing = 1f
        set(value) { field = value; applyTransforms() }
    /** Uniform scale applied to every page (edit mode cards). */
    var pageScale = 1f
        set(value) { field = value; applyTransforms() }
    /** Vertical pivot for [pageScale], in px from the top. */
    var scalePivotY = 0f
        set(value) { field = value; applyTransforms() }

    var scrollPos = 0f
        private set

    /** Number of real pages; children beyond it (e.g. the edit mode "+" card) never wrap. */
    open val pageCount: Int get() = childCount

    val currentPage: Int
        get() = if (wrapEnabled) PageMath.wrap(scrollPos.roundToInt(), childCount)
        else scrollPos.roundToInt().coerceIn(0, maxOf(childCount - 1, 0))

    private val vc = ViewConfiguration.get(context)
    protected val touchSlop = vc.scaledTouchSlop
    private val minFling = vc.scaledMinimumFlingVelocity * 3f
    private val dp = resources.displayMetrics.density

    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    protected var isBeingDragged = false
        private set
    private var dragStartPage = 0
    private var settle: ValueAnimator? = null
    private var drawOrder = IntArray(0)

    val isScrolling: Boolean get() = isBeingDragged || settle?.isRunning == true

    /** Page the running settle animation is heading to (unwrapped). */
    private var settleTarget = 0

    /**
     * The page being shown or settled to: while a settle animation runs this is its destination,
     * not the page nearest the transient scroll position. A swipe made during the settle (for
     * example a second right swipe towards the feed on the way to page 0) is judged against it.
     */
    val targetPage: Int
        get() = if (settle?.isRunning != true) currentPage
        else if (wrapEnabled) PageMath.wrap(settleTarget, childCount)
        else settleTarget.coerceIn(0, maxOf(childCount - 1, 0))

    init {
        isChildrenDrawingOrderEnabled = true
        clipChildren = false
    }

    private val wrapEnabled: Boolean get() = infinite && pageCount > 1 && childCount == pageCount

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val ws = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val hs = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(ws, hs)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) getChildAt(i).layout(0, 0, r - l, b - t)
        applyTransforms()
    }

    override fun onViewAdded(child: View) { super.onViewAdded(child); post { applyTransforms() } }
    override fun onViewRemoved(child: View) { super.onViewRemoved(child); post { applyTransforms() } }

    fun setScrollPos(pos: Float) {
        scrollPos = pos
        applyTransforms()
        val n = maxOf(pageCount, 1)
        listener?.onScroll(if (wrapEnabled) ((pos % n) + n) % n else pos)
    }

    /** Extra translation for one child (page card being dragged in edit mode). */
    protected var draggedChild = -1
    protected var draggedChildDx = 0f

    open fun applyTransforms() {
        val n = childCount
        val w = width.toFloat()
        val h = height.toFloat()
        if (n == 0 || w == 0f) return
        val leavingOnTop = PageTransforms.leavingOnTop(effect)
        val offsets = FloatArray(n)
        for (i in 0 until n) {
            val c = getChildAt(i)
            val o = if (i < pageCount) PageMath.offsetOf(i, scrollPos, pageCount, wrapEnabled) else i - scrollPos
            offsets[i] = o
            val scaled = pageScale != 1f || pageSpacing != 1f
            val visibleRange = if (scaled) 2f else 1f
            c.visibility = if (abs(o) < visibleRange) VISIBLE else INVISIBLE
            val t = if (scaled || effect == PageTransition.NONE) PageTransform() else PageTransforms.of(effect, o, w, h)
            c.translationX = o * w * pageSpacing + t.translationX + if (i == draggedChild) draggedChildDx else 0f
            c.translationY = t.translationY
            c.rotation = t.rotation
            c.rotationX = t.rotationX
            c.rotationY = t.rotationY
            c.cameraDistance = 6000 * dp
            if (scaled) {
                c.pivotX = w / 2; c.pivotY = scalePivotY
            } else {
                c.pivotX = t.pivotX * w; c.pivotY = t.pivotY * h
            }
            c.scaleX = t.scaleX * pageScale
            c.scaleY = t.scaleY * pageScale
            c.alpha = t.alpha
            c.clipBounds = if (t.clipLeft > 0f || t.clipRight < 1f) {
                Rect((t.clipLeft * w).toInt(), 0, (t.clipRight * w).toInt(), h.toInt())
            } else null
        }
        // Centre page last (on top); for stack effects the leaving page stays on top.
        drawOrder = (0 until n).sortedWith(compareBy<Int>(
            { if (it == draggedChild) 1 else 0 },
            { if (leavingOnTop) -offsets[it] else -abs(offsets[it]) },
        )).toIntArray()
        invalidate()
    }

    override fun getChildDrawingOrder(childCount: Int, drawingPosition: Int): Int =
        if (drawOrder.size == childCount) drawOrder[drawingPosition] else drawingPosition

    // ---- Paging ----

    fun snapToPage(page: Int, animate: Boolean = true) {
        settle?.cancel()
        val n = childCount
        if (n == 0) return
        val target = if (wrapEnabled) page else page.coerceIn(0, n - 1)
        val doAnimate = animate && animationsEnabled && effect != PageTransition.NONE && isLaidOut
        if (!doAnimate) {
            setScrollPos(PageMath.wrap(target, n).toFloat())
            listener?.onPageSettled(currentPage)
            return
        }
        // Take the short way round when wrapping.
        var from = scrollPos
        if (wrapEnabled) {
            while (target - from > n / 2f) from += n
            while (from - target > n / 2f) from -= n
        }
        val dist = abs(target - from)
        settleTarget = target
        settle = ValueAnimator.ofFloat(from, target.toFloat()).apply {
            duration = (220 + 180 * dist).toLong().coerceAtMost(520)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { setScrollPos(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled) return
                    setScrollPos(PageMath.wrap(target, n).toFloat())
                    listener?.onPageSettled(currentPage)
                }
            })
            start()
        }
    }

    fun canScroll(next: Boolean, from: Int = currentPage): Boolean =
        wrapEnabled || if (next) from < childCount - 1 else from > 0

    // ---- Touch ----

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!swipeEnabled) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
                velocity?.clear()
                trackVelocity(ev)
                // Catch a settling page so a quick second swipe continues smoothly.
                if (settle?.isRunning == true && effect != PageTransition.NONE) {
                    val heading = targetPage
                    settle?.cancel()
                    beginDrag(heading)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                trackVelocity(ev)
                if (ev.pointerCount == 1 && !isBeingDragged && passesSlop(ev)) {
                    beginDrag()
                    lastX = ev.x
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (isBeingDragged) endDrag(cancelled = true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (isBeingDragged) endDrag(ev.actionMasked == MotionEvent.ACTION_CANCEL)
        }
        return isBeingDragged
    }

    private fun passesSlop(ev: MotionEvent): Boolean {
        val dx = ev.x - downX
        val dy = ev.y - downY
        return abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!swipeEnabled) return false
        trackVelocity(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
            }
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount > 1) return true
                if (!isBeingDragged && passesSlop(ev)) { beginDrag(); lastX = ev.x }
                if (isBeingDragged) {
                    val delta = lastX - ev.x
                    lastX = ev.x
                    dragBy(delta)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (isBeingDragged) endDrag(cancelled = true)
            MotionEvent.ACTION_UP -> if (isBeingDragged) endDrag(false)
            MotionEvent.ACTION_CANCEL -> if (isBeingDragged) endDrag(true)
        }
        return true
    }

    private fun trackVelocity(ev: MotionEvent) {
        val vt = velocity ?: VelocityTracker.obtain().also { velocity = it }
        vt.addMovement(ev)
    }

    private fun beginDrag(startPage: Int = currentPage) {
        isBeingDragged = true
        dragStartPage = startPage
        parent?.requestDisallowInterceptTouchEvent(false)
        onDragStarted()
    }

    protected open fun onDragStarted() {}

    private fun dragBy(deltaPx: Float) {
        if (effect == PageTransition.NONE && pageScale == 1f) return
        val w = width * pageSpacing
        if (w <= 0f) return
        var p = scrollPos + deltaPx / w
        if (!wrapEnabled) {
            val max = (childCount - 1).toFloat().coerceAtLeast(0f)
            // Rubber band: a little give past the ends.
            if (p < 0f && deltaPx < 0f) p = maxOf(scrollPos + deltaPx / w * 0.3f, -0.15f)
            if (p > max && deltaPx > 0f) p = minOf(scrollPos + deltaPx / w * 0.3f, max + 0.15f)
        }
        setScrollPos(p)
    }

    private fun endDrag(cancelled: Boolean) {
        isBeingDragged = false
        val vt = velocity
        var vx = 0f
        if (vt != null) { vt.computeCurrentVelocity(1000); vx = vt.xVelocity }
        val dx = lastX - downX
        var dir = when {
            cancelled -> 0
            vx < -minFling -> 1
            vx > minFling -> -1
            abs(dx) > width * 0.35f -> if (dx < 0) 1 else -1
            else -> 0
        }
        if (!cancelled && dir != 0 && !canScroll(dir > 0, dragStartPage)) {
            if (abs(dx) > 48 * dp || abs(vx) > minFling) listener?.onEdgeSwipe(dir > 0)
            dir = 0
        }
        // Cancelled (someone else took the gesture, e.g. the feed) or a tap that caught a settling
        // page: carry on to the page the drag started from instead of the nearest one.
        val target = if (cancelled || (dir == 0 && abs(dx) <= touchSlop)) dragStartPage
        else if (effect == PageTransition.NONE && pageScale == 1f) dragStartPage + dir
        else PageMath.settlePage(scrollPos, dir, childCount, wrapEnabled).let {
            // A fling never skips more than one page from where the drag started.
            if (wrapEnabled) it else it.coerceIn(dragStartPage - 1, dragStartPage + 1)
        }
        snapToPage(target, true)
        velocity?.recycle()
        velocity = null
    }
}
