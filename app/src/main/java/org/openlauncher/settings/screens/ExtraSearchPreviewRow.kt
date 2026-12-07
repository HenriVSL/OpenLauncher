package org.openlauncher.settings.screens

import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.SearchMode
import org.openlauncher.data.get
import org.openlauncher.search.LetterDrawable
import org.openlauncher.search.ProviderLauncher
import org.openlauncher.search.SearchExtraPrefs
import org.openlauncher.search.SearchUi
import org.openlauncher.search.logic.Matcher
import org.openlauncher.search.logic.Microresult
import org.openlauncher.search.logic.Microresults
import org.openlauncher.search.logic.SearchProviders
import org.openlauncher.settings.framework.GridPreviewView
import org.openlauncher.settings.framework.Row
import org.openlauncher.ui.IconView

/**
 * Search settings live preview (DESIGN.md → Search settings): the search window's result layout for
 * the sample query "cal", built from installed apps that match it, a calculator microresult and the
 * enabled "Search with" providers. Static rows (nothing launches); rebuilt when a search setting
 * that changes the layout changes.
 *
 * Hook: first line of SettingsTabScreens.search(): `add(ExtraSearchPreviewRow())`.
 */
class ExtraSearchPreviewRow : Row() {
    private lateinit var frame: FrameLayout
    private var signature: String? = null

