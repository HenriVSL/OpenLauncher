package org.openlauncher.settings.framework

import android.content.Context
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.openlauncher.R
import org.openlauncher.data.PaddingStep
import org.openlauncher.settings.ColorMath
import org.openlauncher.settings.SettingsExtraPrefs
import kotlin.math.roundToInt

/** The grid stepper, padding and colour picker dialogs. */
object Dialogs {

    // ---- Rows × columns stepper ----

    fun grid(
        ctx: Context, title: Int, rows: Int, cols: Int, rowRange: IntRange, colRange: IntRange, allowAuto: Boolean,
        onOk: (rows: Int, cols: Int) -> Unit,
    ) {
        var r = if (rows > 0) rows.coerceIn(rowRange) else rowRange.first.coerceAtLeast(3).coerceAtMost(rowRange.last)
        var c = if (cols > 0) cols.coerceIn(colRange) else colRange.first.coerceAtLeast(3).coerceAtMost(colRange.last)
        val preview = GridPreviewView(ctx).apply { this.rows = r; this.cols = c }
        val box = vbox(ctx)
        box.addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(12) })
        val auto = if (allowAuto) MaterialCheckBox(ctx).apply { setText(R.string.settings_auto); isChecked = rows <= 0 || cols <= 0 } else null
        val rowStepper = stepper(ctx, R.string.settings_rows, r, rowRange) { r = it; preview.rows = it }
        val colStepper = stepper(ctx, R.string.settings_columns, c, colRange) { c = it; preview.cols = it }
        box.addView(rowStepper)
        box.addView(colStepper)
        auto?.let {
            box.addView(it)
            fun sync() { val on = it.isChecked; rowStepper.alpha = if (on) 0.4f else 1f; colStepper.alpha = rowStepper.alpha; setEnabledDeep(rowStepper, !on); setEnabledDeep(colStepper, !on) }
            it.setOnCheckedChangeListener { _, _ -> sync() }
            sync()
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(scroll(ctx, box))
            .setPositiveButton(android.R.string.ok) { _, _ -> if (auto?.isChecked == true) onOk(0, 0) else onOk(r, c) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun stepper(ctx: Context, label: Int, start: Int, range: IntRange, onChange: (Int) -> Unit): View {
        var value = start
        val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        line.addView(TextView(ctx).apply { setText(label); appearance(Attr.titleText) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val valueView = TextView(ctx).apply {
            text = value.toString()
            gravity = Gravity.CENTER
            appearance(com.google.android.material.R.attr.textAppearanceTitleLarge)
        }
        fun button(text: String, delta: Int) = TextView(ctx).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            contentDescription = ctx.getString(if (delta > 0) R.string.settings_increase else R.string.settings_decrease)
            val tv = TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener {
                value = (value + delta).coerceIn(range)
                valueView.text = value.toString()
                onChange(value)
            }
        }
        line.addView(button("−", -1), LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
        line.addView(valueView, LinearLayout.LayoutParams(ctx.dp(48), WRAP_CONTENT))
        line.addView(button("+", 1), LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
        return line
    }

    // ---- Padding ----

    fun padding(
        ctx: Context, title: Int, h: PaddingStep, v: PaddingStep, rows: Int, cols: Int,
        onOk: (PaddingStep, PaddingStep) -> Unit,
    ) {
        val steps = PaddingStep.entries
        val labels = ctx.resources.getStringArray(R.array.settings_padding_entries)
        var ph = h; var pv = v
        val preview = GridPreviewView(ctx).apply { this.rows = rows; this.cols = cols; padH = h; padV = v }
        val box = vbox(ctx)
        box.addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(12) })
        fun stepSlider(label: Int, start: PaddingStep, onChange: (PaddingStep) -> Unit) {
            val caption = TextView(ctx).apply { appearance(Attr.titleText) }
            fun caption(s: PaddingStep) { caption.text = ctx.getString(R.string.settings_label_value, ctx.getString(label), labels[s.ordinal]) }
            caption(start)
            box.addView(caption)
            box.addView(Slider(ctx).apply {
                valueFrom = 0f; valueTo = (steps.size - 1).toFloat(); stepSize = 1f
                value = start.ordinal.toFloat()
                setLabelFormatter { labels[it.roundToInt()] }
                addOnChangeListener { _, value, _ -> val s = steps[value.roundToInt()]; caption(s); onChange(s) }
            })
        }
        stepSlider(R.string.settings_horizontal, h) { ph = it; preview.padH = it }
        stepSlider(R.string.settings_vertical, v) { pv = it; preview.padV = it }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(scroll(ctx, box))
            .setPositiveButton(android.R.string.ok) { _, _ -> onOk(ph, pv) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---- Colour picker ----

    /**
     * Swatch grid (system palette tones on Android 12+, then hues × six shades), hex field, HSV
     * sliders and, with [allowAlpha], a transparency slider. [allowSystem] adds a "System palette"
     * choice stored as [SettingsExtraPrefs.SYSTEM_COLOR].
     */
    fun color(
        ctx: Context, title: Int, current: Int, allowAlpha: Boolean, allowSystem: Boolean, default: Int,
        onOk: (Int) -> Unit,
    ) {
        val isSystemStart = allowSystem && current == SettingsExtraPrefs.SYSTEM_COLOR
        var system = isSystemStart
        var color = if (isSystemStart) ctx.themeColor(Attr.primary) else current
        if (!allowAlpha) color = ColorMath.withAlpha(color, 255)
        var updating = false
        var systemBox: MaterialCheckBox? = null

        val box = vbox(ctx)
        val preview = TextView(ctx).apply {
            gravity = Gravity.CENTER
            minHeight = ctx.dp(48)
            appearance(Attr.titleText)
        }
        box.addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, ctx.dp(48)).apply { bottomMargin = ctx.dp(12) })

        val hexLayout = TextInputLayout(ctx).apply { hint = ctx.getString(R.string.settings_color_hex) }
        val hex = TextInputEditText(hexLayout.context).apply {
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(9))
        }
        hexLayout.addView(hex)
        val hue = Slider(ctx).apply { valueFrom = 0f; valueTo = 360f }
        val sat = Slider(ctx).apply { valueFrom = 0f; valueTo = 100f }
        val val_ = Slider(ctx).apply { valueFrom = 0f; valueTo = 100f }
        val alpha = Slider(ctx).apply { valueFrom = 0f; valueTo = 100f; stepSize = 1f; setLabelFormatter { "${it.roundToInt()}%" } }

        fun refresh(fromHex: Boolean = false, fromHsv: Boolean = false) {
            updating = true
            val shown = if (system) ctx.getString(R.string.settings_color_system) else ColorMath.toHex(color, allowAlpha)
            preview.text = shown
            preview.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = ctx.dp(12).toFloat()
                setColor(color)
                setStroke(ctx.dp(1), ctx.themeColor(com.google.android.material.R.attr.colorOutline))
            }
            preview.setTextColor(if (ColorMath.isLight(color) || ColorMath.alpha(color) < 100) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            if (!fromHex) hex.setText(ColorMath.toHex(color, allowAlpha))
            if (!fromHsv) {
                val hsv = ColorMath.toHsv(color)
                hue.value = hsv[0].coerceIn(0f, 360f)
                sat.value = (hsv[1] * 100).coerceIn(0f, 100f)
                val_.value = (hsv[2] * 100).coerceIn(0f, 100f)
            }
            alpha.value = ColorMath.transparencyOf(color).toFloat().coerceIn(0f, 100f)
            systemBox?.isChecked = system
            updating = false
        }

        fun pick(c: Int) {
            system = false
            color = if (allowAlpha) ColorMath.withAlpha(c, ColorMath.alpha(color).let { if (it == 0) 255 else it }) else c
            refresh()
        }

        if (allowSystem) {
            box.addView(MaterialCheckBox(ctx).apply {
                systemBox = this
                setText(R.string.settings_color_system)
                isChecked = system
                setOnCheckedChangeListener { _, checked ->
                    if (updating) return@setOnCheckedChangeListener
                    system = checked
                    if (checked) color = ctx.themeColor(Attr.primary)
                    refresh()
                }
            })
        }

        val gridColors = ArrayList<List<Int>>()
        if (Build.VERSION.SDK_INT >= 31) {
            val tones = listOf(
                android.R.color.system_accent1_100, android.R.color.system_accent1_300, android.R.color.system_accent1_500,
                android.R.color.system_accent1_700, android.R.color.system_accent2_500, android.R.color.system_accent3_500,
            )
            gridColors += tones.map { ctx.getColor(it) }
            gridColors += listOf(
                android.R.color.system_neutral1_10, android.R.color.system_neutral1_100, android.R.color.system_neutral1_400,
                android.R.color.system_neutral1_700, android.R.color.system_neutral1_900, android.R.color.system_neutral2_500,
            ).map { ctx.getColor(it) }
        }
        gridColors += ColorMath.swatches()
        val grid = GridLayout(ctx).apply { columnCount = 6 }
        val size = ctx.dp(36)
        for (row in gridColors) for (c in row) {
            grid.addView(View(ctx).apply {
                background = swatchDrawable(ctx, c)
                contentDescription = ColorMath.toHex(c, false)
                setOnClickListener { pick(c) }
            }, GridLayout.LayoutParams().apply {
                width = size; height = size
                setMargins(ctx.dp(5), ctx.dp(5), ctx.dp(5), ctx.dp(5))
            })
        }
        box.addView(grid, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })

        box.addView(TextView(ctx).apply {
            setText(R.string.settings_color_custom)
            appearance(Attr.headerText)
            setTextColor(ctx.themeColor(Attr.primary))
            setPadding(0, ctx.dp(16), 0, ctx.dp(4))
        })
        box.addView(hexLayout)
        fun labelled(label: Int, slider: Slider) {
            box.addView(TextView(ctx).apply { setText(label); appearance(Attr.summaryText) })
            box.addView(slider)
        }
        labelled(R.string.settings_color_hue, hue)
        labelled(R.string.settings_color_saturation, sat)
        labelled(R.string.settings_color_brightness, val_)
        if (allowAlpha) labelled(R.string.settings_transparency, alpha)

        val hsvListener = Slider.OnChangeListener { _, _, fromUser ->
            if (updating || !fromUser) return@OnChangeListener
            system = false
            color = ColorMath.fromHsv(hue.value, sat.value / 100f, val_.value / 100f, ColorMath.alpha(color))
            refresh(fromHsv = true)
        }
        hue.addOnChangeListener(hsvListener); sat.addOnChangeListener(hsvListener); val_.addOnChangeListener(hsvListener)
        alpha.addOnChangeListener { _, value, fromUser ->
            if (updating || !fromUser) return@addOnChangeListener
            color = ColorMath.withAlpha(color, ColorMath.alphaForTransparency(value.roundToInt()))
            refresh()
        }
        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val parsed = ColorMath.parseHex(s?.toString().orEmpty())
                hexLayout.error = if (parsed == null) ctx.getString(R.string.settings_color_bad_hex) else null
                if (parsed != null) {
                    system = false
                    color = if (allowAlpha) parsed else ColorMath.withAlpha(parsed, 255)
                    refresh(fromHex = true)
                }
            }
        })
        refresh()

        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(scroll(ctx, box))
            .setPositiveButton(android.R.string.ok) { _, _ -> onOk(if (system) SettingsExtraPrefs.SYSTEM_COLOR else color) }
            .setNeutralButton(R.string.settings_reset) { _, _ -> onOk(default) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---- helpers ----

    private fun vbox(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.dp(24), ctx.dp(8), ctx.dp(24), ctx.dp(8))
    }

    private fun scroll(ctx: Context, content: View) = ScrollView(ctx).apply { addView(content) }

    private fun setEnabledDeep(v: View, enabled: Boolean) {
        v.isEnabled = enabled
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) setEnabledDeep(v.getChildAt(i), enabled)
    }
}
