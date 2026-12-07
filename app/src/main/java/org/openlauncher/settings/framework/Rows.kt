package org.openlauncher.settings.framework

import android.content.Context
import android.content.SharedPreferences
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.tabs.TabLayout
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import org.openlauncher.R
import org.openlauncher.data.BoolPref
import org.openlauncher.data.EnumPref
import org.openlauncher.data.IntPref
import org.openlauncher.data.PaddingStep
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.settings.ColorMath
import org.openlauncher.settings.SettingsExtraPrefs
import kotlin.math.roundToInt

/**
 * One settings row. Rows are declared in a [ScreenScope], attached once, and re-bound whenever
 * any setting changes (so summaries and enabled/visible conditions stay current).
 */
abstract class Row {
    protected lateinit var ctx: Context
    protected lateinit var host: SettingsHost
    lateinit var view: View
        private set
    internal var enabledIf: (() -> Boolean)? = null
    internal var visibleIf: (() -> Boolean)? = null
    protected val prefs: SharedPreferences get() = host.prefs

    fun attach(ctx: Context, host: SettingsHost): View {
        this.ctx = ctx
        this.host = host
        view = create()
        bind()
        return view
    }

    protected abstract fun create(): View
    protected open fun onBind() {}

    fun bind() {
        if (!::view.isInitialized) return
        onBind()
        view.visibility = if (visibleIf?.invoke() == false) View.GONE else View.VISIBLE
        val enabled = enabledIf?.invoke() ?: true
        setEnabledDeep(view, enabled)
        view.alpha = if (enabled) 1f else 0.45f
        if (enabled) afterEnabled()
    }

    /** Runs after the enabled pass, for rows that disable only part of themselves. */
    protected open fun afterEnabled() {}

    private fun setEnabledDeep(v: View, enabled: Boolean) {
        v.isEnabled = enabled
        if (v is ViewGroup) for (i in 0 until v.childCount) setEnabledDeep(v.getChildAt(i), enabled)
    }
}

fun <R : Row> R.enabledWhen(f: () -> Boolean): R = apply { enabledIf = f }
fun <R : Row> R.visibleWhen(f: () -> Boolean): R = apply { visibleIf = f }

class HeaderRow(private val title: Int) : Row() {
    override fun create(): View = TextView(ctx).apply {
        setText(title)
        appearance(Attr.headerText)
        setTextColor(ctx.themeColor(Attr.primary))
        setPadding(dp(20), dp(24), dp(20), dp(6))
    }
}

class InfoRow(private val text: (Context) -> CharSequence) : Row() {
    private lateinit var tv: TextView
    override fun create(): View = TextView(ctx).apply {
        tv = this
        appearance(Attr.summaryText)
        setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
        setPadding(dp(20), dp(12), dp(20), dp(12))
    }
    override fun onBind() { tv.text = text(ctx) }
}

/** Title + summary + optional trailing view + optional content below. */
abstract class TextRow(protected val title: Int) : Row() {
    protected lateinit var titleView: TextView
    protected lateinit var summaryView: TextView

    protected open fun trailing(): View? = null
    protected open fun below(): View? = null
    protected open fun summary(): CharSequence? = null
    protected open val clickable: Boolean get() = true
    protected open fun onClick() {}

    override fun create(): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(16), dp(14))
            minimumHeight = dp(64)
        }
        val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        titleView = TextView(ctx).apply { setText(title); appearance(Attr.titleText) }
        summaryView = TextView(ctx).apply {
            appearance(Attr.summaryText)
            setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
        }
        texts.addView(titleView)
        texts.addView(summaryView)
        line.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        trailing()?.let {
            val lp = it.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            line.addView(it, lp.apply { marginStart = ctx.dp(12) })
        }
        root.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        below()?.let { root.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        if (clickable) {
            root.selectableBackground()
            root.setOnClickListener { onClick() }
        }
        return root
    }

    override fun onBind() {
        val s = summary()
        summaryView.text = s
        summaryView.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
    }
}

