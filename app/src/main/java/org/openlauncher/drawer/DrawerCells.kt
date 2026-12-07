package org.openlauncher.drawer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.folder.FolderIcons
import org.openlauncher.folder.FolderMath
import org.openlauncher.model.AppInfo
import org.openlauncher.notifications.BadgeBinder
import org.openlauncher.ui.IconView

/** What drawer cells report back to the controller. */
interface DrawerCallbacks {
    fun onAppClick(app: AppInfo, view: View)
    /** [anchor] is the view to anchor a popup at, [visual] the view to drag. */
    fun onAppLongClick(app: AppInfo, anchor: View, visual: View): Boolean
    fun onFolderClick(folder: DrawerFolder, view: View)
    /** Folder popup: Remove, Select apps, Sort, Edit. */
    fun onFolderLongClick(folder: DrawerFolder, view: View): Boolean
    fun onChipClick(chip: ShortcutChip, view: View)
    fun onSearchEverywhere()
    /** Observes icon touches to turn long-press + move into a drag; must not consume events. */
    val iconTouchListener: View.OnTouchListener
}

/**
 * Builds and binds every kind of drawer cell (grid icon, list row, chips, frequent row, ...).
 * Shared by the vertical/list RecyclerView, the horizontal pages and drawer folder windows so
 * they look and behave the same.
 */
class DrawerCells(private val context: Context, private val callbacks: DrawerCallbacks) {
    var config: DrawerConfig? = null
    lateinit var colors: DrawerColors

