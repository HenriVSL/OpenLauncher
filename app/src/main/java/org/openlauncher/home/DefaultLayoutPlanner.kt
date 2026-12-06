package org.openlauncher.home

/**
 * Plans the first-run layout. Pure and generic over the app identity type [T] so it can be unit
 * tested; [DefaultLayoutLoader] resolves the candidates from intents and writes the result.
 *
 * Dock: one app per role in order (phone, messages, browser, camera, extra), skipping roles that
 * could not be resolved and duplicates; empty slots are filled from [allApps] in order.
 * First page: the resolved page candidates, filled into the bottom row(s) left to right.
 */
object DefaultLayoutPlanner {

    data class Cell(val x: Int, val y: Int)

    data class Plan<T>(val dock: List<T>, val page: List<Pair<T, Cell>>)

    fun <T> plan(
        dockCandidates: List<T?>,
        pageCandidates: List<T?>,
        allApps: List<T>,
        dockSlots: Int,
        columns: Int,
        rows: Int,
        maxPageApps: Int = columns,
    ): Plan<T> {
        val used = LinkedHashSet<T>()
        val dock = ArrayList<T>()
        for (c in dockCandidates) {
            if (dock.size >= dockSlots) break
            if (c != null && used.add(c)) dock += c
        }
        for (a in allApps) {
            if (dock.size >= dockSlots) break
            if (used.add(a)) dock += a
        }
        val pageApps = ArrayList<T>()
        for (c in pageCandidates) {
            if (pageApps.size >= maxPageApps || pageApps.size >= columns * rows) break
            if (c != null && used.add(c)) pageApps += c
        }
        val page = pageApps.mapIndexed { i, app ->
            val row = rows - 1 - i / columns
            app to Cell(i % columns, row)
        }
        return Plan(dock, page)
    }
}
