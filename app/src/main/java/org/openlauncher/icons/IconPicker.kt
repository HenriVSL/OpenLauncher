package org.openlauncher.icons

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.theme.ThemeContexts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.AppKey
import java.io.File
import java.util.UUID

/**
 * Replacement-icon picker for the Edit shortcut dialog. Calls [onPicked] with a custom icon
 * reference ("pack:", "app:", "file:"), or null for Reset; not at all when cancelled.
 */
class IconPicker(private val launcher: Launcher, private val forKey: AppKey?, private val onPicked: (String?) -> Unit) {

    private val icons get() = launcher.app.icons
    private val dp = launcher.resources.displayMetrics.density
    /** Dialogs and their content follow Style → Palette/Mode (the Launcher's own theme does not). */
    private val ui by lazy { ThemeContexts.wrap(launcher) }

    fun show() {
        val options = arrayOf(
            launcher.getString(R.string.icons_source_pack),
            launcher.getString(R.string.builtin_icon_source),
            launcher.getString(R.string.icons_source_apps),
            launcher.getString(R.string.icons_source_gallery),
            launcher.getString(R.string.icons_source_reset),
        )
        MaterialAlertDialogBuilder(ui)
            .setTitle(R.string.icons_pick_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> pickPack()
                    1 -> org.openlauncher.icons.builtin.BuiltInIcons.showPicker(launcher) { onPicked(it) }
                    2 -> pickApp()
                    3 -> pickGallery()
                    4 -> onPicked(null)
                }
            }
            .show()
    }

    private fun pickPack() {
        val packs = IconPacks.installed(launcher)
        when {
            packs.isEmpty() -> Toast.makeText(launcher, R.string.icons_no_packs, Toast.LENGTH_SHORT).show()
            packs.size == 1 -> packGrid(packs[0])
            else -> MaterialAlertDialogBuilder(ui)
                .setTitle(R.string.icons_pick_pack)
                .setItems(packs.map { it.label }.toTypedArray()) { _, i -> packGrid(packs[i]) }
                .show()
        }
    }

    private fun packGrid(info: IconPackInfo) {
        val pack = icons.loadPack(info.packageName) ?: return
        // The pack's own icon for this app first, then everything it maps.
        val own = forKey?.let { pack.filter.drawableFor(it.component.packageName, it.component.className) }
        val names = listOfNotNull(own) + pack.filter.drawables.filter { it != own }
        val density = launcher.resources.displayMetrics.densityDpi
        grid(
            title = info.label,
            items = names.map { name -> GridItem(name, null) { pack.drawable(name, density) } },
            searchable = true,
        ) { onPicked("${IconCache.PACK}${info.packageName}/${it.label}") }
    }

    private fun pickApp() {
        val apps = launcher.app.apps.apps.value
        grid(
            title = launcher.getString(R.string.icons_source_apps),
            items = apps.map { a -> GridItem(a.label, a.key) { icons.resolveRef(IconCache.APP + a.key.flatten()) } },
            searchable = true,
        ) { onPicked(IconCache.APP + it.key!!.flatten()) }
    }

    private fun pickGallery() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        launcher.startForResult(intent) { code, data ->
            val uri = data?.data
            if (code != Activity.RESULT_OK || uri == null) return@startForResult
            CoroutineScope(Dispatchers.Main).launch {
                val name = withContext(Dispatchers.IO) { runCatching { importImage(uri) }.getOrNull() }
                if (name == null) Toast.makeText(launcher, R.string.icons_image_failed, Toast.LENGTH_SHORT).show()
                else onPicked(IconCache.FILE + name)
            }
        }
    }

    /** Decodes (downsampled to ≤ 512 px) and stores the image as PNG in filesDir/icons. */
    private fun importImage(uri: Uri): String? {
        val cr = launcher.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val name = "${UUID.randomUUID()}.png"
        File(IconCache.iconDir(launcher), name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return name
    }

    private class GridItem(val label: String, val key: AppKey?, val load: () -> Drawable?)

    private fun grid(title: String, items: List<GridItem>, searchable: Boolean, onChoose: (GridItem) -> Unit) {
        var dialog: AlertDialog? = null
        val adapter = GridAdapter { dialog?.dismiss(); onChoose(it) }
        adapter.submit(items)
        val root = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        if (searchable) {
            root.addView(EditText(ui).apply {
                hint = launcher.getString(R.string.icons_search_hint)
                isSingleLine = true
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        val q = s?.toString()?.trim().orEmpty()
                        adapter.submit(if (q.isEmpty()) items else items.filter { it.label.contains(q, ignoreCase = true) })
                    }
                })
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                leftMargin = (20 * dp).toInt(); rightMargin = (20 * dp).toInt()
            })
        }
        val rv = RecyclerView(ui).apply {
            layoutManager = GridLayoutManager(ui, 4)
            this.adapter = adapter
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), 0)
        }
        root.addView(rv, LinearLayout.LayoutParams(MATCH_PARENT, (420 * dp).toInt()))
        dialog = MaterialAlertDialogBuilder(ui).setTitle(title).setView(root)
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private inner class GridAdapter(private val onClick: (GridItem) -> Unit) : RecyclerView.Adapter<GridAdapter.VH>() {
        private var data: List<GridItem> = emptyList()

        fun submit(list: List<GridItem>) {
            data = list
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        inner class VH(val root: LinearLayout, val image: ImageView, val label: TextView) : RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val image = ImageView(ui)
            val label = TextView(ui).apply {
                textSize = 11f; maxLines = 1; gravity = Gravity.CENTER
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val root = LinearLayout(ui).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
                isClickable = true
                isFocusable = true
                val tv = android.util.TypedValue()
                launcher.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                addView(image, LinearLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt()))
                addView(label, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            return VH(root, image, label)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = data[position]
            holder.label.text = item.label
            holder.image.setImageDrawable(null)
            holder.root.tag = item
            // Decoding pack PNGs can take a few ms each; keep scrolling smooth.
            CoroutineScope(Dispatchers.Main).launch {
                val d = withContext(Dispatchers.IO) { runCatching { item.load() }.getOrNull() }
                if (holder.root.tag === item) holder.image.setImageDrawable(d)
            }
            holder.root.setOnClickListener { onClick(item) }
        }

        override fun getItemCount() = data.size
    }
}