    override fun create(): View {
        frame = FrameLayout(ctx).apply {
            background = GridPreviewView.loadWallpaper(ctx, allowImage = false)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            contentDescription = ctx.getString(R.string.extra_search_preview_description)
        }
        (frame.background as? GradientDrawable)?.cornerRadius = ui().dpf(16f)
        return LinearLayout(ctx).apply {
            val ui = ui()
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
            addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun ui() = SearchUi(ctx)

    override fun onBind() {
        val sig = listOf(
            prefs[Prefs.SEARCH_MODE], prefs[Prefs.SEARCH_APPS_ONE_ROW], prefs[Prefs.SEARCH_MICRORESULTS],
            prefs[Prefs.SEARCH_PROVIDERS], prefs[SearchExtraPrefs.CUSTOM_PROVIDERS], prefs[Prefs.DRAWER_COLUMNS],
        ).joinToString("|")
        if (sig == signature) return
        signature = sig
        frame.removeAllViews()
        val immersive = prefs[Prefs.SEARCH_MODE] == SearchMode.IMMERSIVE
        val ui = ui()
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ui.dp(10), 0, ui.dp(12))
            background = if (immersive) ui.rounded(ui.surface, 0) else ui.rounded(ui.surface, 24)
        }
        build(panel, ui, immersive)
        val margin = if (immersive) 0 else ui.dp(14)
        frame.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(margin, margin, margin, margin) })
    }

    private fun build(panel: LinearLayout, ui: SearchUi, immersive: Boolean) {
        val columns = prefs[Prefs.DRAWER_COLUMNS].coerceIn(3, 7)
        val hidden = ctx.app.hiddenApps.hidden.value
        val apps = ctx.app.apps.apps.value.filter { it.key !in hidden }
        val ranked = Matcher.rank(QUERY, apps, { it.label }, { ctx.app.usage.score(it.key.flatten()) })
        val top = ranked.firstOrNull()

        // Query bar: typed "cal" plus the inline completion to the top hit.
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.dp(48)
            setPadding(ui.dp(14), 0, ui.dp(14), 0)
            if (immersive) background = ui.rounded(ui.container, 28)
        }
        bar.addView(ImageView(ctx).apply { setImageDrawable(ui.icon(R.drawable.search_ic_back, ui.onSurface)) }, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)).apply { marginEnd = ui.dp(12) })
        val completion = top?.let { Matcher.completion(QUERY, it.item.label) }.orEmpty()
        val queryText = SpannableStringBuilder(QUERY).apply {
            append(completion)
            setSpan(ForegroundColorSpan(ui.onSurfaceVariant), QUERY.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        bar.addView(ui.text(queryText, 18f, ui.onSurface), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(ImageView(ctx).apply { setImageDrawable(ui.icon(R.drawable.search_ic_close)) }, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
        panel.addView(bar, ui.matchParentWidth().apply { setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(4)) })

        if (top == null) {
            panel.addView(ui.text(ctx.getString(R.string.extra_search_preview_no_match), 14f, ui.onSurfaceVariant).apply {
                setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(4))
            })
        } else {
            // Top hit card.
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ui.rounded(ui.container, 24)
                setPadding(ui.dp(14), ui.dp(10), ui.dp(10), ui.dp(10))
            }
            card.addView(ImageView(ctx).apply { setImageDrawable(ui.fresh(ctx.app.icons.get(top.item.key))) }, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)).apply { marginEnd = ui.dp(14) })
            card.addView(ui.text(SearchUi.bold(top.item.label, top.match.indices), 18f, ui.onSurface), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            card.addView(ImageView(ctx).apply { setImageDrawable(ui.icon(R.drawable.search_ic_settings)) }, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            panel.addView(card, ui.matchParentWidth().apply { setMargins(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(4)) })

            // App grid of the other matches.
            val rows = if (prefs[Prefs.SEARCH_APPS_ONE_ROW]) 1 else 2
            val rest = ranked.drop(1).take(columns * rows)
            rest.chunked(columns).forEach { chunk ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(ui.dp(8), 0, ui.dp(8), 0)
                }
                for (r in chunk) {
                    row.addView(IconView(ctx).apply {
                        useSurfaceStyle(ui.onSurface)
                        iconScalePercent = 80
                        isClickable = false
                        isLongClickable = false
                        setPadding(ui.dp(2), ui.dp(8), ui.dp(2), ui.dp(6))
                        bind(ui.fresh(ctx.app.icons.get(r.item.key)), SearchUi.bold(r.item.label, r.match.indices))
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                }
                repeat(columns - chunk.size) { row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f)) }
                panel.addView(row, ui.matchParentWidth())
            }
        }

        // Microresult: a calculation as the window shows it for "12*7".
        if (prefs[Prefs.SEARCH_MICRORESULTS]) {
            val calc = Microresults.compute(SAMPLE_CALCULATION).firstOrNull() as? Microresult.Calculation
            if (calc != null) {
                val row = ui.row(
                    ui.icon(R.drawable.search_ic_calculate, ui.primary), calc.text,
                    "${calc.expression}  ·  ${ctx.getString(R.string.search_tap_to_copy)}", titleSizeSp = 20f,
                ).apply { isClickable = false; isFocusable = false; background = null }
                panel.addView(row, ui.matchParentWidth())
            }
        }

        // "Search with" provider chips.
        val providers = SearchProviders.enabled(prefs[Prefs.SEARCH_PROVIDERS], SearchExtraPrefs.customProviders(prefs))
        if (providers.isNotEmpty()) {
            panel.addView(ui.header(ctx.getString(R.string.search_with)))
            val strip = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(ui.dp(12), 0, ui.dp(12), 0)
            }
            for (p in providers.take(4)) {
                val icon = ProviderLauncher.icon(ctx, p)?.let { ui.fresh(it) } ?: LetterDrawable(p.name, ui.primary, ui.surface)
                strip.addView(ui.chip(icon, p.name, iconSizeDp = 18).apply { isClickable = false; isFocusable = false; foreground = null },
                    LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = ui.dp(8) })
            }
            panel.addView(strip, ui.matchParentWidth())
        }
        panel.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.extra_search_preview_caption)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(ui.onSurfaceVariant)
            gravity = Gravity.END
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0)
        }, ui.matchParentWidth())
    }

    private companion object {
        const val QUERY = "cal"
        const val SAMPLE_CALCULATION = "12*7"
    }
}
