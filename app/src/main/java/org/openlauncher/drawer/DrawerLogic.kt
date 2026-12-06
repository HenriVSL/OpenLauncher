package org.openlauncher.drawer

import org.openlauncher.data.BarPlacement

/** Small pure decisions for the drawer, kept here so they are unit-tested. */
object DrawerLogic {

    /** Key prefix of shortcut usage entries in UsageStore. */
    const val SHORTCUT_PREFIX = "sc:"

    /**
     * UsageStore key for an app shortcut. Whoever launches a shortcut (popup, search) should call
     * `app.usage.recordLaunch(DrawerLogic.shortcutUsageKey(pkg, id))` so it appears in the
     * drawer's frequent-shortcut chips.
     */
    fun shortcutUsageKey(packageName: String, shortcutId: String) = "$SHORTCUT_PREFIX$packageName/$shortcutId"

    /** Parses "sc:<pkg>/<id>" (the id may itself contain '/'). */
    fun parseShortcutKey(key: String): Pair<String, String>? {
        if (!key.startsWith(SHORTCUT_PREFIX)) return null
        val rest = key.substring(SHORTCUT_PREFIX.length)
        val slash = rest.indexOf('/')
        if (slash <= 0 || slash == rest.length - 1) return null
        return rest.substring(0, slash) to rest.substring(slash + 1)
    }

    /**
     * The frequently-used row: ranked usage keys mapped to visible apps, skipping shortcut keys
     * and apps that are gone or hidden, capped at [limit].
     */
    fun <A> frequentApps(rankedKeys: List<String>, visibleByKey: Map<String, A>, limit: Int): List<A> =
        rankedKeys.asSequence()
            .filterNot { it.startsWith(SHORTCUT_PREFIX) }
            .mapNotNull { visibleByKey[it] }
            .distinct()
            .take(limit.coerceAtLeast(0))
            .toList()

    enum class TabKind { APPS, WORK, GROUP }
    data class TabSpec(val kind: TabKind, val title: String, val groupId: String? = null)

    /** Apps tab, Work tab when there are work apps and the setting is on, then user tab groups. */
    fun tabs(
        hasWorkApps: Boolean,
        workTabEnabled: Boolean,
        userTabs: List<Pair<String, String>>, // id to name
        appsTitle: String,
        workTitle: String,
    ): List<TabSpec> {
        val out = ArrayList<TabSpec>()
        out += TabSpec(TabKind.APPS, appsTitle)
        if (hasWorkApps && workTabEnabled) out += TabSpec(TabKind.WORK, workTitle)
        userTabs.forEach { (id, name) -> out += TabSpec(TabKind.GROUP, name, id) }
        return out
    }

    /** Where the tab bar goes: the setting, except that None still shows tabs at the top when there are several. */
    fun tabBarPlacement(setting: BarPlacement, tabCount: Int): BarPlacement = when {
        setting != BarPlacement.NONE -> setting
        tabCount > 1 -> BarPlacement.TOP
        else -> BarPlacement.NONE
    }

    /** Splits [items] into pages of rows × columns for the Horizontal style. Always at least one page. */
    fun <T> paginate(items: List<T>, rows: Int, columns: Int): List<List<T>> {
        val per = rows.coerceAtLeast(1) * columns.coerceAtLeast(1)
        if (items.isEmpty()) return listOf(emptyList())
        return items.chunked(per)
    }

    /**
     * Whether a finished close-drag should close the drawer: a downward fling, or released past
     * [fraction] of the height without an upward fling.
     */
    fun shouldClose(dragDistance: Float, height: Float, velocityY: Float, flingVelocity: Float, fraction: Float = 0.3f): Boolean = when {
        velocityY > flingVelocity -> true
        velocityY < -flingVelocity -> false
        else -> dragDistance > height * fraction
    }

    /** Rubber-band resistance for pull-to-search: finger distance → visual offset. */
    fun rubberBand(distance: Float, max: Float): Float {
        if (distance <= 0f || max <= 0f) return 0f
        return max * (1f - 1f / (distance / max + 1f))
    }
}
