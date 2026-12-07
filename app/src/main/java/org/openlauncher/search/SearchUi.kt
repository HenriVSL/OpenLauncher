package org.openlauncher.search

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.openlauncher.theme.LauncherTheme

/**
 * Colours and view builders. The search window has no Style page of its own: it follows the
 * launcher-wide scheme (Style → Palette and Mode) from the theming engine.
 */
class SearchUi(val ctx: Context) {
    private val density = ctx.resources.displayMetrics.density
    fun dp(v: Int): Int = (v * density).toInt()
    fun dpf(v: Float): Float = v * density

    private val scheme = LauncherTheme.get(ctx).current().scheme

    val surface = scheme.surface
    val onSurface = scheme.onSurface
    val onSurfaceVariant = scheme.onSurfaceVariant
    val primary = scheme.primary
    val container = scheme.surfaceContainerHigh
    val containerHighest = scheme.surfaceContainerHighest
    val secondaryContainer = scheme.secondaryContainer
    val onSecondaryContainer = scheme.onSecondaryContainer
    val outline = scheme.outlineVariant

    fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dpf(radiusDp.toFloat())
    }

    /** Press feedback in the scheme's text colour (the Launcher theme ignores Style → Mode). */
    fun ripple(borderless: Boolean = false): Drawable? {
        val color = ColorStateList.valueOf((onSurface and 0x00FFFFFF) or 0x1F000000)
        return android.graphics.drawable.RippleDrawable(color, null, if (borderless) null else android.graphics.drawable.ColorDrawable(-1))
    }

    fun icon(resId: Int, tint: Int = onSurfaceVariant): Drawable? =
        ContextCompat.getDrawable(ctx, resId)?.mutate()?.also { it.setTint(tint) }

    /** A copy of a shared (cached) drawable so setting bounds here can't disturb other views. */
    fun fresh(d: Drawable): Drawable = d.constantState?.newDrawable(ctx.resources)?.mutate() ?: d

    fun header(text: CharSequence) = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(primary)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(16), dp(14), dp(16), dp(6))
    }

    fun iconButton(resId: Int, description: CharSequence, tint: Int = onSurfaceVariant, sizeDp: Int = 44) = ImageButton(ctx).apply {
        setImageDrawable(icon(resId, tint))
        contentDescription = description
        background = ripple(borderless = true)
        scaleType = ImageView.ScaleType.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun text(value: CharSequence, sizeSp: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /**
     * A list row: leading icon, title (+ optional subtitle) and trailing views. [tintIcon] tints
     * monochrome vector icons; app/contact pictures keep their colours.
     */
    fun row(
        icon: Drawable?,
        title: CharSequence,
        subtitle: CharSequence? = null,
        iconSizeDp: Int = 24,
        trailing: List<View> = emptyList(),
        titleSizeSp: Float = 16f,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(16), dp(4), dp(4), dp(4))
        background = ripple()
        isClickable = true
        isFocusable = true
        val iv = ImageView(ctx).apply {
            setImageDrawable(icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val box = maxOf(iconSizeDp, 24)
        addView(iv, LinearLayout.LayoutParams(dp(box), dp(box)).apply { marginEnd = dp(16) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, titleSizeSp, onSurface))
        if (!subtitle.isNullOrEmpty()) texts.addView(text(subtitle, 13f, onSurfaceVariant))
        addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
        for (t in trailing) addView(t)
    }

    /** A rounded pill button with icon and label (contact card chips, provider chips). */
    fun chip(icon: Drawable?, label: CharSequence, iconSizeDp: Int = 18) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(14), 0)
        minimumHeight = dp(36)
        background = rounded(secondaryContainer, 18)
        foreground = ripple()
        isClickable = true
        isFocusable = true
        if (icon != null) {
            addView(ImageView(ctx).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(iconSizeDp), dp(iconSizeDp)).apply { marginEnd = dp(8) })
        }
        addView(text(label, 14f, onSecondaryContainer, bold = true))
    }

    fun tintList(color: Int): ColorStateList = ColorStateList.valueOf(color)

    fun matchParentWidth() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)

    companion object {
        /** Applies bold to matched letters, e.g. "**Cal**culator". */
        fun bold(label: String, indices: List<Int>?): CharSequence {
            if (indices.isNullOrEmpty()) return label
            val s = SpannableString(label)
            var i = 0
            val sorted = indices.filter { it in label.indices }.distinct().sorted()
            while (i < sorted.size) {
                var j = i
                while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
                s.setSpan(StyleSpan(Typeface.BOLD), sorted[i], sorted[j] + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                i = j + 1
            }
            return s
        }
    }
}