    private val cfg: DrawerConfig get() = config!!
    private val icons = context.app.icons
    private val dp = context.resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * dp).toInt()

    private val click = View.OnClickListener { v ->
        when (val t = v.tag) {
            is AppInfo -> callbacks.onAppClick(t, v)
            is DrawerFolder -> callbacks.onFolderClick(t, v)
        }
    }

    private val longClick = View.OnLongClickListener { v ->
        when (val t = v.tag) {
            is AppInfo -> callbacks.onAppLongClick(t, v, visualOf(v))
            is DrawerFolder -> callbacks.onFolderLongClick(t, v)
            else -> false
        }
    }

    fun visualOf(v: View): View = (v.getTag(R.id.drawer_tag_visual) as? View) ?: v

    private fun ripple(): Drawable =
        RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(colors.text, 0x22)), null, null)

    private fun wireGestures(v: View) {
        v.setOnClickListener(click)
        v.setOnLongClickListener(longClick)
        v.setOnTouchListener(callbacks.iconTouchListener)
        v.isHapticFeedbackEnabled = true
    }

    // ---- Grid icon ----

    fun newIconView(): IconView = IconView(context).apply {
        iconScalePercent = cfg.iconPercent
        showLabel = cfg.labels
        useSurfaceStyle(colors.text)
        setPadding(dp(2), dp(8), dp(2), dp(8))
        background = ripple()
        wireGestures(this)
    }

    fun bindApp(v: IconView, app: AppInfo) {
        v.tag = app
        v.bind(icons.get(app.key), app.label)
        BadgeBinder.bind(v, app.key)
    }

    /** Custom icon from the Edit dialog, else the same preview as desktop folders (Folder icon settings). */
    fun folderIcon(folder: DrawerFolder): Drawable =
        folder.icon?.let { icons.resolveRef(it) }
            ?: FolderIcons.drawableFor(context, folder.apps.take(FolderMath.MAX_PREVIEW).map { icons.get(it.key) }, colors.field)

    fun bindFolder(v: IconView, folder: DrawerFolder) {
        BadgeBinder.unbind(v)
        v.tag = folder
        v.bind(folderIcon(folder), folder.name)
    }

    fun bindCell(v: IconView, item: DrawerItem) {
        when (item) {
            is DrawerItem.App -> bindApp(v, item.app)
            is DrawerItem.Folder -> bindFolder(v, item.folder)
            else -> Unit
        }
    }

    // ---- List row (List style) ----

    fun newListRow(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(6), dp(16), dp(6))
        background = ripple()
        val size = dp(40 * cfg.iconPercent / 100f)
        val image = ImageView(context)
        addView(image, LinearLayout.LayoutParams(size, size))
        val label = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(colors.text)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), 0, 0, 0)
        }
        addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        setTag(R.id.drawer_tag_visual, image)
        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        wireGestures(this)
    }

    fun bindListRow(row: LinearLayout, item: DrawerItem) {
        val image = row.getChildAt(0) as ImageView
        val label = row.getChildAt(1) as TextView
        when (item) {
            is DrawerItem.App -> {
                row.tag = item.app
                // ImageView changes drawable bounds, so give it a private copy of the shared icon.
                val d = icons.get(item.app.key)
                image.setImageDrawable(d.constantState?.newDrawable(context.resources)?.mutate() ?: d)
                label.text = item.app.label
                row.contentDescription = item.app.label
            }
            is DrawerItem.Folder -> {
                row.tag = item.folder
                image.setImageDrawable(folderIcon(item.folder))
                label.text = item.folder.name
                row.contentDescription = item.folder.name
            }
            else -> Unit
        }
    }

    // ---- Frequent shortcuts chips ----

    fun newChipsRow(): HorizontalScrollView = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(12), dp(4), dp(12), dp(4))
        addView(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL })
        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    fun bindChips(row: HorizontalScrollView, chips: List<ShortcutChip>) {
        val box = row.getChildAt(0) as LinearLayout
        box.removeAllViews()
        for (chip in chips) {
            val tv = TextView(context).apply {
                text = chip.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(colors.text)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(200)
                gravity = Gravity.CENTER_VERTICAL
                compoundDrawablePadding = dp(8)
                setPadding(dp(10), 0, dp(14), 0)
                minHeight = dp(36)
                chip.icon?.let { it.setBounds(0, 0, dp(20), dp(20)); setCompoundDrawablesRelative(it, null, null, null) }
                background = RippleDrawable(
                    ColorStateList.valueOf(ColorUtils.setAlphaComponent(colors.text, 0x22)),
                    GradientDrawable().apply { setColor(this@DrawerCells.colors.field); cornerRadius = dp(18).toFloat() },
                    null,
                )
                setOnClickListener { callbacks.onChipClick(chip, it) }
            }
            box.addView(tv, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
    }

    // ---- Frequently used apps row ----

    fun newFrequentRow(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    fun bindFrequent(row: LinearLayout, apps: List<AppInfo>) {
        val slots = cfg.columns
        while (row.childCount < slots) row.addView(newIconView(), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        while (row.childCount > slots) row.removeViewAt(row.childCount - 1)
        for (i in 0 until slots) {
            val v = row.getChildAt(i) as IconView
            val app = apps.getOrNull(i)
            if (app != null) {
                bindApp(v, app); v.visibility = View.VISIBLE
            } else {
                v.tag = null; v.visibility = View.INVISIBLE
            }
        }
    }

    // ---- Cards ----

    /** The drawer's CardsHost view; moved into whichever slot is bound (slots may be recreated). */
    var cardsView: View? = null

    fun newCardsSlot(): android.widget.FrameLayout = android.widget.FrameLayout(context).apply {
        setPadding(dp(12), dp(4), dp(12), dp(4))
        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    fun bindCards(slot: android.widget.FrameLayout) {
        val v = cardsView ?: return
        if (v.parent === slot) return
        (v.parent as? ViewGroup)?.removeView(v)
        slot.addView(v, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    // ---- Divider ----

    fun newDivider(): View = View(context).apply {
        setBackgroundColor(colors.divider)
        layoutParams = ViewGroup.MarginLayoutParams(MATCH_PARENT, dp(1)).apply {
            setMargins(dp(24), dp(8), dp(24), dp(8))
        }
    }

    // ---- Search everywhere ----

    fun newSearchEverywhere(): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(colors.accent)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = ripple()
        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        setOnClickListener { callbacks.onSearchEverywhere() }
    }

    fun bindSearchEverywhere(v: TextView, item: DrawerItem.SearchEverywhere) {
        val action = context.getString(R.string.drawer_search_everywhere_for, item.query)
        v.text = if (item.noResults) context.getString(R.string.drawer_no_results) + "\n" + action else action
    }
}
