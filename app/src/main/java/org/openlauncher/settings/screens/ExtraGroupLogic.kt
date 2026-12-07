package org.openlauncher.settings.screens

import org.openlauncher.drawer.DrawerCategory
import org.openlauncher.drawer.DrawerGroup

/** Pure rules behind the drawer group manager (Settings → App drawer → Groups). */
object ExtraGroupLogic {

    /**
     * New id order after moving [id] by [delta] places among groups of its own kind (tabs and
     * folders share one stored list but are reordered separately). Unchanged at the ends.
     */
    fun moveWithinKind(groups: List<DrawerGroup>, id: String, delta: Int): List<String> {
        val g = groups.firstOrNull { it.id == id } ?: return groups.map { it.id }
        val sameKind = groups.filter { it.kind == g.kind }
        val from = sameKind.indexOf(g)
        val to = (from + delta).coerceIn(0, sameKind.size - 1)
        if (from == to) return groups.map { it.id }
        val reordered = sameKind.toMutableList().apply { add(to, removeAt(from)) }
        // Put the reordered kind back into the slots that kind occupied.
        val next = reordered.iterator()
        return groups.map { x -> if (x.kind == g.kind) next.next().id else x.id }
    }

    /**
     * The manual category override after the user checks or unchecks an app in category [cat]'s
     * checklist. [manifest] is the category from the app's manifest. Null = no override.
     * Unchecking an app whose manifest puts it in [cat] moves it to Other; Other itself can't be
     * left that way (returns [current] unchanged).
     */
    fun overrideAfterToggle(manifest: DrawerCategory, current: DrawerCategory?, cat: DrawerCategory, checked: Boolean): DrawerCategory? =
        if (checked) {
            if (manifest == cat) null else cat
        } else {
            val effective = current ?: manifest
            when {
                effective != cat -> current
                manifest == cat -> if (cat == DrawerCategory.OTHER) current else DrawerCategory.OTHER
                else -> null
            }
        }

    /** A name for a new group that doesn't clash with existing ones: "Tab", "Tab 2", … */
    fun uniqueName(base: String, existing: Collection<String>): String {
        if (existing.none { it.equals(base, ignoreCase = true) }) return base
        var n = 2
        while (existing.any { it.equals("$base $n", ignoreCase = true) }) n++
        return "$base $n"
    }
}
