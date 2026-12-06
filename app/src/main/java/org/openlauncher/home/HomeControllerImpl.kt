package org.openlauncher.home

import android.view.View
import android.widget.FrameLayout
import org.openlauncher.DragController
import org.openlauncher.DragPayload
import org.openlauncher.HomeController
import org.openlauncher.Launcher
import org.openlauncher.Surface
import org.openlauncher.model.LayoutItem

/** PLACEHOLDER — the home agent replaces this with the real workspace, dock and drag layer. */
class HomeControllerImpl(private val launcher: Launcher, private val container: FrameLayout) : HomeController, DragController {
    fun start() {}
    override val currentPage = 0
    override val pageCount = 1
    override fun isOnDefaultPage() = true
    override fun goToDefaultPage(animate: Boolean) {}
    override fun jumpToPage(page: Int) {}
    override fun enterEditMode() {}
    override fun exitEditMode() {}
    override val isInEditMode = false
    override fun toggleDock() {}
    override fun reloadSettings() {}
    override fun onBackPressed() = false
    override fun viewFor(itemId: Long): View? = null
    override fun startResize(itemId: Long) {}
    override fun findPlacement(spanX: Int, spanY: Int): LayoutItem? = null
    override fun startDrag(payload: DragPayload, view: View, touchX: Float, touchY: Float, source: Surface) {}
    override val isDragging = false
}
