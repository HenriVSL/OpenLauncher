package org.openlauncher.settings.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openlauncher.drawer.DrawerCategory
import org.openlauncher.drawer.DrawerGroup
import org.openlauncher.drawer.DrawerGroup.Kind.FOLDER
import org.openlauncher.drawer.DrawerGroup.Kind.TAB

class ExtraGroupLogicTest {

    private val groups = listOf(
        DrawerGroup("t1", "Work", TAB, emptyList()),
        DrawerGroup("f1", "Tools", FOLDER, emptyList()),
        DrawerGroup("t2", "Games", TAB, emptyList()),
        DrawerGroup("f2", "Media", FOLDER, emptyList()),
        DrawerGroup("t3", "Kids", TAB, emptyList()),
    )

    @Test fun movesWithinKindKeepingOtherKindInPlace() {
        assertEquals(listOf("t2", "f1", "t1", "f2", "t3"), ExtraGroupLogic.moveWithinKind(groups, "t2", -1))
        assertEquals(listOf("t1", "f1", "t3", "f2", "t2"), ExtraGroupLogic.moveWithinKind(groups, "t2", 1))
        assertEquals(listOf("t1", "f2", "t2", "f1", "t3"), ExtraGroupLogic.moveWithinKind(groups, "f1", 1))
    }

    @Test fun moveAtTheEndsIsANoOp() {
        val ids = groups.map { it.id }
        assertEquals(ids, ExtraGroupLogic.moveWithinKind(groups, "t1", -1))
        assertEquals(ids, ExtraGroupLogic.moveWithinKind(groups, "f2", 1))
        assertEquals(ids, ExtraGroupLogic.moveWithinKind(groups, "missing", 1))
    }

    @Test fun checkingSetsOverrideOnlyWhenNeeded() {
        assertEquals(DrawerCategory.GAMES, ExtraGroupLogic.overrideAfterToggle(DrawerCategory.OTHER, null, DrawerCategory.GAMES, true))
        assertNull(ExtraGroupLogic.overrideAfterToggle(DrawerCategory.GAMES, DrawerCategory.SOCIAL, DrawerCategory.GAMES, true))
    }

    @Test fun uncheckingFallsBackOrMovesToOther() {
        // Manual override removed → back to the manifest category.
        assertNull(ExtraGroupLogic.overrideAfterToggle(DrawerCategory.OTHER, DrawerCategory.FINANCE, DrawerCategory.FINANCE, false))
        // Manifest says Games → unchecking Games moves it to Other.
        assertEquals(DrawerCategory.OTHER, ExtraGroupLogic.overrideAfterToggle(DrawerCategory.GAMES, null, DrawerCategory.GAMES, false))
        // Not in this category at all → unchanged.
        assertEquals(DrawerCategory.SOCIAL, ExtraGroupLogic.overrideAfterToggle(DrawerCategory.GAMES, DrawerCategory.SOCIAL, DrawerCategory.TRAVEL, false))
        // Other has nowhere else to go.
        assertNull(ExtraGroupLogic.overrideAfterToggle(DrawerCategory.OTHER, null, DrawerCategory.OTHER, false))
    }

    @Test fun uniqueNames() {
        assertEquals("Tab", ExtraGroupLogic.uniqueName("Tab", listOf("Work")))
        assertEquals("Tab 3", ExtraGroupLogic.uniqueName("Tab", listOf("tab", "Tab 2")))
    }
}
