package org.openlauncher.drawer

import android.content.pm.ApplicationInfo

/**
 * Default category folders (DESIGN.md → Drawer groups). Order here is display order;
 * [OTHER] holds apps that declare no category and is always last.
 * Names are persisted (overrides), so never rename a constant.
 */
enum class DrawerCategory { ENTERTAINMENT, FINANCE, FOOD, GAMES, SHOPPING, SOCIAL, TRAVEL, OTHER }

/**
 * Deterministic mapping from the `android:appCategory` an app declares to a drawer category.
 * Android has no finance, food or shopping categories, so those folders fill only through manual
 * overrides. No bundled app list and no network lookup.
 */
object DrawerCategories {

    fun forAppCategory(category: Int): DrawerCategory = when (category) {
        ApplicationInfo.CATEGORY_GAME -> DrawerCategory.GAMES
        ApplicationInfo.CATEGORY_AUDIO,
        ApplicationInfo.CATEGORY_VIDEO,
        ApplicationInfo.CATEGORY_IMAGE,
        ApplicationInfo.CATEGORY_NEWS -> DrawerCategory.ENTERTAINMENT
        ApplicationInfo.CATEGORY_SOCIAL -> DrawerCategory.SOCIAL
        ApplicationInfo.CATEGORY_MAPS -> DrawerCategory.TRAVEL
        else -> DrawerCategory.OTHER // undefined, productivity, accessibility
    }

    /**
     * Groups [items] into category folders, honouring per-item [overrides] (keyed by [keyOf]).
     * Items in [excluded] are in no category folder. Returns non-empty categories in enum order;
     * items keep their incoming order.
     */
    fun <T> group(
        items: List<T>,
        keyOf: (T) -> String,
        categoryOf: (T) -> Int,
        overrides: Map<String, DrawerCategory> = emptyMap(),
        excluded: Set<String> = emptySet(),
    ): List<Pair<DrawerCategory, List<T>>> {
        val buckets = DrawerCategory.entries.associateWith { ArrayList<T>() }
        for (item in items) {
            val key = keyOf(item)
            if (key in excluded) continue
            val cat = overrides[key] ?: forAppCategory(categoryOf(item))
            buckets.getValue(cat) += item
        }
        return DrawerCategory.entries.mapNotNull { c -> buckets.getValue(c).takeIf { it.isNotEmpty() }?.let { c to it } }
    }

    /** Manual category state: per-app overrides and apps kept out of every category folder. */
    data class Manual(val overrides: Map<String, DrawerCategory>, val excluded: Set<String>)

    /**
     * Select apps on category folder [category]: [checked] apps move into it (manual override);
     * apps that were in it and are now unchecked leave every category folder (they stay in the
     * drawer list). [manifest] maps every app key to its declared `android:appCategory`.
     */
    fun applySelection(
        category: DrawerCategory,
        manifest: Map<String, Int>,
        checked: Set<String>,
        current: Manual,
    ): Manual {
        val overrides = current.overrides.toMutableMap()
        val excluded = current.excluded.toMutableSet()
        for ((key, declared) in manifest) {
            val was = key !in current.excluded && (current.overrides[key] ?: forAppCategory(declared)) == category
            when {
                key in checked -> {
                    excluded -= key
                    // Keep the state minimal: no override where the manifest already agrees.
                    if (forAppCategory(declared) == category) overrides -= key else overrides[key] = category
                }
                was -> { overrides -= key; excluded += key }
            }
        }
        return Manual(overrides, excluded)
    }
}
