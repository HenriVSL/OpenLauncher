package org.openlauncher.folder

import android.view.View
import org.openlauncher.FolderController
import org.openlauncher.Launcher
import org.openlauncher.model.LayoutItem

/** PLACEHOLDER — the popup/folder agent replaces this. */
class FolderControllerImpl(private val launcher: Launcher) : FolderController {
    override val isOpen = false
    override fun open(folder: LayoutItem, anchor: View) {}
    override fun close(animate: Boolean) {}
    override fun createFolderIcon(folder: LayoutItem): View = View(launcher)
    override fun createFolder(target: LayoutItem, dropped: LayoutItem): LayoutItem = target
}
