package org.openlauncher.settings.screens

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.AppInfo
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.selectableBackground

/**
 * A searchable app checklist dialog, keyed by AppKey.flatten(). Checked apps are listed first
 * when the dialog opens so a group's current members are easy to review.
 */
object ExtraAppChecklist {

    fun show(ctx: Context, title: CharSequence, apps: List<AppInfo>, checked: Set<String>, onDone: (Set<String>) -> Unit) {
        val selection = checked.toMutableSet()
        val ordered = apps.sortedWith(compareBy({ it.key.flatten() !in checked }, { it.label.lowercase() }))
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val field = TextInputLayout(ctx).apply {
            hint = ctx.getString(R.string.extra_groups_search_apps)
            setPadding(ctx.dp(20), ctx.dp(4), ctx.dp(20), 0)
        }
        val edit = TextInputEditText(field.context).apply { isSingleLine = true }
        field.addView(edit)
        box.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val adapter = Adapter(ctx, selection).apply { items = ordered }
        box.addView(RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            this.adapter = adapter
        }, LinearLayout.LayoutParams(MATCH_PARENT, ctx.dp(400)))
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                adapter.items = if (q.isEmpty()) ordered else ordered.filter { it.label.contains(q, ignoreCase = true) }
                @Suppress("NotifyDataSetChanged") adapter.notifyDataSetChanged()
            }
        })
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ -> onDone(selection) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private class Adapter(private val ctx: Context, private val selection: MutableSet<String>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<AppInfo> = emptyList()

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(20), ctx.dp(6), ctx.dp(12), ctx.dp(6))
                selectableBackground()
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
            row.addView(ImageView(ctx), LinearLayout.LayoutParams(ctx.dp(36), ctx.dp(36)).apply { marginEnd = ctx.dp(16) })
            row.addView(TextView(ctx).apply { appearance(Attr.titleText); maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(MaterialCheckBox(ctx).apply { isClickable = false; isFocusable = false })
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val a = items[position]
            val key = a.key.flatten()
            val row = holder.itemView as LinearLayout
            (row.getChildAt(0) as ImageView).setImageDrawable(ctx.app.icons.get(a.key).copy())
            (row.getChildAt(1) as TextView).text = if (a.isWorkProfile) ctx.getString(R.string.actions_work_app, a.label) else a.label
            val check = row.getChildAt(2) as MaterialCheckBox
            check.isChecked = key in selection
            row.setOnClickListener {
                if (!selection.add(key)) selection.remove(key)
                check.isChecked = key in selection
            }
        }
    }
}
