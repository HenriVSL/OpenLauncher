package org.openlauncher.widgets

import android.content.Context
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import org.openlauncher.theme.ThemeContexts
import com.google.android.material.materialswitch.MaterialSwitch
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.LayoutItem

/**
 * Custom color sheet for a placed widget. STUB: only the "Managed by launcher" switch, stored as
 * {"managed": true|false} in the item's extras. Applying colours (AppWidgetHostView.setColorResources
 * on Android 12+) and the common/advanced overrides are not implemented yet.
 */
object WidgetColorSheet {
    fun show(base: Context, item: LayoutItem) {
        val context = ThemeContexts.forDialog(base)
        val dp = context.resources.displayMetrics.density
        val pad = (24 * dp).toInt()
        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, 0xFF000000.toInt())
        val onSurfaceVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF444444.toInt())

        val dialog = BottomSheetDialog(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad)
        }
        content.addView(TextView(context).apply {
            setText(R.string.widgets_color_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(onSurface)
            setPadding(0, 0, 0, pad / 2)
        })
        val switch = MaterialSwitch(context).apply {
            setText(R.string.widgets_color_managed)
            isChecked = WidgetExtras.isManaged(item.extras)
        }
        content.addView(switch)
        content.addView(TextView(context).apply {
            setText(R.string.widgets_color_managed_summary)
            setTextColor(onSurfaceVariant)
        })
        val overrides = TextView(context).apply {
            setText(R.string.widgets_color_overrides_soon)
            setTextColor(onSurfaceVariant)
            setPadding(0, pad, 0, 0)
        }
        content.addView(overrides)
        overrides.visibility = if (switch.isChecked) android.view.View.GONE else android.view.View.VISIBLE
        switch.setOnCheckedChangeListener { _, checked ->
            overrides.visibility = if (checked) android.view.View.GONE else android.view.View.VISIBLE
            val layout = context.app.layout
            val latest = layout.get(item.id) ?: return@setOnCheckedChangeListener
            layout.update(latest.copy(extras = WidgetExtras.withManaged(latest.extras, checked)))
        }
        dialog.setContentView(content)
        dialog.show()
    }
}
