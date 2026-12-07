package org.openlauncher.folder

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.FolderMode
import org.openlauncher.data.Prefs
import org.openlauncher.data.ScrollDirection
import org.openlauncher.data.get
import org.openlauncher.popup.PopupStyle
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.SystemBarLogic
import org.openlauncher.theme.SystemBars
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.theme.ThemeSurface
import org.openlauncher.theme.ThemeViews
import org.openlauncher.ui.IconView

/** Lays children out on a fixed cols × rows grid of equal cells, row by row. */
private class GridPage(context: android.content.Context, val cols: Int, val rows: Int, val cellW: Int, val cellH: Int) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val cw = MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY)
        val ch = MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cw, ch)
        setMeasuredDimension(cols * cellW, rows * cellH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val x = (i % cols) * cellW
            val y = (i / cols) * cellH
            getChildAt(i).layout(x, y, x + cellW, y + cellH)
        }
    }
}

/**
 * An open folder: a rounded card next to its icon (Window mode) or a full-screen panel over a
 * blurred, dimmed backdrop (Immersive). Contents page horizontally or scroll vertically per
 * settings. Window: footer with the editable name ("Edit Name" when unnamed) and a ⋮ menu with
 * Select apps and Sort; Immersive: the same as a header above the contents. Desktop, dock and
 * drawer folders all use this window; [source] supplies the contents and takes the edits.
 */
