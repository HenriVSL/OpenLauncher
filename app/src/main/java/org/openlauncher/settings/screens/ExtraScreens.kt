package org.openlauncher.settings.screens

import android.content.Context
import org.openlauncher.R
import org.openlauncher.drawer.DrawerGroup
import org.openlauncher.drawer.DrawerGroupStore

/**
 * Settings screens added by the Quick start area. Registered in SettingsScreens next to
 * SettingsTabScreens.all (`+ ExtraScreens.all`).
 */
object ExtraScreens {
    /** App drawer → Groups: tabs, drawer folders and category folders. */
    const val DRAWER_GROUPS = "drawer_groups"

    val all: List<Screen> = listOf(
        Screen(DRAWER_GROUPS, R.string.extra_groups_title, fragment = { ExtraDrawerGroupsFragment() }),
    )

    /** Summary for the Groups row: "2 tabs · 1 folder". */
    fun groupsSummary(ctx: Context): CharSequence {
        val groups = DrawerGroupStore.get(ctx).groups.value
        val tabs = groups.count { it.kind == DrawerGroup.Kind.TAB }
        val folders = groups.count { it.kind == DrawerGroup.Kind.FOLDER }
        if (tabs == 0 && folders == 0) return ctx.getString(R.string.extra_groups_summary_none)
        val r = ctx.resources
        return r.getQuantityString(R.plurals.extra_groups_tab_count, tabs, tabs) + " · " +
            r.getQuantityString(R.plurals.extra_groups_folder_count, folders, folders)
    }
}
