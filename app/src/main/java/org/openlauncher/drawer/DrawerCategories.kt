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
     * Returns non-empty categories in enum order; items keep their incoming order.
     */
    fun <T> group(
        items: List<T>,
        keyOf: (T) -> String,
        categoryOf: (T) -> Int,
        overrides: Map<String, DrawerCategory> = emptyMap(),
    ): List<Pair<DrawerCategory, List<T>>> {
        val buckets = DrawerCategory.entries.associateWith { ArrayList<T>() }
        for (item in items) {
            val cat = overrides[keyOf(item)] ?: forAppCategory(categoryOf(item))
            buckets.getValue(cat) += item
        }
        return DrawerCategory.entries.mapNotNull { c -> buckets.getValue(c).takeIf { it.isNotEmpty() }?.let { c to it } }
    }
}
