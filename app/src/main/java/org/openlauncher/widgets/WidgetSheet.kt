package org.openlauncher.widgets

import android.annotation.SuppressLint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import android.widget.Toast
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.ThemeSurface
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import kotlin.math.min

/**
 * The widget sheet shown at the bottom of edit mode: a draggable Material bottom sheet (drag the
 * handle up for full screen) with a search field and one expandable row per app.
 * Long-pressing a preview starts a home drag with a [DragPayload.Widget] or [DragPayload.BuiltIn].
 *
 * With [onPick] set it is the feed's widget picker instead: app widgets only (no built-in items or
 * shortcuts), and tapping a preview hands its provider to [onPick].
 */
@SuppressLint("ViewConstructor")
class WidgetSheet(
    private val launcher: Launcher,
    private val scope: CoroutineScope,
    private val onPick: ((android.appwidget.AppWidgetProviderInfo) -> Unit)? = null,
) {

    private val ctx = launcher
    private val dp = ctx.resources.displayMetrics.density
    private fun Int.dp() = (this * dp).toInt()

    // Edit-mode chrome: Style → Home screen colours (theming engine).
    private val colors = LauncherTheme.get(launcher).colors(ThemeSurface.HOME)
    private val colorSurface = colors.background
    private val colorPreviewBg = colors.container
    private val colorOnSurface = colors.text
    private val colorOnSurfaceVariant = colors.secondaryText

    val root = CoordinatorLayout(ctx)
    private val sheet = LinearLayout(ctx)
    private val behavior: BottomSheetBehavior<LinearLayout>
    private val search = EditText(ctx)
    private val list = RecyclerView(ctx)
    private val empty = TextView(ctx)
    private val adapter = GroupAdapter()

    private var groups: List<SheetGroup> = emptyList()
    private var shown: List<Pair<SheetGroup, List<SheetEntry>>> = emptyList()
    private val expanded = HashSet<String>()
    private val previewCache = HashMap<String, Drawable?>()
    private var loadJob: Job? = null
    private var lastRawX = 0f
    private var lastRawY = 0f

    /** Called once the sheet finished hiding (user swiped it away or [hide] completed). */
    var onHidden: (() -> Unit)? = null

    /** Called right after a preview drag was handed to the home drag controller. */
    var onDragStarted: (() -> Unit)? = null

    init {
        val handle = View(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = 2f * dp; setColor(colorOnSurfaceVariant) }
            alpha = 0.4f
        }
        sheet.orientation = LinearLayout.VERTICAL
        sheet.background = GradientDrawable().apply {
            setColor(colorSurface)
            val r = 28f * dp
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        sheet.elevation = 8f * dp
        sheet.isClickable = true // keep touches from falling through to the page behind
        sheet.addView(handle, LinearLayout.LayoutParams(32.dp(), 4.dp()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = 12.dp(); bottomMargin = 8.dp()
        })

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dp(), 4.dp(), 16.dp(), 8.dp())
        }
        header.addView(TextView(ctx).apply {
            setText(if (onPick != null) R.string.widgets_picker_title else R.string.widgets_sheet_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(colorOnSurface)
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        search.apply {
            setHint(R.string.widgets_search_hint)
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(colorOnSurface)
            setHintTextColor(colorOnSurfaceVariant)
            background = GradientDrawable().apply { cornerRadius = 24f * dp; setColor(colorPreviewBg) }
            setPadding(16.dp(), 10.dp(), 16.dp(), 10.dp())
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                ContextCompat.getDrawable(ctx, R.drawable.widgets_ic_search)?.mutate()?.apply { setTint(colorOnSurfaceVariant) }, null, null, null,
            )
            compoundDrawablePadding = 8.dp()
            setOnFocusChangeListener { _, has -> if (has) behavior.state = BottomSheetBehavior.STATE_EXPANDED }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = applyFilter()
            })
        }
        header.addView(search, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = 16.dp() })
        sheet.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val body = FrameLayout(ctx)
        list.layoutManager = LinearLayoutManager(ctx)
        list.adapter = adapter
        list.clipToPadding = false
        list.itemAnimator = null
        body.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        empty.apply {
            setText(R.string.widgets_no_results)
            setTextColor(colorOnSurfaceVariant)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        body.addView(empty, FrameLayout.LayoutParams(MATCH_PARENT, 120.dp()))
        sheet.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        root.addView(sheet, CoordinatorLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
            behavior = BottomSheetBehavior<LinearLayout>()
        })
        @Suppress("UNCHECKED_CAST")
        behavior = (sheet.layoutParams as CoordinatorLayout.LayoutParams).behavior as BottomSheetBehavior<LinearLayout>
        behavior.isHideable = false
        behavior.skipCollapsed = false
        behavior.isFitToContents = true
        behavior.peekHeight = (ctx.resources.displayMetrics.heightPixels * 0.42f).toInt()
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                when (newState) {
                    BottomSheetBehavior.STATE_HIDDEN -> if (hiding) finishHide()
                    BottomSheetBehavior.STATE_COLLAPSED -> {
                        hideKeyboard()
                        // Hideable only for the entry animation; the user can't swipe it away.
                        if (!hiding) behavior.isHideable = false
                    }
                    BottomSheetBehavior.STATE_EXPANDED -> if (!hiding) behavior.isHideable = false
                }
            }
            override fun onSlide(bottomSheet: View, slideOffset: Float) {}
        })

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            topInset = bars.top
            fitSheetHeight()
            list.setPadding(0, 0, 0, maxOf(bars.bottom, ime.bottom) + 8.dp())
            insets
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitSheetHeight() }
    }

    private var topInset = 0

    /**
     * Keeps the expanded sheet below the status bar by sizing it to the parent minus the inset
     * (fit-to-contents then expands to that offset). Padding the CoordinatorLayout instead would
     * shift the collapsed sheet down by the inset on every later layout pass (BottomSheetBehavior
     * offsets from the padded child top), which made it drop after edit-mode page changes.
     */
    private fun fitSheetHeight() {
        val h = root.height
        if (h <= 0) return
        val want = h - topInset
        val lp = sheet.layoutParams
        if (lp.height != want) {
            lp.height = want
            sheet.layoutParams = lp
        }
    }

    // ---- show / hide ----

    fun show() {
        if (launcher.app.prefs[Prefs.LF_DISABLE_ANIMATIONS]) {
            behavior.state = BottomSheetBehavior.STATE_COLLAPSED
        } else {
            // Start below the screen, then animate up to the peek height.
            behavior.isHideable = true
            behavior.state = BottomSheetBehavior.STATE_HIDDEN
            val target = if (onPick != null) BottomSheetBehavior.STATE_EXPANDED else BottomSheetBehavior.STATE_COLLAPSED
            root.doOnLayout {
                root.post { if (!hiding) behavior.state = target }
            }
        }
        ViewCompat.requestApplyInsets(root)
        reload()
    }

    /** Animates the sheet away; [onHidden] fires when it's gone. */
    fun hide(animate: Boolean) {
        hiding = true
        hideKeyboard()
        if (!animate || launcher.app.prefs[Prefs.LF_DISABLE_ANIMATIONS] || !root.isLaidOut) {
            finishHide()
            return
        }
        behavior.isHideable = true
        behavior.state = BottomSheetBehavior.STATE_HIDDEN
    }

    private var hiding = false
    private var hidden = false
    private fun finishHide() {
        if (hidden) return
        hidden = true
        loadJob?.cancel()
        onHidden?.invoke()
    }

    private fun hideKeyboard() {
        if (!search.hasFocus()) return
        search.clearFocus()
        ctx.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
    }

    // ---- data ----

    private fun reload() {
        loadJob?.cancel()
        loadJob = scope.launch {
            val loaded = withContext(Dispatchers.Default) { runCatching { WidgetCatalog(ctx).load() }.getOrDefault(emptyList()) }
            groups = if (onPick == null) loaded else loaded.mapNotNull { g ->
                if (g.key == WidgetCatalog.BUILT_IN_KEY) return@mapNotNull null
                val widgets = g.entries.filterIsInstance<SheetEntry.Provider>()
                if (widgets.isEmpty()) null else SheetGroup(g.key, g.label, g.icon, widgets)
            }
            applyFilter()
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun applyFilter() {
        shown = SheetFilter.filter(groups, search.text?.toString().orEmpty(), { it.label }, { it.entries }, { it.label })
        empty.visibility = if (shown.isEmpty() && groups.isNotEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private val filtering get() = !search.text.isNullOrBlank()

    private fun countLine(g: SheetGroup): String {
        val r = ctx.resources
        val parts = ArrayList<String>()
        if (g.widgetCount > 0) parts += r.getQuantityString(R.plurals.widgets_count_widgets, g.widgetCount, g.widgetCount)
        if (g.shortcutCount > 0) parts += r.getQuantityString(R.plurals.widgets_count_shortcuts, g.shortcutCount, g.shortcutCount)
        return parts.joinToString(r.getString(R.string.widgets_count_separator))
    }

    // ---- rows ----

    private inner class GroupHolder(val row: LinearLayout) : RecyclerView.ViewHolder(row) {
        val icon = ImageView(ctx)
        val title = TextView(ctx)
        val count = TextView(ctx)
        val chevron = ImageView(ctx)
        val strip = LinearLayout(ctx)
        val scroller = HorizontalScrollView(ctx)

        init {
            row.orientation = LinearLayout.VERTICAL
            row.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            val header = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(24.dp(), 12.dp(), 20.dp(), 12.dp())
                isClickable = true
                isFocusable = true
                val tv = TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
            }
            header.addView(icon, LinearLayout.LayoutParams(40.dp(), 40.dp()))
            val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(16.dp(), 0, 8.dp(), 0) }
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            title.setTextColor(colorOnSurface)
            count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            count.setTextColor(colorOnSurfaceVariant)
            texts.addView(title)
            texts.addView(count)
            header.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            chevron.setImageResource(R.drawable.widgets_ic_expand)
            chevron.setColorFilter(colorOnSurfaceVariant)
            chevron.contentDescription = ctx.getString(R.string.widgets_expand)
            header.addView(chevron, LinearLayout.LayoutParams(24.dp(), 24.dp()))
            row.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

            strip.orientation = LinearLayout.HORIZONTAL
            strip.setPadding(16.dp(), 0, 16.dp(), 12.dp())
            scroller.isHorizontalScrollBarEnabled = false
            scroller.addView(strip, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            row.addView(scroller, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

            header.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || filtering) return@setOnClickListener
                val key = shown[pos].first.key
                if (!expanded.remove(key)) expanded += key
                adapter.notifyItemChanged(pos)
            }
        }
    }

    private inner class GroupAdapter : RecyclerView.Adapter<GroupHolder>() {
        override fun getItemCount() = shown.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = GroupHolder(LinearLayout(ctx))
        override fun onBindViewHolder(h: GroupHolder, position: Int) {
            val (group, entries) = shown[position]
            h.icon.setImageDrawable(group.icon)
            h.title.text = group.label
            h.count.text = countLine(group)
            val isOpen = filtering || group.key in expanded
            h.chevron.rotation = if (isOpen) 180f else 0f
            h.strip.removeAllViews()
            h.scroller.visibility = if (isOpen) View.VISIBLE else View.GONE
            if (isOpen) {
                h.scroller.scrollTo(0, 0)
                entries.forEach { h.strip.addView(previewCard(group, it)) }
            }
        }
    }

    // ---- preview cards ----

    @SuppressLint("ClickableViewAccessibility")
    private fun previewCard(group: SheetGroup, entry: SheetEntry): View {
        val maxW = 240.dp()
        val maxH = 150.dp()
        val unit = 60.dp()
        val boxW = min(maxW, maxOf(88.dp(), entry.spanX * unit))
        val boxH = min(maxH, maxOf(72.dp(), entry.spanY * unit))

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8.dp(), 4.dp(), 8.dp(), 4.dp())
        }
        val box = FrameLayout(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = 16f * dp; setColor(colorPreviewBg) }
            clipToOutline = true
            isLongClickable = true
            isClickable = true
        }
        card.addView(box, LinearLayout.LayoutParams(boxW, boxH))
        val name = TextView(ctx).apply {
            text = entry.label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(colorOnSurface)
            maxLines = 2
            maxWidth = boxW
            setPadding(4.dp(), 6.dp(), 4.dp(), 0)
        }
        val size = TextView(ctx).apply {
            text = ctx.getString(R.string.widgets_size_format, entry.spanX, entry.spanY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colorOnSurfaceVariant)
            setPadding(4.dp(), 0, 4.dp(), 0)
        }
        card.addView(name, LinearLayout.LayoutParams(boxW, WRAP_CONTENT))
        card.addView(size, LinearLayout.LayoutParams(boxW, WRAP_CONTENT))

        fillPreview(box, entry, boxW, boxH, group)

        box.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
                lastRawX = ev.rawX; lastRawY = ev.rawY
            }
            false
        }
        if (onPick != null) {
            box.isLongClickable = false
            box.setOnClickListener { if (!hiding) (entry as? SheetEntry.Provider)?.let { onPick.invoke(it.info) } }
            return card
        }
        box.setOnClickListener { Toast.makeText(ctx, R.string.widgets_hold_to_place, Toast.LENGTH_SHORT).show() }
        box.setOnLongClickListener { v ->
            val payload = when (entry) {
                is SheetEntry.Provider -> DragPayload.Widget(entry.info, entry.spanX, entry.spanY)
                is SheetEntry.CreateShortcut -> DragPayload.BuiltIn(entry.kind, 1, 1)
                is SheetEntry.BuiltIn -> DragPayload.BuiltIn(entry.kind, entry.spanX, entry.spanY)
            }
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            launcher.drag.startDrag(payload, v, lastRawX, lastRawY, Surface.DESKTOP)
            // Per the DragController contract the source surface closes right after startDrag.
            onDragStarted?.invoke()
            true
        }
        return card
    }

    private fun fillPreview(box: FrameLayout, entry: SheetEntry, boxW: Int, boxH: Int, group: SheetGroup) {
        val image = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        when (entry) {
            is SheetEntry.BuiltIn -> {
                if (entry.kind == BuiltInKinds.SEARCH_BAR) {
                    val bar = org.openlauncher.ui.SearchBarView(ctx).apply {
                        org.openlauncher.search.SearchBarStyler.apply(this, launcher, openSearchOnClick = false)
                        rightIcon.isClickable = false
                        isClickable = false
                        isFocusable = false
                    }
                    box.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply {
                        setMargins(8.dp(), 0, 8.dp(), 0)
                    })
                    return
                }
                image.setImageDrawable(WidgetCatalog.builtInIcon(ctx, entry.iconRes, 48.dp()))
                box.addView(image, FrameLayout.LayoutParams(48.dp(), 48.dp(), Gravity.CENTER))
            }
            is SheetEntry.CreateShortcut -> {
                image.setImageDrawable(WidgetCatalog(ctx).shortcutIcon(entry) ?: group.icon)
                box.addView(image, FrameLayout.LayoutParams(48.dp(), 48.dp(), Gravity.CENTER))
            }
            is SheetEntry.Provider -> {
                val info = entry.info
                if (Build.VERSION.SDK_INT >= 31 && info.previewLayout != 0 && addLayoutPreview(box, entry, boxW, boxH)) return
                val pad = 8.dp()
                box.addView(image, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { setMargins(pad, pad, pad, pad) })
                val cacheKey = "${info.provider.flattenToString()}#${info.profile.hashCode()}"
                if (previewCache.containsKey(cacheKey)) {
                    image.setImageDrawable(previewCache[cacheKey] ?: group.icon)
                    return
                }
                image.setImageDrawable(group.icon)
                scope.launch {
                    val d = withContext(Dispatchers.IO) {
                        runCatching { info.loadPreviewImage(ctx, ctx.resources.displayMetrics.densityDpi) }.getOrNull()
                            ?: runCatching { info.loadIcon(ctx, ctx.resources.displayMetrics.densityDpi) }.getOrNull()
                    }
                    previewCache[cacheKey] = d
                    if (d != null && image.isAttachedToWindow) image.setImageDrawable(d)
                }
            }
        }
    }

    /** Renders an Android 12+ previewLayout at the widget's real size and scales it into the box. */
    @androidx.annotation.RequiresApi(31)
    private fun addLayoutPreview(box: FrameLayout, entry: SheetEntry.Provider, boxW: Int, boxH: Int): Boolean = runCatching {
        val grid = GridMetrics.estimate(ctx)
        val fullW = grid.cellWidthPx * entry.spanX
        val fullH = grid.cellHeightPx * entry.spanY
        val wrap = object : FrameLayout(ctx) {
            override fun onInterceptTouchEvent(ev: MotionEvent?) = true
            override fun onTouchEvent(event: MotionEvent?) = false
        }
        // Inflate synchronously: AppWidgetHostView would show "Couldn't add widget" for layouts it
        // can't inflate, while apply() throws and lets us fall back to the static preview image.
        val hv = RemoteViews(entry.info.provider.packageName, entry.info.previewLayout).apply(RemoteViewsInflationContext.wrap(ctx), wrap)
        val scale = min(boxW.toFloat() / fullW, boxH.toFloat() / fullH).coerceAtMost(1f)
        hv.pivotX = 0f
        hv.pivotY = 0f
        hv.scaleX = scale
        hv.scaleY = scale
        hv.translationX = (boxW - fullW * scale) / 2f
        hv.translationY = (boxH - fullH * scale) / 2f
        hv.isClickable = false
        // The wrapper blocks touches into the preview so the long-press goes to the box.
        wrap.addView(hv, FrameLayout.LayoutParams(fullW, fullH))
        box.addView(wrap, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        true
    }.getOrDefault(false)
}
