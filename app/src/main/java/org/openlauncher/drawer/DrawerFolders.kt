package org.openlauncher.drawer

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.folder.FolderIcons
import org.openlauncher.folder.FolderMath
import org.openlauncher.folder.FolderSnapshot
import org.openlauncher.folder.FolderSource
import org.openlauncher.folder.FolderWindow
import org.openlauncher.icons.IconPicker
import org.openlauncher.model.AppInfo
import org.openlauncher.notifications.BadgeBinder
import org.openlauncher.popup.LongPressDrag
import org.openlauncher.popup.PopupAction
import org.openlauncher.popup.PopupContainer
import org.openlauncher.popup.PopupControllerImpl
import org.openlauncher.popup.PopupEntry
import org.openlauncher.popup.PopupMenuModel
import org.openlauncher.popup.PopupStyle
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.ui.IconView

/** What a drawer folder window needs from the drawer. */
interface DrawerFolderHost {
    /** Every drawer folder as currently shown (user folders and category folders). */
    val folders: StateFlow<List<DrawerFolder>>
    fun launchFromFolder(app: AppInfo, view: View)
    fun dragFromFolder(app: AppInfo, view: View, rawX: Float, rawY: Float)
}

/**
 * A drawer folder shown in the shared [FolderWindow] (same window and styling as desktop folders,
 * DESIGN.md → Folders). Contents come from drawer groups / categories, not the layout database.
 */
class DrawerFolderSource(
    private val launcher: Launcher,
    private val folderId: String,
    private val host: DrawerFolderHost,
) : FolderSource {
    private val icons = launcher.app.icons

    private fun find(list: List<DrawerFolder>) = list.firstOrNull { it.id == folderId }
    private fun snapshot(f: DrawerFolder) = FolderSnapshot(f.name, f.apps)

    override fun current(): FolderSnapshot? = find(host.folders.value)?.let(::snapshot)

    override val updates: Flow<FolderSnapshot?> =
        host.folders.map { list -> find(list)?.let(::snapshot) }.distinctUntilChanged()

    override fun backdrop(): List<View> = listOf(launcher.homeLayer, launcher.drawerLayer)

    override fun rename(name: String?) {
        find(host.folders.value)?.let { DrawerFolderActions.rename(launcher, it, name) }
    }

    override fun selectApps() {
        find(host.folders.value)?.let { DrawerFolderActions.selectApps(launcher, it) }
    }

    /** Drawer folders always list their apps alphabetically, so Sort has nothing to do. */
    override fun sort() = Unit

    override fun bindCell(cell: IconView, entry: Any, window: FolderWindow) {
        val app = entry as AppInfo
        cell.tag = app
        cell.bind(icons.get(app.key), app.label)
        BadgeBinder.bind(cell, app.key)
        cell.setOnTouchListener(LongPressDrag(
            onClick = { v ->
                host.launchFromFolder(app, v)
                window.close(animate = false)
            },
            onLongPress = { v -> launcher.popup.showForApp(app, v, Surface.DRAWER) },
            onDragStart = { v, x, y ->
                launcher.popup.dismiss()
                host.dragFromFolder(app, v, x, y)
                window.close(animate = false)
            },
        ))
    }
}

/** Drawer folder edits: rename, Select apps, Edit (name and icon), Remove, and the long-press popup. */
object DrawerFolderActions {

    fun categoryName(context: Context, c: DrawerCategory): String = context.getString(
        when (c) {
            DrawerCategory.ENTERTAINMENT -> R.string.drawer_category_entertainment
            DrawerCategory.FINANCE -> R.string.drawer_category_finance
            DrawerCategory.FOOD -> R.string.drawer_category_food
            DrawerCategory.GAMES -> R.string.drawer_category_games
            DrawerCategory.SHOPPING -> R.string.drawer_category_shopping
            DrawerCategory.SOCIAL -> R.string.drawer_category_social
            DrawerCategory.TRAVEL -> R.string.drawer_category_travel
            DrawerCategory.OTHER -> R.string.drawer_category_other
        }
    )

