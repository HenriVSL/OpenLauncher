package org.openlauncher.popup

import android.view.View
import org.openlauncher.Launcher
import org.openlauncher.PopupController
import org.openlauncher.Surface
import org.openlauncher.model.AppInfo
import org.openlauncher.model.LayoutItem

/** PLACEHOLDER — the popup/folder agent replaces this. */
class PopupControllerImpl(private val launcher: Launcher) : PopupController {
    override val isShowing = false
    override fun showForItem(item: LayoutItem, anchor: View, surface: Surface) {}
    override fun showForApp(app: AppInfo, anchor: View, surface: Surface) {}
    override fun showForFolder(folder: LayoutItem, anchor: View) {}
    override fun showForWidget(item: LayoutItem, anchor: View) {}
    override fun openEditDialog(item: LayoutItem) {}
    override fun dismiss() {}
}
