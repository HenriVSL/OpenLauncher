package org.openlauncher.popup

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.LayoutItem
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.SurfaceColors
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.theme.ThemeSurface
import org.openlauncher.theme.ThemeViews

/**
 * Colours (Style → Popup menu, from the theming engine) and small view helpers shared by popups,
 * sheets and folder windows. Pass [colors] to paint content that sits on another background, e.g.
 * [ThemeContexts.dialogColors] for views inside a Material dialog.
 */
class PopupStyle(
    private val context: Context,
    val colors: SurfaceColors = LauncherTheme.get(context).colors(ThemeSurface.POPUP),
) {
    /** Card background; carries Style → Popup menu → Transparency. */
    val surface = colors.background
    val surfaceHigh = colors.container
    val onSurface = colors.text
    val onSurfaceVariant = colors.secondaryText
    val primary = colors.accent
    val outline = colors.divider
    val onPrimary = colors.onAccent
    val radiusPx get() = dp(context.app.prefs[Prefs.POPUP_RADIUS]).toFloat()

    fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()
    fun dpf(v: Float): Float = v * context.resources.displayMetrics.density

    fun rounded(color: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    /** Borderless-ish press feedback that stays inside the card's corners. */
    fun ripple(radius: Float = 0f): RippleDrawable {
        val mask = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = radius }
        return RippleDrawable(ColorStateList.valueOf(colors.ripple), null, mask)
    }

    fun spSize(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, context.resources.displayMetrics)

    companion object {
        fun animationsOff(context: Context) = context.app.prefs[Prefs.LF_DISABLE_ANIMATIONS]

        /** Position of [v] in [parent]'s coordinates (both on screen). */
        fun rectIn(v: View, parent: View): android.graphics.Rect {
            val a = IntArray(2); val b = IntArray(2)
            v.getLocationOnScreen(a); parent.getLocationOnScreen(b)
            val l = a[0] - b[0]; val t = a[1] - b[1]
            return android.graphics.Rect(l, t, l + v.width, t + v.height)
        }
    }
}

/**
 * Undo for removals. Takes a snapshot of every item the removal can touch (the removed items, and
 * for items inside a folder the folder and its other contents, which the folder controller may
 * turn back into a plain icon). Undo puts each snapshot row back as it was.
 */
object UndoBar {
    fun snapshotFor(launcher: Launcher, item: LayoutItem): List<LayoutItem> {
        val layout = launcher.app.layout
        val out = LinkedHashMap<Long, LayoutItem>()
        out[item.id] = item
        layout.folderContents(item.id).forEach { out[it.id] = it }
        if (item.container > 0) {
            layout.get(item.container)?.let { folder ->
                out[folder.id] = folder
                layout.folderContents(folder.id).forEach { out[it.id] = it }
            }
        }
        return out.values.toList()
    }

    /** Removes [item] (and a folder's contents) and offers Undo when Look & feel → Show undo bar. */
    fun remove(launcher: Launcher, item: LayoutItem) {
        val layout = launcher.app.layout
        val snapshot = snapshotFor(launcher, item)
        layout.remove(item.id)
        // Widget ids are released only once Undo is no longer possible.
        val commit = { snapshot.filter { it.type == org.openlauncher.model.ItemType.WIDGET }.forEach { launcher.widgets.deleteWidget(it) } }
        if (!launcher.app.prefs[Prefs.LF_UNDO_BAR]) { commit(); return }
        val bar = ThemeViews.snackbar(
            com.google.android.material.snackbar.Snackbar.make(
                launcher.root, org.openlauncher.R.string.popup_item_removed, com.google.android.material.snackbar.Snackbar.LENGTH_LONG,
            ),
            LauncherTheme.get(launcher).colors(ThemeSurface.POPUP),
        )
        // Above the dock and search bar (or the widget sheet in edit mode), never over them.
        // The feed has no dock: the bar sits at the bottom of the screen there.
        if (!launcher.feed.isOpen) launcher.home.undoAnchor?.takeIf { it.isAttachedToWindow }?.let { bar.setAnchorView(it) }
        bar.setAction(org.openlauncher.R.string.popup_undo) { restore(launcher, snapshot) }
        bar.addCallback(object : com.google.android.material.snackbar.Snackbar.Callback() {
            override fun onDismissed(transientBottomBar: com.google.android.material.snackbar.Snackbar?, event: Int) {
                if (event != DISMISS_EVENT_ACTION) commit()
            }
        })
        bar.show()
    }

    fun restore(launcher: Launcher, snapshot: List<LayoutItem>) {
        val layout = launcher.app.layout
        val present = snapshot.filter { layout.get(it.id) != null }
        val missing = snapshot.filter { layout.get(it.id) == null }
        // Folders first so restored contents never point at a missing container.
        if (missing.isNotEmpty()) layout.restore(missing.sortedBy { if (it.type == org.openlauncher.model.ItemType.FOLDER) 0 else 1 })
        layout.updateAll(present)
    }
}
