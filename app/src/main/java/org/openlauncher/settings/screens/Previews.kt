package org.openlauncher.settings.screens

import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.BoolPref
import org.openlauncher.data.IntPref
import org.openlauncher.data.get
import org.openlauncher.model.AppInfo
import org.openlauncher.settings.ColorMath
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.settings.StyleSurface
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.GridPreviewView
import org.openlauncher.settings.framework.Row
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.themeColor
import org.openlauncher.ui.IconView

/**
 * Live preview row for icon-size sliders: a few real app icons over the wallpaper, scaled to the
 * slider value while dragging. [matchPref] resolves the "-1 = match desktop" convention.
 */
class IconPreviewRow(
    private val sizePref: IntPref,
    private val labelsPref: BoolPref?,
    private val matchPref: IntPref? = null,
    private val count: Int = 4,
    private val pickApps: ((List<AppInfo>) -> List<AppInfo>)? = null,
) : Row() {
    private val icons = ArrayList<IconView>()
    private var live: Int? = null

    override fun create(): View {
        val frame = FrameLayout(ctx).apply {
            background = GridPreviewView.loadWallpaper(ctx, allowImage = false)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(20), dp(8), dp(20))
        }
        val all = ctx.app.apps.apps.value
        val apps = (pickApps?.invoke(all) ?: all).take(count)
        for (a in apps) {
            val v = IconView(ctx).apply {
                useDesktopStyle()
                isClickable = false
                isLongClickable = false
                bind(ctx.app.icons.get(a.key).copy(), a.label)
            }
            icons += v
            row.addView(v, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        if (apps.isEmpty()) row.addView(TextView(ctx).apply { setText(R.string.settings_preview_empty) })
        frame.addView(row, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return LinearLayout(ctx).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            (frame.background as? GradientDrawable)?.cornerRadius = dp(16).toFloat()
        }
    }

    /** Called by the slider while dragging. */
    fun setLive(percent: Int) {
        live = percent
        apply(percent)
    }

    override fun onBind() {
        live = null
        val raw = ctx.app.prefs[sizePref]
        apply(if (raw < 0 && matchPref != null) ctx.app.prefs[matchPref] else raw)
    }

    private fun apply(percent: Int) {
        val labels = labelsPref?.let { ctx.app.prefs[it] } ?: true
        icons.forEach { it.iconScalePercent = percent; it.showLabel = labels }
    }

    companion object {
        /** One adaptive and one legacy icon when available, for the icon-style preview. */
        fun adaptiveAndLegacy(ctxApps: List<AppInfo>, isAdaptive: (AppInfo) -> Boolean): List<AppInfo> {
            val sample = ctxApps.take(80)
            val a = sample.firstOrNull(isAdaptive)
            val l = sample.firstOrNull { !isAdaptive(it) }
            return listOfNotNull(a, l).ifEmpty { ctxApps.take(2) }
        }
    }
}

fun iconStylePreview(ctx: android.content.Context, sizePref: IntPref, labelsPref: BoolPref) =
    IconPreviewRow(sizePref, labelsPref, count = 2, pickApps = { apps ->
        IconPreviewRow.adaptiveAndLegacy(apps) { ctx.app.icons.get(it.key) is AdaptiveIconDrawable }
    })

/** A card painted with a Style surface's colours and transparency. */
class SurfacePreviewRow(private val surface: StyleSurface) : Row() {
    private lateinit var card: LinearLayout
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var accent: TextView

    override fun create(): View {
        card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        title = TextView(ctx).apply { setText(R.string.settings_preview_title); appearance(com.google.android.material.R.attr.textAppearanceTitleMedium) }
        body = TextView(ctx).apply { setText(R.string.settings_preview_body); appearance(Attr.summaryText) }
        accent = TextView(ctx).apply {
            setText(R.string.settings_preview_accent)
            appearance(com.google.android.material.R.attr.textAppearanceLabelLarge)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        card.addView(title)
        card.addView(body)
        card.addView(accent, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = ctx.dp(12) })
        val frame = FrameLayout(ctx).apply {
            background = GridPreviewView.loadWallpaper(ctx, allowImage = false)
            setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        return LinearLayout(ctx).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    override fun onBind() {
        val p = ctx.app.prefs
        fun resolve(pref: IntPref, attr: Int) = p[pref].let { if (it == SettingsExtraPrefs.SYSTEM_COLOR) ctx.themeColor(attr) else it }
        val surfaceColor = resolve(SettingsExtraPrefs.surfaceColor(surface), com.google.android.material.R.attr.colorSurface)
        val textColor = resolve(SettingsExtraPrefs.textColor(surface), com.google.android.material.R.attr.colorOnSurface)
        val accentColor = resolve(SettingsExtraPrefs.accentColor(surface), Attr.primary)
        val alpha = ColorMath.alphaForTransparency(p[SettingsExtraPrefs.transparency(surface)])
        card.background = GradientDrawable().apply {
            cornerRadius = ctx.dp(20).toFloat()
            setColor(ColorMath.withAlpha(surfaceColor, alpha * ColorMath.alpha(surfaceColor) / 255))
        }
        title.setTextColor(textColor)
        body.setTextColor(ColorMath.withAlpha(textColor, 0xB3))
        accent.setTextColor(if (ColorMath.isLight(accentColor)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        accent.background = GradientDrawable().apply { cornerRadius = ctx.dp(18).toFloat(); setColor(accentColor) }
    }
}
