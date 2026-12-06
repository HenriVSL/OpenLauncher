package org.openlauncher.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The desktop pages. Adds edit mode on top of [PagedView]: pages shrink into cards, a "+" card
 * follows the last page, cards can be tapped, long-pressed (menu) and dragged sideways to reorder.
 */
class Workspace(context: Context) : PagedView(context) {

    interface EditListener {
        fun onCardTapped(page: Int)
        fun onCardLongPressed(page: Int, card: View)
        fun onCardDragStarted()
        fun onPageMoved(from: Int, to: Int)
        fun onAddPageTapped()
    }

    var editListener: EditListener? = null

    var editMode = false
        private set

    private val dp = resources.displayMetrics.density
    private var addCard: View? = null
    private var editAnim: ValueAnimator? = null

    override val pageCount: Int get() = childCount - if (addCard != null) 1 else 0

    val pages: List<CellLayout>
        get() = (0 until pageCount).mapNotNull { getChildAt(it) as? CellLayout }

    fun pageAt(i: Int): CellLayout? = if (i in 0 until pageCount) getChildAt(i) as? CellLayout else null

    /** Adds a page before the "+" card. */
    fun addPage(page: CellLayout) {
        addView(page, pageCount)
        page.cardMode = editMode
    }

    fun removeLastPage() {
        if (pageCount > 0) removeViewAt(pageCount - 1)
    }

    fun setEditMode(on: Boolean, animate: Boolean, cardScale: Float, pivotY: Float) {
        if (on == editMode) return
        editMode = on
        editAnim?.cancel()
        scalePivotY = pivotY
        if (on) {
            val card = makeAddCard()
            addCard = card
            addView(card)
            pages.forEach { it.cardMode = true }
        }
        val fromScale = pageScale
        val toScale = if (on) cardScale else 1f
        val fromSpacing = pageSpacing
        val toSpacing = if (on) 0.82f else 1f
        val finish = {
            if (!on) {
                addCard?.let { removeView(it) }
                addCard = null
                pages.forEach { it.cardMode = false }
                if (scrollPos > pageCount - 1) snapToPage(pageCount - 1, false)
            }
        }
        if (!animate || !animationsEnabled) {
            pageScale = toScale; pageSpacing = toSpacing
            finish()
            return
        }
        editAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                pageScale = fromScale + (toScale - fromScale) * f
                pageSpacing = fromSpacing + (toSpacing - fromSpacing) * f
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = finish()
            })
            start()
        }
    }

    private fun makeAddCard(): View = FrameLayout(context).apply {
        background = GradientDrawable().apply {
            cornerRadius = 20 * dp
            setColor(0x1AFFFFFF)
            setStroke((1.5f * dp).toInt(), 0x66FFFFFF)
        }
        addView(TextView(context).apply {
            text = "+"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 72f)
            gravity = Gravity.CENTER
            contentDescription = context.getString(org.openlauncher.R.string.home_add_page)
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    // ---- Edit mode touch ----

    /** Only touches that started in edit mode are handled as card gestures. */
    private var eTracking = false
    private var eDownX = 0f
    private var eDownY = 0f
    private var eMoved = false
    private var eLongPressed = false
    private var cardDragging = false
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val longPress = Runnable {
        if (eMoved || !editMode) return@Runnable
        val page = currentPage
        val card = getChildAt(page) ?: return@Runnable
        if (page >= pageCount) return@Runnable
        if (!isTouchOnCurrentCard(eDownX)) return@Runnable
        eLongPressed = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        editListener?.onCardLongPressed(page, card)
    }

    private fun isTouchOnCurrentCard(x: Float): Boolean {
        val half = width * pageScale / 2
        return abs(x - width / 2f) <= half
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (editMode) return true
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!editMode) return super.onTouchEvent(ev)
        if (ev.actionMasked != MotionEvent.ACTION_DOWN && !eTracking) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                eTracking = true
                eDownX = ev.x; eDownY = ev.y
                eMoved = false; eLongPressed = false; cardDragging = false
                postDelayed(longPress, longPressTimeout)
                super.onTouchEvent(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - eDownX
                val dy = ev.y - eDownY
                if (!eMoved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    eMoved = true
                    removeCallbacks(longPress)
                    if (eLongPressed) {
                        cardDragging = true
                        editListener?.onCardDragStarted()
                    }
                }
                if (cardDragging) {
                    draggedChild = currentPage
                    draggedChildDx = dx
                    applyTransforms()
                } else if (!eLongPressed) {
                    super.onTouchEvent(ev)
                }
            }
            MotionEvent.ACTION_UP -> {
                eTracking = false
                removeCallbacks(longPress)
                when {
                    cardDragging -> finishCardDrag(ev.x - eDownX)
                    eLongPressed -> {}
                    !eMoved -> onEditTap(ev.x)
                    else -> super.onTouchEvent(ev)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                eTracking = false
                removeCallbacks(longPress)
                if (cardDragging) finishCardDrag(0f) else super.onTouchEvent(ev)
            }
            else -> super.onTouchEvent(ev)
        }
        return true
    }

    private fun finishCardDrag(dx: Float) {
        cardDragging = false
        val from = draggedChild
        draggedChild = -1
        draggedChildDx = 0f
        val step = width * pageSpacing
        val to = (from + (dx / step).roundToInt()).coerceIn(0, pageCount - 1)
        applyTransforms()
        if (from in 0 until pageCount && to != from) editListener?.onPageMoved(from, to)
    }

    private fun onEditTap(x: Float) {
        val step = width * pageSpacing
        val index = (currentPage + ((x - width / 2f) / step).roundToInt()).coerceIn(0, childCount - 1)
        when {
            addCard != null && index == childCount - 1 && (index == currentPage || isOnNeighbour(x, index)) -> editListener?.onAddPageTapped()
            index == currentPage && isTouchOnCurrentCard(x) -> editListener?.onCardTapped(currentPage)
            index != currentPage -> snapToPage(index)
        }
    }

    private fun isOnNeighbour(x: Float, index: Int): Boolean = index != currentPage && abs(x - width / 2f) > width * pageScale / 2
}
