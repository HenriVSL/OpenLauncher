package org.openlauncher.feed

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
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
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.feed.cards.CardSurface
import org.openlauncher.feed.cards.CardsHost
import org.openlauncher.feed.settings.FeedSettingsActivity
import org.openlauncher.model.AppInfo
import org.openlauncher.search.SearchBarStyler
import org.openlauncher.data.get
import org.openlauncher.ui.IconView
import org.openlauncher.ui.SearchBarView
import org.openlauncher.util.AppActions
import kotlin.math.roundToInt

/**
 * The feed page: search bar, frequently used apps, suggested shortcut rows, cards and the
 * Add card / Edit cards buttons, in a vertical scroller. [context] is the feed-themed context
 * (see [FeedTheming.themedContext]); [launcher] is used for popups, search and launching.
 *
 * The leftward close swipe is recognised by [FeedControllerImpl] from the raw touch stream, the
 * same way as the opening swipe, so the vertical scroller can't swallow it.
 */
@SuppressLint("ViewConstructor")
class FeedView(context: Context, private val launcher: Launcher, val colors: FeedColors, private val columns: Int) : FrameLayout(context) {

    private val dp = resources.displayMetrics.density
    private val scroll = NestedScrollView(context)
    private val content = LinearLayout(context)
    val searchBar = SearchBarView(context)
    private val appsHeader = header(R.string.feed_frequent_apps)
    private val appsGrid = LinearLayout(context)
    private val shortcutsHeader = header(R.string.feed_suggested_shortcuts)
    private val shortcutsGrid = LinearLayout(context)
    val cards = CardsHost(launcher, CardSurface.FEED, colors.card)

    init {
        background = ColorDrawable(colors.background)
        content.orientation = LinearLayout.VERTICAL
        val side = px(16)
        content.setPadding(side, side, side, side)

        // Feed colours first (they follow the feed's light/dark theme), then the Feed bar's own
        // radius, logo, right-hand icon and search interface.
        styleSearchBar()
        SearchBarStyler.apply(searchBar, launcher, SearchBarStyler.Bar.FEED, colors = false)
        content.addView(searchBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(16) })

        appsGrid.orientation = LinearLayout.VERTICAL
        shortcutsGrid.orientation = LinearLayout.VERTICAL
        content.addView(appsHeader)
        content.addView(appsGrid, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(12) })
        content.addView(shortcutsHeader)
        content.addView(shortcutsGrid, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(12) })
        bindApps(emptyList())
        bindShortcuts(emptyList())

        content.addView(cards.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        content.addView(footer(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })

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
    }

    private fun px(v: Int) = (v * dp).roundToInt()

    private fun styleSearchBar() {
        searchBar.surfaceColor = colors.searchBarSurface
        searchBar.hint.setTextColor(colors.searchBarText)
        searchBar.iconColor = colors.searchBarIcon
    }

    private fun header(res: Int) = TextView(context).apply {
        setText(res)
        setTextColor(colors.card.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(px(4), px(4), px(4), px(4))
    }

    private fun footer(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(pill(R.drawable.feed_ic_add, R.string.feed_add_card) {
            AppActions.startIntent(context, FeedSettingsActivity.addCardIntent(context), it)
        })
        addView(View(context), LinearLayout.LayoutParams(px(8), 1))
        addView(pill(R.drawable.feed_ic_settings, R.string.feed_edit_cards) {
            AppActions.startIntent(context, FeedSettingsActivity.cardsIntent(context), it)
        })
    }

    private fun pill(icon: Int, label: Int, onClick: (View) -> Unit) = TextView(context).apply {
        setText(label)
        setTextColor(colors.card.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER_VERTICAL
        val d = ContextCompat.getDrawable(context, icon)?.mutate()
        d?.setTintList(ColorStateList.valueOf(colors.card.accent))
        d?.setBounds(0, 0, px(18), px(18))
        setCompoundDrawablesRelative(d, null, null, null)
        compoundDrawablePadding = px(8)
        setPadding(px(16), px(10), px(18), px(10))
        background = GradientDrawable().apply { cornerRadius = 100 * dp; setColor(this@FeedView.colors.card.cardBackground) }
        setOnClickListener(onClick)
    }

    fun bindApps(apps: List<AppInfo>) {
        appsGrid.removeAllViews()
        val show = apps.isNotEmpty()
        appsHeader.visibility = if (show) VISIBLE else GONE
        appsGrid.visibility = if (show) VISIBLE else GONE
        val icons = launcher.app.icons
        grid(appsGrid, apps.map { a ->
            IconView(context).apply {
                useSurfaceStyle(colors.card.text)
                bind(icons.get(a.key), a.label)
                org.openlauncher.notifications.BadgeBinder.bind(this, a.key)
                setOnClickListener { AppActions.launch(context, a.key, it) }
                setOnLongClickListener { launcher.popup.showForApp(a, it, Surface.DRAWER); true }
            }
        })
    }

    fun bindShortcuts(shortcuts: List<FeedShortcut>) {
        shortcutsGrid.removeAllViews()
        val show = shortcuts.isNotEmpty()
        shortcutsHeader.visibility = if (show) VISIBLE else GONE
        shortcutsGrid.visibility = if (show) VISIBLE else GONE
        grid(shortcutsGrid, shortcuts.map { s ->
            IconView(context).apply {
                useSurfaceStyle(colors.card.text)
                val icon = s.icon ?: runCatching { context.packageManager.getApplicationIcon(s.info.`package`) }.getOrNull()
                    ?: ContextCompat.getDrawable(context, R.drawable.feed_ic_add)!!
                bind(icon, s.label)
                setOnClickListener { FeedRows.launch(context, s, it) }
            }
        })
    }

    private fun grid(target: LinearLayout, cells: List<View>) {
        cells.chunked(columns).forEach { rowCells ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until columns) {
                val cell = rowCells.getOrNull(i)
                if (cell == null) {
                    // Zero-height filler: a WRAP_CONTENT View takes all the height the fill-viewport
                    // pass offers and pushed the cards and footer off screen.
                    row.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
                    continue
                }
                cell.setPadding(0, px(8), 0, px(8))
                row.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            target.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    fun scrollToTop() = scroll.scrollTo(0, 0)

    // ---- Close swipe support ----

    /**
     * Whether a touch at raw ([rawX], [rawY]) lands on a horizontally scrolling row (e.g. a photo
     * strip). Such rows scroll themselves, so the controller doesn't treat a leftward swipe that
     * starts there as closing the feed.
     */
    fun startsOnHorizontalScroller(rawX: Float, rawY: Float): Boolean =
        scrollsHorizontally(this, rawX.toInt(), rawY.toInt())

    private fun scrollsHorizontally(v: View, rawX: Int, rawY: Int): Boolean {
        if (v !== this && (v.canScrollHorizontally(1) || v.canScrollHorizontally(-1))) return true
        if (v is ViewGroup) {
            for (i in v.childCount - 1 downTo 0) {
                val c = v.getChildAt(i)
                if (c.visibility == VISIBLE && hit(c, rawX, rawY) && scrollsHorizontally(c, rawX, rawY)) return true
            }
        }
        return false
    }

    private val loc = IntArray(2)
    private fun hit(v: View, x: Int, y: Int): Boolean {
        v.getLocationOnScreen(loc)
        return x >= loc[0] && x < loc[0] + v.width && y >= loc[1] && y < loc[1] + v.height
    }
}
