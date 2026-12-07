package org.openlauncher.theme

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import org.openlauncher.ui.IconView
import org.openlauncher.ui.SearchBarView

/** Applies [SurfaceColors] to common views. Stateless; call again after every theme change. */
object ThemeViews {

    /** Rounded fill in the surface's [SurfaceColors.background] (transparency applied). */
    fun background(c: SurfaceColors, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        setColor(c.background)
        cornerRadius = radiusPx
    }

    /** Rounded fill in an arbitrary colour (e.g. [SurfaceColors.container] or [SurfaceColors.accent]). */
    fun rounded(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
    }

    /** Re-colours an existing GradientDrawable background in place (keeps shape, radius, stroke). */
    fun tint(d: Drawable?, color: Int) {
        (d?.mutate() as? GradientDrawable)?.setColor(color)
    }

    /** Press feedback clipped to a rounded rect; [content] stays visible under the ripple. */
    fun ripple(c: SurfaceColors, radiusPx: Float = 0f, content: Drawable? = null): RippleDrawable {
        val mask = GradientDrawable().apply { setColor(ColorScience.WHITE); cornerRadius = radiusPx }
        return RippleDrawable(ColorStateList.valueOf(c.ripple), content, mask)
    }

    fun text(v: TextView, c: SurfaceColors, secondary: Boolean = false) {
        v.setTextColor(if (secondary) c.secondaryText else c.text)
        v.setLinkTextColor(c.accent)
    }

    /** Monochrome glyph tint (secondary text colour by default, like Material icons on surfaces). */
    fun icon(v: ImageView, c: SurfaceColors, accent: Boolean = false) {
        v.imageTintList = ColorStateList.valueOf(if (accent) c.accent else c.secondaryText)
    }

    /** Drawer / folder / search icon cell: label in the surface text colour, no shadow. */
    fun iconView(v: IconView, c: SurfaceColors) = v.useSurfaceStyle(c.text)

    /**
     * Desktop/dock label over the wallpaper: white with a shadow, or the Home screen text colour
     * when the user picked one on the Style page (the shadow stays for legibility).
     */
    fun desktopLabel(v: IconView, home: SurfaceColors) {
        v.useDesktopStyle()
        if (home.customText) v.setTextColor(home.text)
    }

    /** Snackbar (Undo bar) on this surface: opaque surface fill, text and action in its colours. */
    fun snackbar(bar: Snackbar, c: SurfaceColors): Snackbar {
        bar.setBackgroundTint(c.surface)
        bar.setTextColor(c.text)
        bar.setActionTextColor(c.accent)
        return bar
    }

    /** Text, hint, highlight, cursor and handle colours of an input field. */
    fun editText(v: EditText, c: SurfaceColors) {
        v.setTextColor(c.text)
        v.setHintTextColor(c.secondaryText)
        v.highlightColor = ColorScience.withAlpha(c.accent, 0x66)
        if (Build.VERSION.SDK_INT >= 29) {
            val d = v.resources.displayMetrics.density
            v.textCursorDrawable = GradientDrawable().apply {
                setColor(c.accent)
                setSize((2 * d).toInt().coerceAtLeast(1), (v.textSize * 1.2f).toInt())
            }
            listOfNotNull(v.textSelectHandle, v.textSelectHandleLeft, v.textSelectHandleRight).forEach { it.mutate().setTint(c.accent) }
        }
    }

    /** Material chip on this surface: container fill, text/icon in surface colours, checked = accent. */
    fun chip(chip: Chip, c: SurfaceColors) {
        val checked = intArrayOf(android.R.attr.state_checked)
        val none = intArrayOf()
        chip.chipBackgroundColor = ColorStateList(arrayOf(checked, none), intArrayOf(ColorScience.withAlpha(c.accent, 0x3D), c.container))
        chip.setTextColor(c.text)
        chip.chipIconTint = ColorStateList.valueOf(c.secondaryText)
        chip.closeIconTint = ColorStateList.valueOf(c.secondaryText)
        chip.checkedIconTint = ColorStateList.valueOf(c.accent)
        chip.chipStrokeColor = ColorStateList.valueOf(c.divider)
        chip.rippleColor = ColorStateList.valueOf(c.ripple)
    }

    /** Material button: [filled] = accent container with onAccent text, otherwise a text button in accent. */
    fun button(b: MaterialButton, c: SurfaceColors, filled: Boolean) {
        if (filled) {
            b.backgroundTintList = ColorStateList.valueOf(c.accent)
            b.setTextColor(c.onAccent)
            b.iconTint = ColorStateList.valueOf(c.onAccent)
            b.rippleColor = ColorStateList.valueOf(ColorScience.withAlpha(c.onAccent, 0x33))
        } else {
            b.backgroundTintList = ColorStateList.valueOf(0)
            b.setTextColor(c.accent)
            b.iconTint = ColorStateList.valueOf(c.accent)
            b.strokeColor = ColorStateList.valueOf(c.divider)
            b.rippleColor = ColorStateList.valueOf(ColorScience.withAlpha(c.accent, 0x1F))
        }
    }

    /** The shared search pill: background with transparency, hint text, logo and glyph tint. */
    fun searchBar(bar: SearchBarView, c: SurfaceColors) {
        bar.surfaceColor = c.background
        bar.iconColor = c.secondaryText
        bar.hint.setTextColor(c.secondaryText)
    }

    /** Divider line / outline view. */
    fun divider(v: View, c: SurfaceColors) = v.setBackgroundColor(c.divider)

    /**
     * Sets the status and navigation bar icon tint. [darkIcons] true = dark icons (for light
     * backgrounds). Home uses [ThemeState.darkStatusBarIcons]; full-screen surfaces use
     * [SurfaceColors.darkSystemBarIcons].
     */
    fun systemBarIcons(window: Window, darkIcons: Boolean, navigationToo: Boolean = true) {
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        ctl.isAppearanceLightStatusBars = darkIcons
        if (navigationToo) ctl.isAppearanceLightNavigationBars = darkIcons
    }
}
