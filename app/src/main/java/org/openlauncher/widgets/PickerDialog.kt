package org.openlauncher.widgets

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.theme.ThemeContexts
import java.util.Locale

/** A searchable single-choice list dialog (app, activity and folder pickers). */
object PickerDialog {

    class Entry<T>(val value: T, val label: String, val subtitle: String? = null, val icon: () -> Drawable?)

    /** Shows the picker; [onPick] gets the chosen value, or null when dismissed. */
    fun <T> show(base: Context, title: String, entries: List<Entry<T>>, onPick: (T?) -> Unit): AlertDialog {
        // Rows read the dialog theme's colours, so they match its (Style → Mode) background.
        val context = ThemeContexts.forDialog(base)
        val dp = context.resources.displayMetrics.density
        var picked = false
        lateinit var dialog: AlertDialog

        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, 0xFF000000.toInt())
        val onSurfaceVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF444444.toInt())

        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            var shown: List<Entry<T>> = entries

            override fun getItemCount() = shown.size

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val p = (12 * dp).toInt()
                    setPadding((24 * dp).toInt(), p, (24 * dp).toInt(), p)
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    isClickable = true
                    isFocusable = true
                    val tv = TypedValue()
                    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                    setBackgroundResource(tv.resourceId)
                }
                row.addView(ImageView(context), LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt()))
                val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * dp).toInt(), 0, 0, 0) }
                texts.addView(TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setTextColor(onSurface) })
                texts.addView(TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setTextColor(onSurfaceVariant) })
                row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                return object : RecyclerView.ViewHolder(row) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val e = shown[position]
                val row = holder.itemView as LinearLayout
                (row.getChildAt(0) as ImageView).setImageDrawable(e.icon())
                val texts = row.getChildAt(1) as LinearLayout
                (texts.getChildAt(0) as TextView).text = e.label
                (texts.getChildAt(1) as TextView).apply {
                    text = e.subtitle
                    visibility = if (e.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
                }
                row.setOnClickListener {
                    picked = true
                    dialog.dismiss()
                    onPick(e.value)
                }
            }
        }

        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val filter = EditText(context).apply {
            hint = context.getString(org.openlauncher.R.string.widgets_search_hint)
            isSingleLine = true
        }
        content.addView(filter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = (24 * dp).toInt()
            setMargins(m, (8 * dp).toInt(), m, 0)
        })
        val list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            this.adapter = adapter
        }
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (420 * dp).toInt()))
        filter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                adapter.shown = if (q.isEmpty()) entries else entries.filter {
                    it.label.lowercase(Locale.ROOT).contains(q) || it.subtitle?.lowercase(Locale.ROOT)?.contains(q) == true
                }
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged()
            }
        })

        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { if (!picked) onPick(null) }
            .create()
        dialog.show()
        return dialog
    }
}