/**
 * On/off row. [onToggle] can intercept a change (e.g. to ask for a permission first); call
 * `commit()` to store it.
 */
class SwitchRow(
    private val pref: BoolPref,
    title: Int,
    private val summaryRes: Int = 0,
    private val onToggle: ((newValue: Boolean, commit: () -> Unit) -> Unit)? = null,
) : TextRow(title) {
    private lateinit var sw: MaterialSwitch

    override fun trailing(): View = MaterialSwitch(ctx).apply {
        sw = this
        isClickable = false
        isFocusable = false
    }

    override fun summary(): CharSequence? = if (summaryRes != 0) ctx.getText(summaryRes) else null

    override fun onClick() {
        val next = !prefs[pref]
        val commit = { prefs.set(pref, next) }
        onToggle?.invoke(next, commit) ?: commit()
    }

    override fun onBind() {
        super.onBind()
        sw.isChecked = prefs[pref]
    }
}

/**
 * Integer slider with −/+ buttons. With [matchPref], a "Match desktop size" checkbox stores -1
 * (the Prefs convention) and shows [matchPref]'s value.
 */
class SliderRow(
    private val pref: IntPref,
    title: Int,
    private val min: Int,
    private val max: Int,
    private val step: Int = 1,
    private val unit: String = "",
    private val matchPref: IntPref? = null,
    private val format: ((Int) -> String)? = null,
) : TextRow(title) {
    var onLive: ((Int) -> Unit)? = null
    private lateinit var valueView: TextView
    private lateinit var slider: Slider
    private var match: MaterialCheckBox? = null
    private lateinit var minus: View
    private lateinit var plus: View
    private var dragging = false

    override val clickable get() = false

    private fun label(v: Int) = format?.invoke(v) ?: "$v$unit"
    private fun snap(v: Int): Int = (min + ((v - min).toFloat() / step).roundToInt() * step).coerceIn(min, max)
    private fun isMatching() = matchPref != null && prefs[pref] < 0
    private fun current(): Int = snap(if (isMatching()) prefs[matchPref!!] else prefs[pref])

    override fun trailing(): View = TextView(ctx).apply {
        valueView = this
        appearance(Attr.summaryText)
        setTextColor(ctx.themeColor(Attr.primary))
    }

    override fun below(): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        slider = Slider(ctx).apply {
            valueFrom = min.toFloat()
            valueTo = max.toFloat()
            stepSize = step.toFloat()
            setLabelFormatter { label(it.roundToInt()) }
            addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                valueView.text = label(value.roundToInt())
                onLive?.invoke(value.roundToInt())
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(s: Slider) { dragging = true }
                override fun onStopTrackingTouch(s: Slider) {
                    dragging = false
                    prefs.set(pref, s.value.roundToInt())
                }
            })
        }
        minus = stepButton("−") { -step }
        plus = stepButton("+") { step }
        line.addView(minus, LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)))
        line.addView(slider, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        line.addView(plus, LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)))
        box.addView(line)
        if (matchPref != null) {
            match = MaterialCheckBox(ctx).apply {
                setText(R.string.settings_match_desktop)
                setOnClickListener {
                    prefs.set(pref, if (isChecked) -1 else prefs[matchPref])
                }
            }
            box.addView(match)
        }
        return box
    }

    private fun stepButton(text: String, delta: () -> Int) = TextView(ctx).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        contentDescription = if (text == "+") ctx.getString(R.string.settings_increase) else ctx.getString(R.string.settings_decrease)
        val tv = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        setBackgroundResource(tv.resourceId)
        setOnClickListener {
            val next = snap(current() + delta())
            prefs.set(pref, next)
            onLive?.invoke(next)
        }
    }

    override fun onBind() {
        super.onBind()
        if (dragging) return
        val v = current()
        slider.value = v.toFloat()
        valueView.text = if (isMatching()) ctx.getString(R.string.settings_match_desktop_short) else label(v)
        match?.isChecked = isMatching()
    }

    override fun afterEnabled() {
        if (isMatching()) {
            slider.isEnabled = false
            minus.isEnabled = false
            plus.isEnabled = false
        }
    }
}

