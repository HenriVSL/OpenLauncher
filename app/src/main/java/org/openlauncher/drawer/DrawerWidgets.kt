package org.openlauncher.drawer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import org.openlauncher.R

/**
 * The drawer's search field: unlike the shared SearchBarView it is a real EditText that filters
 * the drawer list as you type. The trailing arrow (and the IME search action) hands the query to
 * the full search window.
 */
class DrawerSearchField(context: Context) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private fun dp(v: Int) = (v * dp).toInt()

    val icon = ImageView(context)
    val edit = EditText(context)
    val clear = ImageView(context)
    /** Drawer search bar → Right-hand icon (set up by SearchBarStyler.applyRightIcon). */
    val rightIcon = ImageView(context)
    val everywhere = ImageView(context)
    /** False while [rightIcon] shows a full-colour app icon or the date. */
    var rightIconIsGlyph = true
        set(value) { field = value; rightIcon.imageTintList = if (value) ColorStateList.valueOf(glyphColor) else null }
    private var glyphColor = 0xFF5F6368.toInt()

    var onQueryChanged: ((String) -> Unit)? = null
    var onSubmit: ((String) -> Unit)? = null

    val query: String get() = edit.text?.toString().orEmpty()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        setPadding(dp(14), 0, dp(6), 0)
        icon.setImageResource(R.drawable.drawer_ic_search)
        addView(icon, LayoutParams(dp(22), dp(22)))

        edit.apply {
            background = null
            setHint(R.string.drawer_search_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isSingleLine = true
            maxLines = 1
            setPadding(dp(12), dp(10), dp(8), dp(10))
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_FILTER
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) { onSubmit?.invoke(query); true } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    clear.visibility = if (s.isNullOrEmpty()) GONE else VISIBLE
                    onQueryChanged?.invoke(s?.toString().orEmpty())
                }
            })
        }
        addView(edit, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        clear.apply {
            setImageResource(R.drawable.drawer_ic_clear)
            contentDescription = context.getString(R.string.drawer_clear_query)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            visibility = GONE
            setOnClickListener { edit.setText("") }
        }
        addView(clear, LayoutParams(dp(40), dp(40)))

        rightIcon.scaleType = ImageView.ScaleType.FIT_CENTER
        rightIcon.visibility = GONE
        addView(rightIcon, LayoutParams(dp(24), dp(24)).apply { marginStart = dp(8); marginEnd = dp(8) })

        everywhere.apply {
            setImageResource(R.drawable.drawer_ic_search_everywhere)
            contentDescription = context.getString(R.string.drawer_search_everywhere)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { onSubmit?.invoke(query) }
        }
        addView(everywhere, LayoutParams(dp(40), dp(40)))
    }

    fun setPrivateKeyboard(private: Boolean) {
        edit.imeOptions = if (private) edit.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        else edit.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING.inv()
    }

    /**
     * Drawer colours, overridden by Style → Drawer search bar where the user picked colours, plus
     * the bar's radius and logo. [style] null = drawer palette only.
     */
    fun applyColors(c: DrawerColors, style: org.openlauncher.search.SearchBarStyler.BarStyle? = null) {
        val field = style?.let { it.withAlpha(it.surfaceColor ?: c.field) } ?: c.field
        val radius = (style?.radiusDp ?: 24) * dp
        background = GradientDrawable().apply { setColor(field); cornerRadius = radius }
        val text = style?.textColor ?: c.text
        val secondary = style?.textColor?.let { ColorUtils.setAlphaComponent(it, 0xB3) } ?: c.textSecondary
        val accent = style?.accentColor ?: c.accent
        edit.setTextColor(text)
        edit.setHintTextColor(secondary)
        val tint = ColorStateList.valueOf(secondary)
        glyphColor = secondary
        rightIconIsGlyph = rightIconIsGlyph
        when (style?.logo) {
            org.openlauncher.settings.SearchBarLogo.NONE -> icon.visibility = GONE
            org.openlauncher.settings.SearchBarLogo.COLOR -> { icon.visibility = VISIBLE; icon.imageTintList = ColorStateList.valueOf(accent) }
            else -> { icon.visibility = VISIBLE; icon.imageTintList = tint }
        }
        clear.imageTintList = tint
        everywhere.imageTintList = ColorStateList.valueOf(accent)
        val ripple = ColorStateList.valueOf(ColorUtils.setAlphaComponent(c.text, 0x22))
        clear.background = RippleDrawable(ripple, null, null)
        everywhere.background = RippleDrawable(ripple, null, null)
    }
}

/** Tab bar (Apps / Work / user tabs) as a row of pills. */
class DrawerTabBar(context: Context) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private fun dp(v: Int) = (v * dp).toInt()

    var onTabSelected: ((Int) -> Unit)? = null
    private var titles: List<String> = emptyList()
    private var selected = 0
    private var colors: DrawerColors? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(4), dp(16), dp(4))
    }

    fun setTabs(titles: List<String>, selected: Int, colors: DrawerColors) {
        if (titles == this.titles && selected == this.selected && colors == this.colors) return
        this.titles = titles
        this.selected = selected
        this.colors = colors
        removeAllViews()
        titles.forEachIndexed { i, t ->
            val on = i == selected
            val tv = TextView(context).apply {
                text = t
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = if (on) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                setTextColor(if (on) colors.accent else colors.textSecondary)
                minHeight = dp(36)
                setPadding(dp(12), 0, dp(12), 0)
                background = RippleDrawable(
                    ColorStateList.valueOf(ColorUtils.setAlphaComponent(colors.text, 0x22)),
                    GradientDrawable().apply {
                        setColor(if (on) ColorUtils.setAlphaComponent(colors.accent, 0x2E) else 0)
                        cornerRadius = dp(18).toFloat()
                    },
                    null,
                )
                isSelected = on
                setOnClickListener { onTabSelected?.invoke(i) }
            }
            addView(tv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
    }
}

/** Dots for the Horizontal style's pages. */
class DrawerPageIndicator(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var pageCount = 1
        set(value) { field = value.coerceAtLeast(1); invalidate(); updateDescription() }
    /** Fractional page position while scrolling. */
    var position = 0f
        set(value) { field = value; invalidate(); updateDescription() }
    var activeColor = 0
    var inactiveColor = 0

    private fun updateDescription() {
        contentDescription = context.getString(R.string.drawer_page_indicator, Math.round(position) + 1, pageCount)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (24 * dp).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (pageCount <= 1) return
        val r = 3.5f * dp
        val gap = 12 * dp
        val total = gap * (pageCount - 1)
        val start = width / 2f - total / 2
        val cy = height / 2f
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (i in 0 until pageCount) {
            val x = if (rtl) start + total - i * gap else start + i * gap
            val near = (1f - kotlin.math.abs(position - i)).coerceIn(0f, 1f)
            paint.color = ColorUtils.blendARGB(inactiveColor, activeColor, near)
            canvas.drawCircle(x, cy, r * (1f + 0.3f * near), paint)
        }
    }
}