@SuppressLint("ViewConstructor")
class FolderWindow(
    private val launcher: Launcher,
    private val source: FolderSource,
    private val anchor: View?,
    private val onClosed: () -> Unit,
) : FrameLayout(launcher) {

    private val app = launcher.app
    private val prefs = app.prefs
    private val style = PopupStyle(launcher)
    private val colors = LauncherTheme.get(launcher).colors(ThemeSurface.FOLDER)
    private val immersive = prefs[Prefs.FOLDER_MODE] == FolderMode.IMMERSIVE
    private val paged = prefs[Prefs.FOLDER_SCROLL] == ScrollDirection.HORIZONTAL
    private val showName = prefs[Prefs.FOLDER_SHOW_NAME]
    private val card = LinearLayout(launcher).apply { orientation = LinearLayout.VERTICAL }
    private val contentHolder = FrameLayout(launcher)
    private val dots = LinearLayout(launcher).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
    private val nameField = EditText(launcher)
    private val backdrop = source.backdrop()
    private var job: Job? = null
    private var closing = false
    private var imeBottom = 0
    private var systemInsets = androidx.core.graphics.Insets.NONE

    private val iconScale = prefs[Prefs.FOLDER_ICON_SIZE].takeIf { it > 0 } ?: prefs[Prefs.HOME_ICON_SIZE]
    private val showLabels = prefs[Prefs.FOLDER_LABELS]
    private val textColor = colors.text

    init {
        isClickable = true
        isFocusableInTouchMode = true
        if (immersive) buildImmersive() else buildWindow()

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            systemInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (immersive) padImmersive()
            requestLayout()
            insets
        }
        bindContents(source.current() ?: FolderSnapshot(null, emptyList()))
    }

    /** Floating card: contents, page dots, then the name/⋮ footer. */
    private fun buildWindow() {
        card.background = style.rounded(FolderStyle.windowColor(launcher), style.dpf(prefs[Prefs.FOLDER_RADIUS].toFloat()))
        if (prefs[Prefs.FOLDER_SHADOW]) card.elevation = style.dpf(8f)
        card.clipToOutline = true
        card.isClickable = true
        card.minimumWidth = style.dp(220)
        val pad = style.dp(12)
        card.setPadding(pad, pad, pad, style.dp(4))
        card.addView(contentHolder, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        card.addView(dots, LinearLayout.LayoutParams(MATCH_PARENT, style.dp(12)))
        card.addView(buildFooter())
        addView(card, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    /**
     * Full-screen panel: the folder colour as a translucent scrim over the blurred backdrop, the
     * title (and ⋮) across the top, contents centred in the space below, dots at the bottom.
     * Taps on the empty panel close the folder, so the panel itself is not clickable.
     */
    private fun buildImmersive() {
        setBackgroundColor(SystemBarLogic.folderScrim(colors))
        val header = FrameLayout(launcher)
        configureNameField()
        nameField.setPadding(style.dp(48), style.dp(8), style.dp(48), style.dp(8))
        if (showName) header.addView(nameField, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        header.addView(moreButton(), LayoutParams(style.dp(40), style.dp(40), Gravity.END or Gravity.CENTER_VERTICAL))
        card.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val middle = FrameLayout(launcher)
        middle.addView(contentHolder, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        card.addView(middle, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        card.addView(dots, LinearLayout.LayoutParams(MATCH_PARENT, style.dp(24)))
        addView(card, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        padImmersive()
    }

    private fun padImmersive() {
        val m = style.dp(16)
        card.setPadding(
            systemInsets.left + m, systemInsets.top + m, systemInsets.right + m,
            maxOf(systemInsets.bottom, imeBottom) + m,
        )
    }

    private fun configureNameField() {
        nameField.apply {
            hint = launcher.getString(R.string.folder_edit_name_hint)
            ThemeViews.editText(this, colors)
            textSize = if (immersive) 26f else 16f
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            gravity = if (immersive) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
            setOnEditorActionListener { v, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) { saveName(); v.clearFocus(); hideKeyboard(); true } else false
            }
            setOnFocusChangeListener { _, has -> if (!has) saveName() }
        }
    }

    /** Window footer. With Show folder name off the name is gone and only ⋮ remains, at the end. */
    private fun buildFooter(): View {
        val row = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        configureNameField()
        if (showName) row.addView(nameField, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(moreButton(), LinearLayout.LayoutParams(style.dp(40), style.dp(40)))
        return row
    }

    private fun moreButton() = ImageView(launcher).apply {
        setImageResource(R.drawable.folder_ic_more)
        imageTintList = ColorStateList.valueOf(colors.secondaryText)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = launcher.getString(R.string.folder_menu)
        background = ThemeViews.ripple(colors, style.dpf(20f))
        setOnClickListener { showMenu(it) }
    }

    private fun showMenu(v: View) {
        val menu = PopupMenu(ThemeContexts.wrap(launcher), v)
        menu.menu.add(0, 1, 0, R.string.folder_select_apps)
        menu.menu.add(0, 2, 1, R.string.folder_sort)
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> source.selectApps()
                2 -> source.sort()
            }
            true
        }
        menu.show()
    }

    private fun saveName() {
        if (!showName) return
        source.rename(nameField.text?.toString()?.trim().orEmpty().ifEmpty { null })
    }

    private fun hideKeyboard() {
        launcher.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
    }

    // ---- contents ----

    private fun cellSize(): Pair<Int, Int> {
        val icon = (48 * resources.displayMetrics.density).toInt() * iconScale / 100
        val w = icon + style.dp(28)
        val h = icon + style.dp(if (showLabels) 34 else 16)
        return w to h
    }

    private fun bindContents(snapshot: FolderSnapshot) {
        if (!nameField.hasFocus()) nameField.setText(snapshot.name.orEmpty())
        val items = snapshot.entries
        val (cellW, cellH) = cellSize()
        val metrics = resources.displayMetrics
        val maxCols: Int
        val maxRows: Int
        if (immersive) {
            // What the insets, panel margins, header and dots leave of the screen.
            val w = (width.takeIf { it > 0 } ?: metrics.widthPixels) - systemInsets.left - systemInsets.right - style.dp(32)
            val h = (height.takeIf { it > 0 } ?: metrics.heightPixels) - systemInsets.top - systemInsets.bottom - style.dp(32 + 64 + 24)
            maxCols = (w / cellW).coerceIn(1, 6)
            maxRows = (h / cellH).coerceIn(1, 8)
        } else {
            maxCols = ((metrics.widthPixels - style.dp(48)) / cellW).coerceIn(1, 4)
            maxRows = ((metrics.heightPixels * 0.45f) / cellH).toInt().coerceIn(1, 4)
        }
        val grid = FolderMath.grid(
            items.size, prefs[Prefs.FOLDER_GRID_COLUMNS], prefs[Prefs.FOLDER_GRID_ROWS], maxCols, maxRows, paged,
        )
        contentHolder.removeAllViews()
        dots.removeAllViews()
        if (paged) {
            val perPage = grid.columns * grid.visibleRows
            val pages = items.chunked(perPage.coerceAtLeast(1)).ifEmpty { listOf(emptyList()) }
            val rv = RecyclerView(launcher)
            rv.layoutManager = LinearLayoutManager(launcher, LinearLayoutManager.HORIZONTAL, false)
            rv.adapter = PageAdapter(pages, grid.columns, grid.visibleRows, cellW, cellH)
            rv.overScrollMode = View.OVER_SCROLL_NEVER
            PagerSnapHelper().attachToRecyclerView(rv)
            contentHolder.addView(rv, LayoutParams(grid.columns * cellW, grid.visibleRows * cellH))
            if (pages.size > 1) {
                buildDots(pages.size)
                rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                        if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                            val pos = (recyclerView.layoutManager as LinearLayoutManager).findFirstCompletelyVisibleItemPosition()
                            if (pos >= 0) selectDot(pos)
                        }
                    }
                })
            }
        } else {
            val page = GridPage(launcher, grid.columns, grid.totalRows.coerceAtLeast(1), cellW, cellH)
            items.forEach { page.addView(cell(it)) }
            val scroll = ScrollView(launcher).apply { isVerticalScrollBarEnabled = false; addView(page) }
            contentHolder.addView(scroll, LayoutParams(grid.columns * cellW, grid.visibleRows * cellH))
        }
        dots.visibility = when {
            dots.childCount > 0 -> View.VISIBLE
            immersive -> View.INVISIBLE // keeps the contents centred at the same height
            else -> View.GONE
        }
    }

    private fun buildDots(n: Int) {
        repeat(n) { i ->
            dots.addView(View(launcher).apply {
                background = style.rounded(colors.secondaryText, style.dpf(3f))
                alpha = if (i == 0) 1f else 0.3f
            }, LinearLayout.LayoutParams(style.dp(6), style.dp(6)).apply { marginStart = style.dp(3); marginEnd = style.dp(3) })
        }
    }

    private fun selectDot(i: Int) {
        for (k in 0 until dots.childCount) dots.getChildAt(k).alpha = if (k == i) 1f else 0.3f
    }

    private inner class PageAdapter(
        private val pages: List<List<Any>>, private val cols: Int, private val rows: Int,
        private val cellW: Int, private val cellH: Int,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val page = GridPage(launcher, cols, rows, cellW, cellH)
            page.layoutParams = RecyclerView.LayoutParams(cols * cellW, rows * cellH)
            return object : RecyclerView.ViewHolder(page) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val page = holder.itemView as GridPage
            page.removeAllViews()
            pages[position].forEach { page.addView(cell(it)) }
        }

        override fun getItemCount() = pages.size
    }

    private fun cell(entry: Any): View {
        val v = IconView(launcher)
        v.useSurfaceStyle(textColor)
        v.iconScalePercent = iconScale
        v.showLabel = showLabels
        v.setPadding(0, style.dp(8), 0, 0)
        source.bindCell(v, entry, this)
        return v
    }

    // ---- show / layout / close ----

    fun show() {
        launcher.overlayLayer.addView(this, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        ViewCompat.requestApplyInsets(this)
        // Immersive: blur what's behind (API 31+); older devices just get the dim scrim.
        if (immersive && Build.VERSION.SDK_INT >= 31) {
            val blur = RenderEffect.createBlurEffect(style.dpf(24f), style.dpf(24f), Shader.TileMode.CLAMP)
            backdrop.forEach { it.setRenderEffect(blur) }
        }
        job = CoroutineScope(Dispatchers.Main).launch {
            source.updates.collect { snap ->
                if (snap == null || snap.entries.isEmpty()) close(animate = false) else bindContents(snap)
            }
        }
        if (immersive) SystemBars.apply(launcher)
        if (!PopupStyle.animationsOff(launcher)) {
            card.alpha = 0f
            val from = if (immersive) 0.95f else 0.85f
            card.scaleX = from; card.scaleY = from
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
            if (immersive) { alpha = 0f; animate().alpha(1f).setDuration(180).start() }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!immersive) positionCard()
    }

    /** Window: centred on the folder icon, kept on screen and above the IME. */
    private fun positionCard() {
        val w = card.measuredWidth; val h = card.measuredHeight
        if (w == 0 || width == 0) return
        val margin = style.dp(12)
        val minL = systemInsets.left + margin
        val maxL = width - systemInsets.right - margin - w
        val minT = systemInsets.top + margin
        val bottomLimit = height - maxOf(systemInsets.bottom, imeBottom) - margin
        var l: Int; var t: Int
        val a = anchor
        if (a != null && a.isAttachedToWindow) {
            val r = PopupStyle.rectIn(a, this)
            l = r.centerX() - w / 2
            t = r.centerY() - h / 2
        } else {
            l = (width - w) / 2
            t = (height - h) / 2
        }
        l = l.coerceIn(minL, maxL.coerceAtLeast(minL))
        t = t.coerceIn(minT, (bottomLimit - h).coerceAtLeast(minT))
        card.pivotX = w / 2f; card.pivotY = h / 2f
        card.layout(l, t, l + w, t + h)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (nameField.hasFocus()) { nameField.clearFocus(); hideKeyboard() } else close(true)
        }
        return true
    }

    fun close(animate: Boolean) {
        if (closing) return
        closing = true
        saveName()
        hideKeyboard()
        job?.cancel()
        onClosed()
        if (immersive) SystemBars.apply(launcher)
        if (Build.VERSION.SDK_INT >= 31 && immersive) backdrop.forEach { it.setRenderEffect(null) }
        val remove = { (parent as? ViewGroup)?.removeView(this) }
        if (animate && !PopupStyle.animationsOff(launcher)) {
            card.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(140).withEndAction { remove() }.start()
            if (immersive) animate().alpha(0f).setDuration(140).start()
        } else remove()
    }
}