/** Single choice from an enum, labels from a string-array in enum order; [only] limits the options. */
class ChoiceRow<E : Enum<E>>(
    private val pref: EnumPref<E>,
    title: Int,
    private val entries: Int,
    private val only: List<E>? = null,
    /** Extra options behind a trailing "[moreLabel]" item that opens a second list. */
    private val more: List<E> = emptyList(),
    private val moreLabel: Int = 0,
) : TextRow(title) {
    @Suppress("UNCHECKED_CAST")
    private val all: Array<E> get() = pref.default.declaringJavaClass.enumConstants as Array<E>
    private val options get() = only ?: all.toList()

    private fun labelOf(e: E): String {
        val labels = ctx.resources.getStringArray(entries)
        return labels.getOrNull(e.ordinal) ?: e.name
    }

    override fun summary(): CharSequence = labelOf(prefs[pref])

    override fun onClick() {
        val opts = options
        val current = prefs[pref]
        val hasMore = more.isNotEmpty() && moreLabel != 0
        val labels = opts.map { labelOf(it) } + if (hasMore) listOf(ctx.getString(moreLabel)) else emptyList()
        val checked = opts.indexOf(current).takeIf { it >= 0 } ?: if (hasMore && current in more) opts.size else -1
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { d, which ->
                d.dismiss()
                if (which < opts.size) prefs.set(pref, opts[which]) else pickMore()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pickMore() {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(moreLabel)
            .setSingleChoiceItems(more.map { labelOf(it) }.toTypedArray(), more.indexOf(prefs[pref])) { d, which ->
                prefs.set(pref, more[which])
                d.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

/** Rows × columns, edited with the stepper dialog. With [allowAuto], 0 × 0 means Auto. */
class GridRow(
    private val rowsPref: IntPref,
    private val colsPref: IntPref,
    title: Int,
    private val rowRange: IntRange,
    private val colRange: IntRange,
    private val allowAuto: Boolean = false,
) : TextRow(title) {
    override fun summary(): CharSequence {
        val r = prefs[rowsPref]; val c = prefs[colsPref]
        return if (allowAuto && (r <= 0 || c <= 0)) ctx.getString(R.string.settings_auto) else ctx.getString(R.string.settings_grid_value, r, c)
    }

    override fun onClick() = Dialogs.grid(ctx, title, prefs[rowsPref], prefs[colsPref], rowRange, colRange, allowAuto) { r, c ->
        prefs.edit().putInt(rowsPref.key, r).putInt(colsPref.key, c).apply()
    }
}

/** Horizontal × vertical padding steps, edited over a live wallpaper preview. */
class PaddingRow(
    private val hPref: EnumPref<PaddingStep>,
    private val vPref: EnumPref<PaddingStep>,
    title: Int,
    private val rowsPref: IntPref,
    private val colsPref: IntPref,
) : TextRow(title) {
    override fun summary(): CharSequence {
        val labels = ctx.resources.getStringArray(R.array.settings_padding_entries)
        return ctx.getString(R.string.settings_padding_value, labels[prefs[hPref].ordinal], labels[prefs[vPref].ordinal])
    }

    override fun onClick() = Dialogs.padding(ctx, title, prefs[hPref], prefs[vPref], prefs[rowsPref], prefs[colsPref]) { h, v ->
        prefs.edit().putString(hPref.key, h.name).putString(vPref.key, v.name).apply()
    }
}

/** Colour with a swatch; opens the swatch grid + hex/HSV picker. */
class ColorRow(
    private val pref: IntPref,
    title: Int,
    private val allowAlpha: Boolean = false,
    private val allowSystem: Boolean = true,
) : TextRow(title) {
    private lateinit var swatch: View

    override fun trailing(): View = View(ctx).apply {
        swatch = this
        layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
    }

    override fun summary(): CharSequence {
        val c = prefs[pref]
        return if (allowSystem && c == SettingsExtraPrefs.SYSTEM_COLOR) ctx.getString(R.string.settings_color_system)
        else ColorMath.toHex(c, allowAlpha)
    }

    override fun onClick() = Dialogs.color(ctx, title, prefs[pref], allowAlpha, allowSystem, pref.default) { prefs.set(pref, it) }

    override fun onBind() {
        super.onBind()
        val c = prefs[pref]
        val shown = if (allowSystem && c == SettingsExtraPrefs.SYSTEM_COLOR) ctx.themeColor(Attr.primary) else c
        swatch.background = swatchDrawable(ctx, shown)
    }
}

/** Minutes-after-midnight with a time picker. */
class TimeRow(private val pref: IntPref, title: Int) : TextRow(title) {
    override fun summary(): CharSequence = org.openlauncher.theme.ThemeModeLogic.formatMinutes(prefs[pref])
    override fun onClick() {
        val m = prefs[pref]
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(m / 60).setMinute(m % 60).setTitleText(title).build()
        picker.addOnPositiveButtonClickListener { prefs.set(pref, picker.hour * 60 + picker.minute) }
        picker.show(host.activity.supportFragmentManager, "time")
    }
}

/** Navigates to another screen. */
class NavRow(title: Int, private val target: String, private val summaryFn: ((Context) -> CharSequence?)? = null) : TextRow(title) {
    override fun summary() = summaryFn?.invoke(ctx)
    override fun onClick() = host.open(target)
}

/** Free action with a computed summary. */
class ActionRow(
    title: Int,
    private val summaryFn: ((Context) -> CharSequence?)? = null,
    private val action: (SettingsHost) -> Unit,
) : TextRow(title) {
    override fun summary() = summaryFn?.invoke(ctx)
    override fun onClick() = action(host)
}

/** Arbitrary view (previews). [onBindView] runs on every re-bind. */
class CustomRow(private val factory: (Context, SettingsHost) -> View, private val onBindView: ((View) -> Unit)? = null) : Row() {
    override fun create(): View = factory(ctx, host)
    override fun onBind() { onBindView?.invoke(view) }
}

/** Tabs (e.g. Home | Drawer) each holding its own rows. */
class TabsRow(private val stateKey: String, private val tabs: List<Pair<Int, ScreenScope.() -> Unit>>) : Row() {
    private var children: List<Row> = emptyList()
    private lateinit var container: LinearLayout

    override fun create(): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tabLayout = TabLayout(ctx).apply {
            tabMode = TabLayout.MODE_FIXED
            tabs.forEach { addTab(newTab().setText(it.first)) }
        }
        container = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        box.addView(tabLayout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        box.addView(container, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val start = (host.tabState[stateKey] ?: 0).coerceIn(0, tabs.size - 1)
        tabLayout.getTabAt(start)?.select()
        show(start)
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { host.tabState[stateKey] = tab.position; show(tab.position) }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        return box
    }

    private fun show(index: Int) {
        container.removeAllViews()
        val scope = ScreenScope(ctx, host)
        tabs[index].second(scope)
        children = scope.rows
        children.forEach { container.addView(it.attach(ctx, host), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    override fun onBind() { children.forEach { it.bind() } }
}

/** Thin divider between groups. */
class DividerRow : Row() {
    override fun create(): View = FrameLayout(ctx).apply {
        val line = View(ctx).apply { setBackgroundColor(ctx.themeColor(com.google.android.material.R.attr.colorOutlineVariant)) }
        addView(line, FrameLayout.LayoutParams(MATCH_PARENT, 1).apply { setMargins(dp(20), dp(8), dp(20), dp(8)) })
    }
}
