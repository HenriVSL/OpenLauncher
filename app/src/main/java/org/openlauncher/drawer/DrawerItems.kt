package org.openlauncher.drawer

import org.openlauncher.model.AppInfo

/**
 * A drawer-only folder (user group or category folder) resolved to its visible apps.
 * [category] is set for category folders (id "cat:NAME"); [icon] is a custom icon reference.
 */
data class DrawerFolder(
    val id: String,
    val name: String,
    val apps: List<AppInfo>,
    val category: DrawerCategory? = null,
    val icon: String? = null,
)

/** One row/cell of the drawer list. */
sealed class DrawerItem {
    data class Chips(val chips: List<ShortcutChip>) : DrawerItem()
    data class Frequent(val apps: List<AppInfo>) : DrawerItem()
    data object Divider : DrawerItem()
    /** Feed cards with "App drawer" among their surfaces (one shared CardsHost view). */
    data object Cards : DrawerItem()
    data class App(val app: AppInfo) : DrawerItem()
    data class Folder(val folder: DrawerFolder) : DrawerItem()
    /** "Search everywhere for …" at the end of filtered results (also the no-results state). */
    data class SearchEverywhere(val query: String, val noResults: Boolean) : DrawerItem()

    /** Grid cells take one span; everything else spans the full row. */
    val isCell: Boolean get() = this is App || this is Folder
}
