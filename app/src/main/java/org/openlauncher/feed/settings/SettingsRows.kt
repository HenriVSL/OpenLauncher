package org.openlauncher.feed.settings

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.materialswitch.MaterialSwitch
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.selectableBackground
import org.openlauncher.settings.framework.themeColor

/**
 * Imperative settings rows styled like the settings app's declarative rows, for pages whose
 * values live outside SharedPreferences prefs (card JSON, integration state).
 */
internal class SettingsRows(val ctx: Context, val parent: LinearLayout) {

    fun header(text: CharSequence) {
        parent.addView(TextView(ctx).apply {
            this.text = text
            appearance(Attr.headerText)
            setTextColor(ctx.themeColor(Attr.primary))
            setPadding(ctx.dp(20), ctx.dp(24), ctx.dp(20), ctx.dp(6))
        })
    }

    fun info(text: CharSequence): TextView = TextView(ctx).apply {
        this.text = text
        appearance(Attr.summaryText)
        setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
        setPadding(ctx.dp(20), ctx.dp(12), ctx.dp(20), ctx.dp(12))
        this@SettingsRows.parent.addView(this)
    }

    class Row(val view: LinearLayout, val title: TextView, val summary: TextView) {
        fun setSummary(text: CharSequence?) {
            summary.text = text
            summary.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        fun setEnabled(enabled: Boolean) {
            fun deep(v: View) {
                v.isEnabled = enabled
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) deep(v.getChildAt(i))
            }
            deep(view)
            view.alpha = if (enabled) 1f else 0.45f
        }
    }

    fun action(title: CharSequence, summary: CharSequence? = null, trailing: View? = null, onClick: ((Row) -> Unit)?): Row {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(20), ctx.dp(12), ctx.dp(12), ctx.dp(12))
            minimumHeight = ctx.dp(64)
        }
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val t = TextView(ctx).apply { this.text = title; appearance(Attr.titleText) }
        val s = TextView(ctx).apply {
            appearance(Attr.summaryText)
            setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
        }
        texts.addView(t)
        texts.addView(s)
        root.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        trailing?.let { root.addView(it, (it.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)).apply { marginStart = ctx.dp(8) }) }
        val row = Row(root, t, s)
        row.setSummary(summary)
        if (onClick != null) {
            root.selectableBackground()
            root.setOnClickListener { onClick(row) }
        }
        parent.addView(root, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return row
    }

    fun switch(title: CharSequence, summary: CharSequence?, checked: Boolean, onChange: (Boolean, MaterialSwitch) -> Unit): Row {
        val sw = MaterialSwitch(ctx).apply { isChecked = checked; isClickable = false; isFocusable = false }
        return action(title, summary, sw) {
            sw.isChecked = !sw.isChecked
            onChange(sw.isChecked, sw)
        }
    }

    fun checkbox(title: CharSequence, summary: CharSequence?, checked: Boolean, onChange: (Boolean) -> Unit): Row {
        val cb = MaterialCheckBox(ctx).apply { isChecked = checked; isClickable = false; isFocusable = false }
        return action(title, summary, cb) {
            cb.isChecked = !cb.isChecked
            onChange(cb.isChecked)
        }
    }

    fun icon(res: Int, description: CharSequence, onClick: (View) -> Unit): ImageView = ImageView(ctx).apply {
        setImageDrawable(ContextCompat.getDrawable(ctx, res))
        imageTintList = ColorStateList.valueOf(ctx.themeColor(Attr.onSurfaceVariant))
        contentDescription = description
        val p = ctx.dp(10)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44))
        val tv = android.util.TypedValue()
        if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) setBackgroundResource(tv.resourceId)
        setOnClickListener(onClick)
    }

    fun trailingIcons(vararg icons: View): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        icons.forEach { addView(it) }
    }
}
