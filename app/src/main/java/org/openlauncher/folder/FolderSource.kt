package org.openlauncher.folder

import android.view.View
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.model.LayoutItem
import org.openlauncher.notifications.BadgeBinder
import org.openlauncher.popup.LongPressDrag
import org.openlauncher.ui.IconView

/** What an open folder window shows: its name and contents. Compared to skip redundant rebinds. */
data class FolderSnapshot(val name: String?, val entries: List<Any>)

/**
 * Where a [FolderWindow] gets its name and contents and where its edits go. Desktop and dock
 * folders live in the layout database ([LayoutFolderSource]); drawer folders come from the
 * drawer's groups and categories (the drawer package implements this). The window itself owns
 * the look: mode, colours, radius, shadow, grid, scrolling, icon size and labels.
 */
interface FolderSource {
    /** Current state for the first layout; null when the folder no longer exists. */
    fun current(): FolderSnapshot?

    /** Later states; null or no entries closes the window. */
    val updates: Flow<FolderSnapshot?>

    /** Layers blurred behind an Immersive window on API 31+. */
    fun backdrop(): List<View>

    /** Name field edits; null when the field was cleared. */
    fun rename(name: String?)

    /** ⋮ → Select apps. */
    fun selectApps()

    /** ⋮ → Sort. */
    fun sort()

    /**
     * Binds one entry into a cell the window has already styled (surface colours, icon size,
     * label visibility). Sets icon, label, badge and the touch handling; [window] closes the folder.
     */
    fun bindCell(cell: IconView, entry: Any, window: FolderWindow)
}

/** A desktop or dock folder: contents are layout items whose container is the folder. */
class LayoutFolderSource(private val launcher: Launcher, private val folderId: Long) : FolderSource {
    private val app = launcher.app

    override fun current(): FolderSnapshot? {
        val folder = app.layout.get(folderId) ?: return null
        return FolderSnapshot(folder.title, app.layout.folderContents(folderId).sortedBy { it.cellX })
    }

    override val updates: Flow<FolderSnapshot?> = app.layout.items
        .map { list ->
            list.firstOrNull { it.id == folderId }?.let { f ->
                FolderSnapshot(f.title, list.filter { it.container == folderId }.sortedBy { it.cellX })
            }
        }
        .distinctUntilChanged()

    override fun backdrop(): List<View> = listOf(launcher.homeLayer)

    override fun rename(name: String?) {
        val folder = app.layout.get(folderId) ?: return
        if (name != folder.title && !(name == null && folder.title == "")) app.layout.update(folder.copy(title = name))
    }

    override fun selectApps() = FolderActions.selectApps(launcher, folderId)

    override fun sort() = FolderActions.sortAlphabetically(launcher, folderId)

    override fun bindCell(cell: IconView, entry: Any, window: FolderWindow) {
        val item = entry as LayoutItem
        cell.showLabel = cell.showLabel && item.title != ""
        cell.bind(app.icons.getForItem(item), FolderActions.labelOf(launcher, item))
        cell.tag = item
        BadgeBinder.bind(cell, item)
        cell.setOnTouchListener(LongPressDrag(
            onClick = { view ->
                FolderActions.launchItem(launcher, item, view)
                window.close(animate = false)
            },
            onLongPress = { view -> launcher.popup.showForItem(item, view, Surface.FOLDER) },
            onDragStart = { view, x, y ->
                launcher.popup.dismiss()
                launcher.drag.startDrag(DragPayload.Existing(item), view, x, y, Surface.FOLDER)
                window.close(animate = false)
            },
        ))
    }
}
