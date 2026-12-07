package org.openlauncher.icons.builtin

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.R

/**
 * OpenLauncher's built-in icon set (DESIGN.md → Desktop icons → Edit shortcut: "the built-in set
 * (Marshmallow-style system icons)"): flat circle vector icons for common system apps, shipped as
 * `res/drawable/builtin_icon_<name>.xml`.
 *
 * Custom icon reference: `builtin:<name>` (for LayoutItem.customIcon and IconOverrides), e.g.
 * `builtin:phone`. IconCache resolves it with [resolve]; render it like an icon-pack drawable
 * (as designed, no reshaping), since the set already has its own circular shape.
 */
object BuiltInIcons {
    const val SCHEME = "builtin:"

    class Icon(val name: String, val drawable: Int, val label: Int) {
        val ref: String get() = SCHEME + name
    }

    val all: List<Icon> = listOf(
        Icon("phone", R.drawable.builtin_icon_phone, R.string.builtin_icon_label_phone),
        Icon("messages", R.drawable.builtin_icon_messages, R.string.builtin_icon_label_messages),
        Icon("contacts", R.drawable.builtin_icon_contacts, R.string.builtin_icon_label_contacts),
        Icon("camera", R.drawable.builtin_icon_camera, R.string.builtin_icon_label_camera),
        Icon("gallery", R.drawable.builtin_icon_gallery, R.string.builtin_icon_label_gallery),
        Icon("browser", R.drawable.builtin_icon_browser, R.string.builtin_icon_label_browser),
        Icon("email", R.drawable.builtin_icon_email, R.string.builtin_icon_label_email),
        Icon("calendar", R.drawable.builtin_icon_calendar, R.string.builtin_icon_label_calendar),
        Icon("clock", R.drawable.builtin_icon_clock, R.string.builtin_icon_label_clock),
        Icon("calculator", R.drawable.builtin_icon_calculator, R.string.builtin_icon_label_calculator),
        Icon("settings", R.drawable.builtin_icon_settings, R.string.builtin_icon_label_settings),
        Icon("maps", R.drawable.builtin_icon_maps, R.string.builtin_icon_label_maps),
        Icon("music", R.drawable.builtin_icon_music, R.string.builtin_icon_label_music),
        Icon("files", R.drawable.builtin_icon_files, R.string.builtin_icon_label_files),
        Icon("store", R.drawable.builtin_icon_store, R.string.builtin_icon_label_store),
        Icon("notes", R.drawable.builtin_icon_notes, R.string.builtin_icon_label_notes),
        Icon("video", R.drawable.builtin_icon_video, R.string.builtin_icon_label_video),
        Icon("recorder", R.drawable.builtin_icon_recorder, R.string.builtin_icon_label_recorder),
        Icon("downloads", R.drawable.builtin_icon_downloads, R.string.builtin_icon_label_downloads),
        Icon("apps", R.drawable.builtin_icon_apps, R.string.builtin_icon_label_apps),
    )

    private val byName = all.associateBy { it.name }

    fun isBuiltIn(ref: String?): Boolean = ref != null && ref.startsWith(SCHEME)

    fun find(ref: String): Icon? = byName[ref.removePrefix(SCHEME)]

    /** The drawable for a `builtin:<name>` reference, or null when the name is unknown. */
    fun resolve(context: Context, ref: String): Drawable? =
        find(ref)?.let { ContextCompat.getDrawable(context, it.drawable)?.mutate() }

    /** Shows the set as a grid; [onPicked] gets the chosen `builtin:<name>` reference. */
    fun showPicker(base: Context, onPicked: (String) -> Unit) {
        val context = ThemeContexts.forDialog(base)
        val d = context.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        var dialog: AlertDialog? = null
        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(8), px(12), px(8))
        }
        all.chunked(4).forEach { rowIcons ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (icon in rowIcons) {
                val cell = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, px(8), 0, px(8))
                    isClickable = true
                    isFocusable = true
                    contentDescription = context.getString(icon.label)
                    val tv = android.util.TypedValue()
                    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                    setBackgroundResource(tv.resourceId)
                    setOnClickListener { dialog?.dismiss(); onPicked(icon.ref) }
                }
                cell.addView(ImageView(context).apply { setImageResource(icon.drawable) }, LinearLayout.LayoutParams(px(48), px(48)))
                cell.addView(TextView(context).apply {
                    setText(icon.label)
                    textSize = 11f
                    maxLines = 1
                    gravity = Gravity.CENTER
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                row.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            repeat(4 - rowIcons.size) { row.addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.builtin_icon_picker_title)
            .setView(ScrollView(context).apply { addView(grid) })
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
