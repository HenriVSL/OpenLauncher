package org.openlauncher.settings

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.AppInfo
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.selectableBackground
import org.openlauncher.settings.framework.themeColor

/** App drawer → Hide apps: a checklist of every app backed by app.hiddenApps. */
class HideAppsFragment : Fragment() {

    private var scope: CoroutineScope? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val field = TextInputLayout(ctx).apply {
            hint = getString(R.string.settings_hide_apps_search)
            setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), 0)
        }
        val edit = TextInputEditText(field.context).apply { isSingleLine = true }
        field.addView(edit)
        box.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        box.addView(TextView(ctx).apply {
            setText(R.string.settings_hide_apps_info)
            appearance(Attr.summaryText)
            setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
            setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), ctx.dp(8))
        })
        val adapter = Adapter()
        val list = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            this.adapter = adapter
            clipToPadding = false
        }
        box.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(list) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(bottom = bars.bottom)
            insets
        }

        fun refresh() {
            val q = edit.text?.toString()?.trim().orEmpty()
            val hidden = ctx.app.hiddenApps.hidden.value
            // Hidden apps first so they are easy to find and unhide.
            adapter.items = ctx.app.apps.apps.value
                .filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) }
                .sortedBy { if (it.key in hidden) 0 else 1 }
            @Suppress("NotifyDataSetChanged") adapter.notifyDataSetChanged()
        }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        refresh()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { s ->
            s.launch { ctx.app.apps.apps.collect { refresh() } }
        }
        return box
    }

    override fun onDestroyView() {
        scope?.cancel()
        scope = null
        super.onDestroyView()
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<AppInfo> = emptyList()

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = parent.context
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(12), ctx.dp(8))
                selectableBackground()
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
            row.addView(ImageView(ctx), LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)).apply { marginEnd = ctx.dp(16) })
            row.addView(TextView(ctx).apply { appearance(Attr.titleText) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(MaterialCheckBox(ctx).apply { isClickable = false; isFocusable = false })
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val a = items[position]
            val row = holder.itemView as LinearLayout
            val ctx = row.context
            (row.getChildAt(0) as ImageView).setImageDrawable(ctx.app.icons.get(a.key).copy())
            (row.getChildAt(1) as TextView).text = if (a.isWorkProfile) getString(R.string.actions_work_app, a.label) else a.label
            val check = row.getChildAt(2) as MaterialCheckBox
            check.isChecked = ctx.app.hiddenApps.isHidden(a.key)
            row.setOnClickListener {
                val hide = !ctx.app.hiddenApps.isHidden(a.key)
                ctx.app.hiddenApps.setHidden(a.key, hide)
                check.isChecked = hide
            }
        }
    }
}
