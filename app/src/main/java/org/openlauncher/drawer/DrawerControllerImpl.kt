package org.openlauncher.drawer

import android.widget.FrameLayout
import org.openlauncher.DrawerController
import org.openlauncher.Launcher

/** PLACEHOLDER — the drawer agent replaces this. */
class DrawerControllerImpl(private val launcher: Launcher, private val container: FrameLayout) : DrawerController {
    override val isOpen = false
    override fun open(animate: Boolean) {}
    override fun close(animate: Boolean) {}
    override fun onBackPressed() = false
    override fun reloadSettings() {}
}
