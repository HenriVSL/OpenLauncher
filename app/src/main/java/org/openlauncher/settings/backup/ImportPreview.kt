package org.openlauncher.settings.backup

import org.openlauncher.model.ItemType

/** What a portable import would change, shown before applying it. */
object ImportPreview {

    data class SettingsDiff(val changed: List<String>, val added: List<String>, val unchanged: Int) {
        val isEmpty get() = changed.isEmpty() && added.isEmpty()
    }

    fun settingsDiff(current: Map<String, Any?>, incoming: Map<String, Any?>): SettingsDiff {
        val changed = ArrayList<String>()
        val added = ArrayList<String>()
        var same = 0
        for (key in incoming.keys.sorted()) {
            when {
                key !in current -> added += key
                current[key] != incoming[key] -> changed += key
                else -> same++
            }
        }
        return SettingsDiff(changed, added, same)
    }

    data class LayoutDiff(
        val currentCounts: Map<ItemType, Int>,
        val incomingCounts: Map<ItemType, Int>,
        /** Items in the file that cannot be placed (app not installed, no work profile...). */
        val skipped: Int,
        /** App widgets currently on the desktop; a portable import keeps them. */
        val widgetsKept: Int,
        /** Components on the current desktop/dock that the import would remove. */
        val removedComponents: Int,
        /** Components the import adds that are not on the current desktop/dock. */
        val addedComponents: Int,
    )

    fun layoutDiff(current: List<BackupItem>, plan: ImportPlan): LayoutDiff {
        val replaced = current.filter { it.type != ItemType.WIDGET }
        val before = replaced.mapNotNull { it.component }.toSet()
        val after = plan.items.mapNotNull { it.component }.toSet()
        return LayoutDiff(
            currentCounts = replaced.groupingBy { it.type }.eachCount(),
            incomingCounts = plan.items.groupingBy { it.type }.eachCount(),
            skipped = plan.skipped,
            widgetsKept = current.size - replaced.size,
            removedComponents = (before - after).size,
            addedComponents = (after - before).size,
        )
    }
}
