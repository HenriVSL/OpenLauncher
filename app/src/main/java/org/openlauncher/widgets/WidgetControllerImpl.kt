package org.openlauncher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.view.View
import org.openlauncher.Launcher
import org.openlauncher.WidgetController
import org.openlauncher.model.LayoutItem

/** PLACEHOLDER — the widgets agent replaces this. */
class WidgetControllerImpl(private val launcher: Launcher) : WidgetController {
    override fun showSheet() {}
    override fun hideSheet() {}
    override val isSheetShowing = false
    override fun createWidgetView(item: LayoutItem): View = View(launcher)
    override fun bindDroppedWidget(info: AppWidgetProviderInfo, placement: LayoutItem, onResult: (LayoutItem?) -> Unit) = onResult(null)
    override fun deleteWidget(item: LayoutItem) {}
}
