package org.openlauncher.widgets

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.LayoutItem
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.settings.framework.Dialogs
import org.openlauncher.theme.ThemeContexts

/**
 * Widget popup → Custom color. "Managed by launcher" makes the widget follow the launcher's colour
 * theme; off, a common accent colour and per-palette advanced overrides apply (unset = system).
 * Choices are saved in the item's extras ([WidgetExtras.colorSpec]); the controller applies them
 * through [WidgetColorResources] when the view is (re)created and on theme changes.
 */
object WidgetColorSheet {

    private val SLOT_LABELS = linkedMapOf(
        WidgetColorSlot.ACCENT1 to R.string.widgets_color_accent1,
        WidgetColorSlot.ACCENT2 to R.string.widgets_color_accent2,
        WidgetColorSlot.ACCENT3 to R.string.widgets_color_accent3,
        WidgetColorSlot.NEUTRAL1 to R.string.widgets_color_neutral1,
        WidgetColorSlot.NEUTRAL2 to R.string.widgets_color_neutral2,
    )

    fun show(base: Context, item: LayoutItem) {
        val context = ThemeContexts.forDialog(base)
        val dp = context.resources.displayMetrics.density
        val pad = (24 * dp).toInt()
        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, 0xFF000000.toInt())
        val onSurfaceVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF444444.toInt())
        val primary = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, onSurface)
        val outline = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutline, onSurfaceVariant)
        val layout = context.app.layout

        val dialog = BottomSheetDialog(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad)
        }
        fun text(res: Int, color: Int, sizeSp: Float = 14f, top: Int = 0) = TextView(context).apply {
            if (res != 0) setText(res)
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setPadding(0, top, 0, 0)
        }
        content.addView(text(R.string.widgets_color_title, onSurface, 22f).apply { setPadding(0, 0, 0, pad / 2) })

        if (!WidgetColorResources.supported) {
            content.addView(text(R.string.widgets_color_unsupported, onSurfaceVariant))
            dialog.setContentView(content)
            dialog.show()
            return
        }

        var spec = WidgetExtras.colorSpec(layout.get(item.id)?.extras ?: item.extras)
        val refreshers = ArrayList<() -> Unit>()

        val switch = MaterialSwitch(context).apply {
            setText(R.string.widgets_color_managed)
            setTextColor(onSurface)
            isChecked = spec.managed
        }
        content.addView(switch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val switchSummary = text(R.string.widgets_color_managed_summary, onSurfaceVariant)
        content.addView(switchSummary)

        val overrides = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(overrides)
        content.addView(text(R.string.widgets_color_hint, onSurfaceVariant, 12f, pad / 2))

        fun save(next: WidgetColorSpec) {
            spec = next
            val latest = layout.get(item.id)
            if (latest != null) layout.update(latest.copy(extras = WidgetExtras.withColorSpec(latest.extras, next)))
            refreshers.forEach { it() }
        }

        fun header(res: Int) = text(res, primary, 14f, pad).apply { setPadding(0, pad, 0, pad / 4) }

        /** A tappable row: title, current value, and a swatch (hollow when unset). */
        fun colorRow(title: Int, summary: Int?, current: () -> Int, unsetLabel: () -> Int, onPick: (Int) -> Unit): View {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = (56 * dp).toInt()
                isClickable = true
                isFocusable = true
                val tv = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
            }
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(text(title, onSurface, 16f))
            if (summary != null) texts.addView(text(summary, onSurfaceVariant))
            val value = text(0, onSurfaceVariant)
            texts.addView(value)
            row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val swatch = View(context)
            val size = (32 * dp).toInt()
            row.addView(swatch, LinearLayout.LayoutParams(size, size).apply { marginStart = pad / 2 })
            val refresh = {
                val c = current()
                value.text = if (c == 0) context.getString(unsetLabel()) else String.format("#%06X", c and 0xFFFFFF)
                swatch.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (c != 0) setColor(c or 0xFF000000.toInt()) else setColor(0)
                    setStroke((1.5f * dp).toInt(), outline)
                }
            }
            refreshers += refresh
            refresh()
            row.setOnClickListener {
                Dialogs.color(
                    context, title, current(), allowAlpha = false, allowSystem = true,
                    default = SettingsExtraPrefs.SYSTEM_COLOR, onOk = onPick,
                )
            }
            return row
        }

        overrides.addView(header(R.string.widgets_color_common))
        overrides.addView(
            colorRow(R.string.widgets_color_accent, R.string.widgets_color_accent_summary, { spec.seed }, { R.string.widgets_color_system }) { c ->
                save(spec.copy(seed = c))
            },
        )
        overrides.addView(header(R.string.widgets_color_advanced))
        for ((slot, label) in SLOT_LABELS) {
            overrides.addView(
                colorRow(label, null, { spec.slots[slot] ?: 0 }, {
                    if (spec.seed != 0) R.string.widgets_color_from_accent else R.string.widgets_color_system
                }) { c -> save(spec.withSlot(slot, c)) },
            )
        }
        val reset = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(R.string.widgets_color_reset)
            setOnClickListener { save(WidgetColorSpec(managed = false)) }
        }
        overrides.addView(reset, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = pad / 2 })

        fun syncManaged() {
            overrides.visibility = if (spec.managed) View.GONE else View.VISIBLE
            switchSummary.setText(if (spec.managed) R.string.widgets_color_managed_summary else R.string.widgets_color_off_summary)
            reset.isEnabled = spec.hasOverrides
        }
        refreshers += ::syncManaged
        syncManaged()
        switch.setOnCheckedChangeListener { _, checked -> save(spec.copy(managed = checked)) }

        dialog.setContentView(NestedScrollView(context).apply { addView(content) })
        dialog.show()
    }
}
