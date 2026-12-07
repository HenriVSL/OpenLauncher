package org.openlauncher.folder

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.AppInfo
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.popup.Shortcuts
import org.openlauncher.util.AppActions
import java.text.Collator

/** Folder content operations shared by the folder window, folder popup and home drops. */
object FolderActions {

    /** Display label of a layout item (custom title, else the app's label). */
    fun labelOf(launcher: Launcher, item: LayoutItem): String =
        item.title?.takeIf { it.isNotEmpty() } ?: item.appKey?.let { launcher.app.apps.find(it)?.label } ?: ""

    /** Launches an app or shortcut item from a folder. */
    fun launchItem(launcher: Launcher, item: LayoutItem, source: View?) {
        when (item.type) {
            ItemType.APP -> item.appKey?.let { AppActions.launch(launcher, it, source) }
            ItemType.DEEP_SHORTCUT -> {
                val key = item.appKey ?: return
                val id = item.intentUri ?: return
                val user = launcher.app.apps.userFor(key.userSerial) ?: return
                runCatching {
                    launcher.getSystemService(LauncherApps::class.java)
                        .startShortcut(key.component.packageName, id, source?.let { AppActions.boundsOf(it) }, source?.let { AppActions.launchOptions(it.context, it)?.toBundle() }, user)
                    launcher.app.usage.recordLaunch(Shortcuts.usageKey(key.component.packageName, id))
                }
            }
            ItemType.INTENT_SHORTCUT -> launcher.widgets.openIntentShortcut(item, source)
            else -> {}
        }
    }

    /** Settings → "Edit folder": checklist of every installed app; checked apps are in the folder. */
    fun selectApps(launcher: Launcher, folderId: Long) {
        val app = launcher.app
        val apps = app.apps.apps.value
        val inFolder = app.layout.folderContents(folderId).filter { it.type == ItemType.APP }.mapNotNull { it.appKey }.toSet()
        val checked = BooleanArray(apps.size) { apps[it].key in inFolder }
        MaterialAlertDialogBuilder(ThemeContexts.forDialog(launcher))
            .setTitle(R.string.folder_edit_folder)
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
            .setPositiveButton(R.string.folder_done) { _, _ ->
                applySelection(launcher, folderId, apps.filterIndexed { i, _ -> checked[i] })
            }
            .setNegativeButton(R.string.folder_cancel, null)
            .show()
    }

    fun applySelection(launcher: Launcher, folderId: Long, selected: List<AppInfo>) {
        val layout = launcher.app.layout
        if (layout.get(folderId) == null) return
        val keys = selected.map { it.key }.toSet()
        val contents = layout.folderContents(folderId)
        contents.filter { it.type == ItemType.APP && it.appKey !in keys }.forEach { layout.remove(it.id) }
        val present = contents.mapNotNull { it.appKey }.toSet()
        var rank = (contents.maxOfOrNull { it.cellX } ?: -1) + 1
        for (a in selected) {
            if (a.key in present) continue
            layout.add(LayoutItem(type = ItemType.APP, container = folderId, cellX = rank++, appKey = a.key))
        }
        normalizeRanks(launcher, folderId)
    }

    /** Sort: alphabetical order at once (locale-aware). */
    fun sortAlphabetically(launcher: Launcher, folderId: Long) {
        val collator = Collator.getInstance()
        val contents = launcher.app.layout.folderContents(folderId)
        val sorted = FolderMath.sortAlphabetical(contents, { labelOf(launcher, it) }, { it.id }) { a, b -> collator.compare(a, b) }
        writeRanks(launcher, sorted)
    }

    /** Rewrites ranks as 0..n-1 keeping the current order. */
    fun normalizeRanks(launcher: Launcher, folderId: Long) {
        val contents = launcher.app.layout.folderContents(folderId)
        val order = FolderMath.normalize(contents.map { it.id to it.cellX })
        val byId = contents.associateBy { it.id }
        writeRanks(launcher, order.mapNotNull { byId[it] })
    }

    /** Moves the item at rank [from] to rank [to]. */
    fun move(launcher: Launcher, folderId: Long, from: Int, to: Int) {
        writeRanks(launcher, FolderMath.move(launcher.app.layout.folderContents(folderId), from, to))
    }

    /**
     * Adds [item] (new or existing) to the end of [folderId]. For home's drop-on-folder handling.
     * Returns the stored item.
     */
    fun addToFolder(launcher: Launcher, folderId: Long, item: LayoutItem): LayoutItem {
        val layout = launcher.app.layout
        val rank = layout.folderContents(folderId).size
        val moved = item.copy(container = folderId, screen = 0, cellX = rank, cellY = 0, spanX = 1, spanY = 1, subX = 0, subY = 0)
        return if (item.id == 0L || layout.get(item.id) == null) layout.add(moved) else moved.also { layout.update(it) }
    }

    private fun writeRanks(launcher: Launcher, ordered: List<LayoutItem>) {
        val changed = ordered.mapIndexedNotNull { i, it -> if (it.cellX != i || it.cellY != 0) it.copy(cellX = i, cellY = 0) else null }
        launcher.app.layout.updateAll(changed)
    }

    /**
     * Default name for a new folder: the shared android:appCategory of both apps, else unnamed.
     * Deterministic, no cloud categorisation.
     */
    fun defaultTitle(launcher: Launcher, a: LayoutItem, b: LayoutItem): String? {
        val ca = a.appKey?.let { launcher.app.apps.find(it)?.category } ?: return null
        val cb = b.appKey?.let { launcher.app.apps.find(it)?.category } ?: return null
        if (ca != cb) return null
        val res = when (ca) {
            ApplicationInfo.CATEGORY_GAME -> R.string.folder_cat_game
            ApplicationInfo.CATEGORY_AUDIO -> R.string.folder_cat_audio
            ApplicationInfo.CATEGORY_VIDEO -> R.string.folder_cat_video
            ApplicationInfo.CATEGORY_IMAGE -> R.string.folder_cat_image
            ApplicationInfo.CATEGORY_SOCIAL -> R.string.folder_cat_social
            ApplicationInfo.CATEGORY_NEWS -> R.string.folder_cat_news
            ApplicationInfo.CATEGORY_MAPS -> R.string.folder_cat_maps
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> R.string.folder_cat_productivity
            ApplicationInfo.CATEGORY_ACCESSIBILITY -> R.string.folder_cat_accessibility
            else -> return null
        }
        return launcher.getString(res)
    }
}
