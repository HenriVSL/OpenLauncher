package org.openlauncher.settings

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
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
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.openlauncher.R
import org.openlauncher.search.SearchExtraPrefs
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.themeColor
import org.openlauncher.settings.screens.SettingsTabScreens

/**
 * Search → Search with providers: drag to reorder, tick to enable, add custom URL templates.
 * Writes Prefs.SEARCH_PROVIDERS through [SearchProviderList] after every change.
 */
class SearchProvidersFragment : Fragment() {

    private var entries: MutableList<SearchProviderList.Entry> = mutableListOf()
    private lateinit var adapter: Adapter
    private lateinit var touchHelper: ItemTouchHelper

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        entries = SearchProviderList.editorEntries(
            ctx.app.prefs[Prefs.SEARCH_PROVIDERS], SearchExtraPrefs.customProviders(ctx.app.prefs).map { it.id },
        ).toMutableList()
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(ctx).apply {
            setText(R.string.settings_providers_info)
            appearance(Attr.summaryText)
            setTextColor(ctx.themeColor(Attr.onSurfaceVariant))
            setPadding(ctx.dp(20), ctx.dp(12), ctx.dp(20), ctx.dp(8))
        })
        adapter = Adapter()
        val list = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = this@SearchProvidersFragment.adapter
        }
        touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                val a = from.bindingAdapterPosition; val b = to.bindingAdapterPosition
                entries = SearchProviderList.move(entries, a, b).toMutableList()
                adapter.notifyItemMoved(a, b)
                return true
            }
            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
            override fun isLongPressDragEnabled() = true
            override fun clearView(rv: RecyclerView, holder: RecyclerView.ViewHolder) {
                super.clearView(rv, holder)
                save()
            }
        })
        touchHelper.attachToRecyclerView(list)
        box.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val add = MaterialButton(ctx).apply {
            setText(R.string.settings_providers_add)
            setOnClickListener { addCustom() }
        }
        box.addView(add, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.END
            setMargins(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(16))
        })
        ViewCompat.setOnApplyWindowInsetsListener(box) { v, insets ->
            v.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            insets
        }
        return box
    }

    private fun save() {
        requireContext().app.prefs.set(Prefs.SEARCH_PROVIDERS, SearchProviderList.toPref(entries))
    }

    private fun addCustom() {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(24), ctx.dp(8), ctx.dp(24), 0) }
        val nameL = TextInputLayout(ctx).apply { hint = getString(R.string.settings_providers_name) }
        val name = TextInputEditText(nameL.context).apply { isSingleLine = true }
        nameL.addView(name)
        val urlL = TextInputLayout(ctx).apply {
            hint = getString(R.string.settings_providers_url)
            helperText = getString(R.string.settings_providers_url_help)
        }
        val url = TextInputEditText(urlL.context).apply { isSingleLine = true; setText("https://") }
        urlL.addView(url)
        box.addView(nameL)
        box.addView(urlL)
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.settings_providers_add)
            .setView(box)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text?.toString()?.trim().orEmpty()
            val u = url.text?.toString()?.trim().orEmpty()
            nameL.error = if (n.isEmpty()) getString(R.string.settings_providers_name_missing) else null
            urlL.error = if (!SearchProviderList.isValidTemplate(u)) getString(R.string.settings_providers_url_invalid) else null
            if (n.isNotEmpty() && SearchProviderList.isValidTemplate(u)) {
                val p = SearchExtraPrefs.addCustomProvider(ctx.app.prefs, n, u) ?: return@setOnClickListener
                val firstDisabled = entries.indexOfFirst { !it.enabled }.let { if (it < 0) entries.size else it }
                entries.add(firstDisabled, SearchProviderList.Entry(p.id, true))
                adapter.notifyItemInserted(firstDisabled)
                save()
                dialog.dismiss()
            }
        }
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = entries.size

        @SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = parent.context
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dp(56)
                setPadding(ctx.dp(8), ctx.dp(4), ctx.dp(12), ctx.dp(4))
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
            val holder = object : RecyclerView.ViewHolder(row) {}
            val handle = TextView(ctx).apply {
                text = "≡"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                contentDescription = getString(R.string.settings_providers_drag)
                setOnTouchListener { _, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) touchHelper.startDrag(holder)
                    false
                }
            }
            row.addView(handle, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
            val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(ctx).apply { appearance(Attr.titleText) })
            texts.addView(TextView(ctx).apply { appearance(Attr.summaryText); setTextColor(ctx.themeColor(Attr.onSurfaceVariant)) })
            row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(MaterialCheckBox(ctx))
            row.addView(ImageView(ctx).apply {
                setImageResource(android.R.drawable.ic_menu_delete)
                contentDescription = getString(R.string.settings_providers_delete)
                setPadding(ctx.dp(12), ctx.dp(12), ctx.dp(12), ctx.dp(12))
            }, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
            return holder
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = holder.itemView as LinearLayout
            val e = entries[position]
            val texts = row.getChildAt(1) as LinearLayout
            (texts.getChildAt(0) as TextView).text = SettingsTabScreens.providerLabel(row.context, e.id)
            (texts.getChildAt(1) as TextView).apply {
                val custom = if (e.isCustom) SearchExtraPrefs.customProviders(row.context.app.prefs).firstOrNull { it.id == e.id } else null
                text = custom?.webUrl
                visibility = if (custom == null) View.GONE else View.VISIBLE
            }
            val check = row.getChildAt(2) as MaterialCheckBox
            val delete = row.getChildAt(3)
            check.setOnCheckedChangeListener(null)
            check.isChecked = e.enabled
            delete.visibility = if (e.isCustom) View.VISIBLE else View.GONE
            check.setOnCheckedChangeListener { _, checked ->
                val i = holder.bindingAdapterPosition
                if (i == RecyclerView.NO_POSITION) return@setOnCheckedChangeListener
                entries[i] = entries[i].copy(enabled = checked)
                save()
            }
            delete.setOnClickListener {
                val i = holder.bindingAdapterPosition
                if (i == RecyclerView.NO_POSITION) return@setOnClickListener
                SearchExtraPrefs.removeCustomProvider(row.context.app.prefs, entries[i].id)
                entries.removeAt(i)
                notifyItemRemoved(i)
                save()
            }
        }
    }
}
