package org.openlauncher.drawer

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerCategoriesTest {

    @Test fun manifestCategoryMapping() {
        assertEquals(DrawerCategory.GAMES, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_GAME))
        assertEquals(DrawerCategory.ENTERTAINMENT, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_AUDIO))
        assertEquals(DrawerCategory.ENTERTAINMENT, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_VIDEO))
        assertEquals(DrawerCategory.ENTERTAINMENT, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_IMAGE))
        assertEquals(DrawerCategory.ENTERTAINMENT, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_NEWS))
        assertEquals(DrawerCategory.SOCIAL, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_SOCIAL))
        assertEquals(DrawerCategory.TRAVEL, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_MAPS))
        assertEquals(DrawerCategory.OTHER, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_PRODUCTIVITY))
        assertEquals(DrawerCategory.OTHER, DrawerCategories.forAppCategory(ApplicationInfo.CATEGORY_UNDEFINED))
        assertEquals(DrawerCategory.OTHER, DrawerCategories.forAppCategory(12345))
    }

    private data class A(val key: String, val cat: Int)

    @Test fun groupsInEnumOrderSkippingEmptyWithOverrides() {
        val apps = listOf(
            A("chess", ApplicationInfo.CATEGORY_GAME),
            A("bank", ApplicationInfo.CATEGORY_UNDEFINED),
            A("tube", ApplicationInfo.CATEGORY_VIDEO),
            A("notes", ApplicationInfo.CATEGORY_PRODUCTIVITY),
        )
        val out = DrawerCategories.group(apps, { it.key }, { it.cat }, mapOf("bank" to DrawerCategory.FINANCE))
        assertEquals(
            listOf(DrawerCategory.ENTERTAINMENT, DrawerCategory.FINANCE, DrawerCategory.GAMES, DrawerCategory.OTHER),
            out.map { it.first },
        )
        assertEquals(listOf("notes"), out.last().second.map { it.key })
    }
}
