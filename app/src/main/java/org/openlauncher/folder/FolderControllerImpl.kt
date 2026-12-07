package org.openlauncher.folder

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.openlauncher.FolderController
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/**
 * Folder windows, folder icons and folder lifecycle. Also keeps the layout tidy: a desktop/dock
 * folder left with one item turns back into that item in the same cell, an empty one disappears.
 * That runs reactively on every layout change, so it covers removals from any source (popup
 * Remove, drag out, Select apps, uninstall cleanup).
 */
class FolderControllerImpl(private val launcher: Launcher) : FolderController {

    private var window: FolderWindow? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private val recheck = Runnable { tidy(launcher.app.layout.items.value) }

    override val isOpen: Boolean get() = window != null

    init {
        scope.launch { launcher.app.layout.items.collect { tidy(it) } }
        launcher.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) scope.cancel()
        })
    }

    override fun open(folder: LayoutItem, anchor: View) {
        openSource(LayoutFolderSource(launcher, folder.id), anchor)
    }

    /**
     * Opens a folder window for any [FolderSource] (drawer folders use this), so Back, Home and
     * the system-bar tint treat it like any other open folder.
     */
    fun openSource(source: FolderSource, anchor: View?): FolderWindow {
        window?.close(animate = false)
        launcher.popup.dismiss()
        lateinit var w: FolderWindow
        w = FolderWindow(launcher, source, anchor) { if (window === w) window = null }
        window = w
        w.show()
        return w
    }

    override fun close(animate: Boolean) {
        window?.close(animate)
    }

    override fun createFolderIcon(folder: LayoutItem): View = FolderIcons.createIconView(launcher, folder)

    override fun createFolder(target: LayoutItem, dropped: LayoutItem): LayoutItem {
        val layout = launcher.app.layout
        if (target.type == ItemType.FOLDER) {
            FolderActions.addToFolder(launcher, target.id, dropped)
            return layout.get(target.id) ?: target
        }
        val folder = layout.add(
            LayoutItem(
                type = ItemType.FOLDER,
                container = target.container,
                screen = target.screen,
                cellX = target.cellX,
                cellY = target.cellY,
                subX = target.subX,
                subY = target.subY,
                title = FolderActions.defaultTitle(launcher, target, dropped),
            ),
        )
        fun inFolder(item: LayoutItem, rank: Int) =
            item.copy(container = folder.id, screen = 0, cellX = rank, cellY = 0, spanX = 1, spanY = 1, subX = 0, subY = 0)
        val movedTarget = inFolder(target, 0)
        val movedDropped = inFolder(dropped, 1)
        if (dropped.id == 0L || layout.get(dropped.id) == null) {
            layout.update(movedTarget)
            layout.add(movedDropped)
        } else {
            layout.updateAll(listOf(movedTarget, movedDropped))
        }
        return folder
    }

    /** Converts single-item folders back to plain icons and drops empty ones. */
    private fun tidy(items: List<LayoutItem>) {
        // A drag can briefly take an item out of a folder and put it back; decide after the drop.
        if (launcher.drag.isDragging) {
            handler.removeCallbacks(recheck)
            handler.postDelayed(recheck, 500)
            return
        }
        val folders = items.filter { it.type == ItemType.FOLDER && (it.container == Container.DESKTOP || it.container == Container.DOCK) }
        if (folders.isEmpty()) return
        val byContainer = items.groupBy { it.container }
        val layout = launcher.app.layout
        for (folder in folders) {
            val contents = byContainer[folder.id].orEmpty()
            when (contents.size) {
                0 -> layout.remove(folder.id)
                1 -> {
                    val only = contents[0]
                    layout.update(
                        only.copy(
                            container = folder.container, screen = folder.screen,
                            cellX = folder.cellX, cellY = folder.cellY, subX = folder.subX, subY = folder.subY,
                            spanX = 1, spanY = 1,
                        ),
                    )
                    layout.remove(folder.id)
                }
            }
        }
    }
}
