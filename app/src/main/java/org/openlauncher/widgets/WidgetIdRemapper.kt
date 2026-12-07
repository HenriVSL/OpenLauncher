package org.openlauncher.widgets

import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/** Pure part of widget-ID remapping after a device restore. */
object WidgetIdRemapper {
    /** Returns copies of the WIDGET items whose id is in [oldToNew], with the new id applied. */
    fun remap(items: List<LayoutItem>, oldToNew: Map<Int, Int>): List<LayoutItem> =
        items.mapNotNull { item ->
            if (item.type != ItemType.WIDGET) return@mapNotNull null
            val newId = oldToNew[item.appWidgetId] ?: return@mapNotNull null
            if (newId == item.appWidgetId) null else item.copy(appWidgetId = newId)
        }

    /**
     * Splits restored WIDGET items into those whose id can stay ([isBoundHere]: allocated by our
     * host on this device and bound to the item's provider; each id claimed once) and those that
     * need a fresh id. Non-widget items are ignored.
     */
    fun planRebind(items: List<LayoutItem>, isBoundHere: (LayoutItem) -> Boolean): Pair<List<LayoutItem>, List<LayoutItem>> {
        val keep = ArrayList<LayoutItem>()
        val rebind = ArrayList<LayoutItem>()
        val claimed = HashSet<Int>()
        for (item in items) {
            if (item.type != ItemType.WIDGET) continue
            if (item.appWidgetId >= 0 && item.appWidgetId !in claimed && isBoundHere(item)) {
                claimed += item.appWidgetId
                keep += item
            } else {
                rebind += item
            }
        }
        return keep to rebind
    }

    /** Widget ids the [previous] layout held that [next] no longer uses (to release after a restore). */
    fun releasedIds(previous: List<LayoutItem>, next: List<LayoutItem>): Set<Int> {
        val used = next.filter { it.type == ItemType.WIDGET }.map { it.appWidgetId }.toSet()
        return previous.filter { it.type == ItemType.WIDGET && it.appWidgetId >= 0 && it.appWidgetId !in used }
            .map { it.appWidgetId }.toSet()
    }

    /** Pairs the parallel old/new id arrays of ACTION_APPWIDGET_HOST_RESTORED. */
    fun pairs(oldIds: IntArray?, newIds: IntArray?): Map<Int, Int> {
        if (oldIds == null || newIds == null) return emptyMap()
        val n = minOf(oldIds.size, newIds.size)
        return (0 until n).associate { oldIds[it] to newIds[it] }
    }
}
