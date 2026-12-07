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

    private val manifest = mapOf(
        "chess" to ApplicationInfo.CATEGORY_GAME,
        "cards" to ApplicationInfo.CATEGORY_GAME,
        "bank" to ApplicationInfo.CATEGORY_UNDEFINED,
        "notes" to ApplicationInfo.CATEGORY_PRODUCTIVITY,
    )

    private fun groups(m: DrawerCategories.Manual) =
        DrawerCategories.group(manifest.keys.toList(), { it }, { manifest.getValue(it) }, m.overrides, m.excluded).toMap()

    @Test fun selectionMovesCheckedInAndUncheckedOutOfAllCategoryFolders() {
        val start = DrawerCategories.Manual(emptyMap(), emptySet())
        val next = DrawerCategories.applySelection(DrawerCategory.GAMES, manifest, setOf("chess", "bank"), start)
        val g = groups(next)
        assertEquals(listOf("chess", "bank"), g[DrawerCategory.GAMES])
        assertEquals(listOf("notes"), g[DrawerCategory.OTHER])
        assertEquals(setOf("cards"), next.excluded)
        // chess already declares Games: no redundant override.
        assertEquals(mapOf("bank" to DrawerCategory.GAMES), next.overrides)
    }

    @Test fun selectingAnExcludedAppBringsItBack() {
        val start = DrawerCategories.Manual(emptyMap(), setOf("notes"))
        val next = DrawerCategories.applySelection(DrawerCategory.FINANCE, manifest, setOf("notes"), start)
        assertEquals(emptySet<String>(), next.excluded)
        assertEquals(listOf("notes"), groups(next)[DrawerCategory.FINANCE])
    }
}
