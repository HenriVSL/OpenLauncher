package org.openlauncher.notifications

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.UserHandle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.popup.PopupStyle
import kotlin.math.abs

/**
 * The notifications block at the top of an app's long-press popup: a header with the count, then
 * the newest notifications (icon, title, text). Tap sends the notification's intent and calls
 * [onClose]; a sideways swipe dismisses it. Live: rows follow the store while attached, and the
 * section hides itself when the last notification goes.
 */
@SuppressLint("ViewConstructor")
class NotificationSectionView(
    context: Context,
    private val packageName: String,
    private val user: UserHandle,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private val style = PopupStyle(context)
    private val header = TextView(context)
    private val countView = TextView(context)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }
    private var job: Job? = null
    private val animationsOff = context.app.prefs[Prefs.LF_DISABLE_ANIMATIONS]

    init {
        orientation = VERTICAL
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(style.dp(16), style.dp(10), style.dp(16), style.dp(4))
        }
        header.apply {
            text = context.getString(R.string.notifications_popup_header)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(style.onSurfaceVariant)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        countView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(style.onSurfaceVariant)
        }
        headerRow.addView(header, LayoutParams(0, WRAP_CONTENT, 1f))
        headerRow.addView(countView, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(headerRow, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(rows, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        render(NotificationStore.notificationsFor(packageName, user))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        job = CoroutineScope(Dispatchers.Main).launch {
            NotificationStore.snapshot.map { it.byApp[PackageUserKey(packageName, user)].orEmpty() }
                .distinctUntilChanged()
                .collect { render(it) }
        }
    }

    override fun onDetachedFromWindow() {
        job?.cancel(); job = null
        super.onDetachedFromWindow()
    }

    private fun render(list: List<NotificationEntry>) {
        visibility = if (list.isEmpty()) GONE else VISIBLE
        val count = BadgeRules.count(list.map { it.facts })
        countView.text = BadgeRules.label(count)
        rows.removeAllViews()
        for (e in list.take(MAX_ROWS)) rows.addView(row(e), LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun row(e: NotificationEntry): View {
        val r = SwipeRow(context, swipeable = e.clearable) { NotificationStore.dismiss(e.key) }
        r.orientation = HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(style.dp(16), style.dp(8), style.dp(16), style.dp(8))
        r.background = style.ripple()
        r.isClickable = true

        val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val avatar = e.avatar
        if (avatar != null) {
            icon.setImageDrawable(RoundedBitmapDrawableFactory.create(resources, avatar).apply { isCircular = true })
        } else {
            icon.setImageDrawable(runCatching { e.smallIcon?.loadDrawable(context) }.getOrNull())
            icon.imageTintList = ColorStateList.valueOf(if (e.color != 0) e.color or (0xFF shl 24) else style.onSurfaceVariant)
            val pad = style.dp(6)
            icon.setPadding(pad, pad, pad, pad)
        }
        r.addView(icon, LayoutParams(style.dp(36), style.dp(36)).apply { marginEnd = style.dp(12) })

        val texts = LinearLayout(context).apply { orientation = VERTICAL }
        val maxText = style.dp(MAX_TEXT_WIDTH_DP)
        if (!e.title.isNullOrBlank()) texts.addView(TextView(context).apply {
            text = e.title
            maxWidth = maxText
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(style.onSurface)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        if (!e.text.isNullOrBlank()) texts.addView(TextView(context).apply {
            text = e.text
            maxWidth = maxText
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(style.onSurfaceVariant)
        })
        r.addView(texts, LayoutParams(0, WRAP_CONTENT, 1f))
        r.contentDescription = listOfNotNull(e.title, e.text).joinToString(". ")

        r.setOnClickListener { v ->
            NotificationStore.open(context, e, v)
            onClose()
        }
        return r
    }

    /** A row that follows a horizontal drag and dismisses past 40% of its width or on a fling. */
    private inner class SwipeRow(context: Context, private val swipeable: Boolean, private val onDismiss: () -> Unit) : LinearLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
        private var downX = 0f
        private var downY = 0f
        private var swiping = false
        private var velocity: VelocityTracker? = null

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (!swipeable) return super.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; swiping = false
                    velocity?.recycle(); velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
                }
                MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(ev)
                    val dx = ev.rawX - downX
                    if (!swiping && abs(dx) > slop && abs(dx) > abs(ev.rawY - downY)) {
                        swiping = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        // Cancel the pending click/ripple.
                        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.onTouchEvent(cancel)
                        cancel.recycle()
                    }
                    if (swiping) {
                        translationX = dx
                        alpha = 1f - (abs(dx) / width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (swiping) {
                        velocity?.addMovement(ev)
                        velocity?.computeCurrentVelocity(1000)
                        val vx = velocity?.xVelocity ?: 0f
                        val dx = ev.rawX - downX
                        val dismiss = ev.actionMasked == MotionEvent.ACTION_UP &&
                            (abs(dx) > width * 0.4f || (abs(vx) > minFling && vx * dx > 0))
                        settle(dismiss, if (dx >= 0) 1 else -1)
                        swiping = false
                        velocity?.recycle(); velocity = null
                        return true
                    }
                    velocity?.recycle(); velocity = null
                }
            }
            super.onTouchEvent(ev)
            return true
        }

        private fun settle(dismiss: Boolean, direction: Int) {
            if (animationsOff) {
                if (dismiss) onDismiss() else { translationX = 0f; alpha = 1f }
                return
            }
            if (dismiss) {
                animate().translationX(direction * width.toFloat()).alpha(0f).setDuration(150).withEndAction(onDismiss).start()
            } else {
                animate().translationX(0f).alpha(1f).setDuration(150).start()
            }
        }
    }

    companion object {
        private const val MAX_ROWS = 3
        private const val MAX_TEXT_WIDTH_DP = 240

        /**
         * The section for [launcher]'s popup (registered as PopupHooks.notificationSection), or null
         * when badges/popup notifications are off or the app has no notifications.
         */
        fun create(launcher: Launcher, packageName: String, user: UserHandle): View? {
            val p = launcher.app.prefs
            // Each surface's own Notifications toggle is checked by the popup before calling this.
            if (!p[Prefs.BADGES_ENABLED]) return null
            if (NotificationStore.notificationsFor(packageName, user).isEmpty()) return null
            return NotificationSectionView(launcher, packageName, user) { launcher.popup.dismiss() }
        }
    }
}