    /**
     * Long-press popup for a drawer folder, the same entries and look as the desktop folder popup
     * (Remove, Select apps, Sort, Edit). Returns the popup so the drawer can dismiss it on Back.
     */
    fun showPopup(launcher: Launcher, folder: DrawerFolder, anchor: View, onDismissed: () -> Unit): PopupContainer {
        lateinit var popup: PopupContainer
        popup = PopupContainer(launcher, onDismissed)
        val entries = PopupMenuModel.forFolder().textList.map { a ->
            val (label, icon) = PopupControllerImpl.labelAndIcon(a)
            PopupEntry(launcher.getString(label), icon) {
                popup.dismiss(animate = true)
                when (a) {
                    PopupAction.REMOVE -> remove(launcher, folder)
                    PopupAction.SELECT_APPS -> selectApps(launcher, folder)
                    PopupAction.SORT -> Unit // drawer folders are always alphabetical
                    PopupAction.EDIT -> edit(launcher, folder)
                    else -> Unit
                }
            }
        }
        launcher.overlayLayer.addView(popup, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        popup.build(null, emptyList(), entries, emptyList())
        popup.showAt(anchor)
        return popup
    }

    /** Remove: a user folder's group is deleted, a category folder is hidden. Apps stay in the list. */
    fun remove(launcher: Launcher, folder: DrawerFolder) {
        val store = DrawerGroupStore.get(launcher)
        if (folder.category != null) {
            store.setFolderMeta(folder.id, meta(store, folder.id).copy(hidden = true))
        } else {
            store.delete(folder.id)
        }
    }

    /** Name field / Edit dialog. A cleared name keeps a user folder's name and resets a category's. */
    fun rename(launcher: Launcher, folder: DrawerFolder, name: String?) {
        val store = DrawerGroupStore.get(launcher)
        val cat = folder.category
        if (cat != null) {
            val custom = name?.takeIf { it != categoryName(launcher, cat) }
            val m = meta(store, folder.id)
            if (m.name != custom) store.setFolderMeta(folder.id, m.copy(name = custom))
        } else if (name != null && name != folder.name) {
            store.rename(folder.id, name)
        }
    }

    private fun meta(store: DrawerGroupStore, id: String) = store.folderMeta.value[id] ?: DrawerFolderMeta()

    /** "Edit folder" checklist of every app shown in the drawer; checked apps are in the folder. */
    fun selectApps(launcher: Launcher, folder: DrawerFolder) {
        val app = launcher.app
        val store = DrawerGroupStore.get(launcher)
        val hidden = app.hiddenApps.hidden.value
        val apps = app.apps.apps.value.filter { it.key !in hidden }
            .map { it.copy(label = app.icons.labelFor(it)) }
            .sortedWith(compareBy(java.text.Collator.getInstance()) { it.label })
        val inFolder = folder.apps.map { it.key }.toSet()
        val checked = BooleanArray(apps.size) { apps[it].key in inFolder }
        MaterialAlertDialogBuilder(ThemeContexts.forDialog(launcher))
            .setTitle(R.string.folder_edit_folder)
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
            .setPositiveButton(R.string.folder_done) { _, _ ->
                val selected = apps.filterIndexed { i, _ -> checked[i] }.map { it.key.flatten() }.toSet()
                val cat = folder.category
                if (cat != null) {
                    val manifest = app.apps.apps.value.associate { it.key.flatten() to it.category }
                    val current = DrawerCategories.Manual(store.categoryOverrides.value, store.categoryExcluded.value)
                    store.setCategoryManual(DrawerCategories.applySelection(cat, manifest, selected, current))
                } else {
                    val group = store.groups.value.firstOrNull { it.id == folder.id } ?: return@setPositiveButton
                    // Members not offered here (hidden or uninstalled apps) stay in the group.
                    val offered = apps.map { it.key.flatten() }.toSet()
                    store.setMembers(group.id, group.members.filter { it !in offered } + apps.map { it.key.flatten() }.filter { it in selected })
                }
            }
            .setNegativeButton(R.string.folder_cancel, null)
            .show()
    }

    /** Edit: folder icon (icon picker; Reset returns to the preview) and name. */
    fun edit(launcher: Launcher, folder: DrawerFolder) {
        val ui = ThemeContexts.wrap(launcher)
        val style = PopupStyle(launcher, ThemeContexts.dialogColors(launcher))
        val store = DrawerGroupStore.get(launcher)
        var icon = folder.icon
        fun drawable(ref: String?): Drawable = ref?.let { launcher.app.icons.resolveRef(it) }
            ?: FolderIcons.drawableFor(launcher, folder.apps.take(FolderMath.MAX_PREVIEW).map { launcher.app.icons.get(it.key) }, style.colors.container)

        val content = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(24), style.dp(12), style.dp(24), 0)
        }
        val preview = ImageView(ui).apply {
            setImageDrawable(drawable(icon))
            background = style.ripple(style.dpf(36f))
            contentDescription = launcher.getString(R.string.drawer_folder_icon)
            setOnClickListener {
                IconPicker(launcher, null) { ref ->
                    icon = ref
                    setImageDrawable(drawable(ref))
                }.show()
            }
        }
        content.addView(preview, LinearLayout.LayoutParams(style.dp(72), style.dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        content.addView(TextView(ui).apply {
            setText(R.string.drawer_folder_icon_hint)
            setTextColor(style.onSurfaceVariant)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, style.dp(6), 0, style.dp(12))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val layout = TextInputLayout(ui).apply { hint = launcher.getString(R.string.drawer_folder_name) }
        val field = TextInputEditText(layout.context).apply { setText(folder.name); isSingleLine = true }
        layout.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        content.addView(layout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        MaterialAlertDialogBuilder(ui)
            .setTitle(R.string.drawer_folder_edit_title)
            .setView(content)
            .setPositiveButton(R.string.drawer_folder_save) { _, _ ->
                rename(launcher, folder, field.text?.toString()?.trim().orEmpty().ifEmpty { null })
                val m = meta(store, folder.id)
                if (m.icon != icon) store.setFolderMeta(folder.id, m.copy(icon = icon))
            }
            .setNegativeButton(R.string.drawer_folder_cancel, null)
            .show()
    }
}
