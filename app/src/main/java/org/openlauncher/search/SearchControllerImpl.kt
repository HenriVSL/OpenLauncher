package org.openlauncher.search

import android.widget.FrameLayout
import org.openlauncher.Launcher
import org.openlauncher.SearchController

/** PLACEHOLDER — the search agent replaces this. */
class SearchControllerImpl(private val launcher: Launcher, private val container: FrameLayout) : SearchController {
    override val isOpen = false
    override fun open(initialQuery: String) {}
    override fun close() {}
    override fun onBackPressed() = false
}
