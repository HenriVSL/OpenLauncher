package org.openlauncher.settings.framework

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.google.android.material.color.MaterialColors
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.ThemeSurface
import kotlin.math.roundToInt

/** Small view helpers shared by the settings framework and the action picker. */

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
fun View.dp(v: Int): Int = context.dp(v)

/**
 * A private copy of a cached icon. Views set bounds on their drawable, and IconCache drawables are
 * shared with the launcher's own views in this process.
 */
fun android.graphics.drawable.Drawable.copy(): android.graphics.drawable.Drawable =
    constantState?.newDrawable()?.mutate() ?: this

/**
 * A theme colour, with Style → Settings custom colours (theming engine) for the roles they cover:
 * text, secondary text and accent (with its on-colour), so rows stay readable on a custom surface.
 */
fun Context.themeColor(attr: Int): Int {
    val c = LauncherTheme.get(this).colors(ThemeSurface.SETTINGS)
    val custom = c.customSurface || c.customText || c.customAccent
    if (custom) {
        when (attr) {
            com.google.android.material.R.attr.colorOnSurface -> return c.text
            com.google.android.material.R.attr.colorOnSurfaceVariant -> return c.secondaryText
            androidx.appcompat.R.attr.colorPrimary -> return c.accent
            com.google.android.material.R.attr.colorOnPrimary -> return c.onAccent
        }
    }
    return MaterialColors.getColor(this, attr, 0xFF808080.toInt())
}

fun TextView.appearance(attr: Int) {
    val tv = TypedValue()
    if (context.theme.resolveAttribute(attr, tv, true) && tv.resourceId != 0) TextViewCompat.setTextAppearance(this, tv.resourceId)
}

fun View.selectableBackground() {
    val tv = TypedValue()
    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
    setBackgroundResource(tv.resourceId)
}

/** Round colour swatch with a thin outline so white/transparent swatches stay visible. */
fun swatchDrawable(ctx: Context, color: Int, selected: Boolean = false): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    val outline = ctx.themeColor(com.google.android.material.R.attr.colorOutline)
    val primary = ctx.themeColor(androidx.appcompat.R.attr.colorPrimary)
    setStroke(ctx.dp(if (selected) 3 else 1), if (selected) primary else outline)
}

object Attr {
    val titleText = com.google.android.material.R.attr.textAppearanceBodyLarge
    val summaryText = com.google.android.material.R.attr.textAppearanceBodyMedium
    val headerText = com.google.android.material.R.attr.textAppearanceLabelLarge
    val onSurfaceVariant = com.google.android.material.R.attr.colorOnSurfaceVariant
    val primary = androidx.appcompat.R.attr.colorPrimary
    val surfaceVariant = com.google.android.material.R.attr.colorSurfaceVariant
}
