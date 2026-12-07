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
import org.openlauncher.settings.StyleSurface
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.GridPreviewView
import org.openlauncher.settings.framework.Row
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.ThemeViews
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
    private val shown = ArrayList<AppInfo>()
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
                ThemeViews.desktopLabel(this, LauncherTheme.get(ctx).colors(StyleSurface.HOME))
                isClickable = false
                isLongClickable = false
                bind(ctx.app.icons.get(a.key).copy(), a.label)
            }
            icons += v
            shown += a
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
        // Icon style settings (shape, corner radius, pack...) re-render the cached bitmaps.
        icons.forEachIndexed { i, v -> v.bind(ctx.app.icons.get(shown[i].key).copy(), shown[i].label) }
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
            var a: AppInfo? = null
            var l: AppInfo? = null
            for (app in ctxApps.take(80)) {
                if (isAdaptive(app)) { if (a == null) a = app } else if (l == null) l = app
                if (a != null && l != null) break
            }
            return listOfNotNull(a, l).ifEmpty { ctxApps.take(2) }
        }
    }
}

fun iconStylePreview(ctx: android.content.Context, sizePref: IntPref, labelsPref: BoolPref) =
    IconPreviewRow(sizePref, labelsPref, count = 2, pickApps = { apps ->
        // The raw system icon: IconCache.get() returns an already-shaped bitmap.
        IconPreviewRow.adaptiveAndLegacy(apps) { ctx.app.icons.rawIcon(it.key) is AdaptiveIconDrawable }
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
        // Exactly what the launcher paints, including derived contrast colours. refresh(): the
        // pref that triggered this bind may not have reached the engine's listener yet.
        val c = LauncherTheme.get(ctx).refresh().colors(surface)
        card.background = GradientDrawable().apply {
            cornerRadius = ctx.dp(20).toFloat()
            setColor(c.background)
        }
        title.setTextColor(c.text)
        body.setTextColor(c.secondaryText)
        accent.setTextColor(c.onAccent)
        accent.background = ThemeViews.rounded(c.accent, ctx.dp(18).toFloat())
    }
}
