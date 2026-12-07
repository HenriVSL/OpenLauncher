package org.openlauncher.popup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.Surface
import org.openlauncher.popup.PopupAction.APP_INFO
import org.openlauncher.popup.PopupAction.CLOSE_APP
import org.openlauncher.popup.PopupAction.EDIT
import org.openlauncher.popup.PopupAction.HIDE
import org.openlauncher.popup.PopupAction.PLAY_STORE
import org.openlauncher.popup.PopupAction.RELAUNCH
import org.openlauncher.popup.PopupAction.REMOVE
import org.openlauncher.popup.PopupAction.SAVE_APK
import org.openlauncher.popup.PopupAction.UNINSTALL
import org.openlauncher.popup.PopupAction.WIDGETS

class PopupMenuModelTest {
    private val noExtras = PopupToggles(uninstall = false, hide = false)

    @Test
    fun desktopWithShortcutsMatchesDesign() {
        val spec = PopupMenuModel.forApp(Surface.DESKTOP, hasShortcuts = true, hasWidgets = true, toggles = noExtras)
        assertEquals(listOf(REMOVE, WIDGETS, APP_INFO, EDIT), spec.iconRow)
        assertTrue(spec.textList.isEmpty())
    }

    @Test
    fun desktopWithoutShortcutsIsATextList() {
        val spec = PopupMenuModel.forApp(Surface.DESKTOP, hasShortcuts = false, hasWidgets = true, toggles = noExtras)
        assertEquals(listOf(REMOVE, APP_INFO, EDIT), spec.textList)
        assertTrue(spec.iconRow.isEmpty())
    }

    @Test
    fun drawerDefaultsMatchDesign() {
        val spec = PopupMenuModel.forApp(Surface.DRAWER, hasShortcuts = true, hasWidgets = true, toggles = PopupToggles())
        assertEquals(listOf(UNINSTALL, WIDGETS, APP_INFO, HIDE, EDIT), spec.iconRow)
    }

    @Test
    fun drawerWithoutShortcutsHasNoRemove() {
        val spec = PopupMenuModel.forApp(Surface.SEARCH, hasShortcuts = false, hasWidgets = false, toggles = PopupToggles(uninstall = false))
        assertEquals(listOf(APP_INFO, HIDE, EDIT), spec.textList)
    }

    @Test
    fun widgetsOnlyWhenTheAppHasWidgets() {
        val spec = PopupMenuModel.forApp(Surface.DOCK, hasShortcuts = true, hasWidgets = false, toggles = noExtras)
        assertFalse(WIDGETS in spec.iconRow)
    }

    @Test
    fun allExtrasInStableOrderWithEditLast() {
        val all = PopupToggles(true, true, true, true, true, true)
        val spec = PopupMenuModel.forApp(Surface.DESKTOP, hasShortcuts = false, hasWidgets = false, toggles = all)
        assertEquals(listOf(REMOVE, UNINSTALL, APP_INFO, HIDE, PLAY_STORE, CLOSE_APP, RELAUNCH, SAVE_APK, EDIT), spec.textList)
    }

    @Test
    fun systemAppsCannotBeUninstalled() {
        val spec = PopupMenuModel.forApp(Surface.DRAWER, hasShortcuts = false, hasWidgets = false, toggles = PopupToggles(), isSystemApp = true)
        assertFalse(UNINSTALL in spec.textList)
    }

    @Test
    fun folderSurfaceUsesHomeRulesAndHasRemove() {
        assertTrue(PopupMenuModel.isHomeSurface(Surface.FOLDER))
        assertFalse(PopupMenuModel.isHomeSurface(Surface.DRAWER))
        val spec = PopupMenuModel.forApp(Surface.FOLDER, hasShortcuts = false, hasWidgets = false, toggles = noExtras)
        assertEquals(listOf(REMOVE, APP_INFO, EDIT), spec.textList)
    }

    @Test
    fun folderAndWidgetPopups() {
        assertEquals(listOf(REMOVE, PopupAction.SELECT_APPS, PopupAction.SORT, EDIT), PopupMenuModel.forFolder().textList)
        assertEquals(
            listOf(PopupAction.CUSTOM_COLOR, APP_INFO, REMOVE, PopupAction.PADDING, PopupAction.RESIZE),
            PopupMenuModel.forWidget(canResize = true).textList,
        )
        assertEquals(listOf(REMOVE, EDIT), PopupMenuModel.forShortcut(hasApp = false).textList)
    }

    @Test
    fun feedWidgetPopup() {
        assertEquals(
            listOf(REMOVE, PopupAction.RESIZE, PopupAction.MOVE_DOWN, PopupAction.PADDING, APP_INFO),
            PopupMenuModel.forFeedWidget(canMoveUp = false, canMoveDown = true, canReconfigure = false).textList,
        )
        assertEquals(
            listOf(REMOVE, PopupAction.RESIZE, PopupAction.MOVE_UP, PopupAction.MOVE_DOWN, PopupAction.PADDING, APP_INFO, PopupAction.RECONFIGURE),
            PopupMenuModel.forFeedWidget(canMoveUp = true, canMoveDown = true, canReconfigure = true).textList,
        )
        assertEquals(
            listOf(PopupAction.MOVE_UP, PopupAction.PADDING),
            PopupMenuModel.applyLock(PopupMenuModel.forFeedWidget(true, false, false, hasApp = false), locked = true).textList,
        )
    }

    @Test
    fun searchBarPopupOffersReplaceAndSettings() {
        assertEquals(listOf(PopupAction.REPLACE, PopupAction.WIDGET_SETTINGS), PopupMenuModel.forSearchBar(inLayout = false).textList)
        assertEquals(
            listOf(PopupAction.REPLACE, PopupAction.WIDGET_SETTINGS, PopupAction.REMOVE, PopupAction.RESIZE),
            PopupMenuModel.forSearchBar(inLayout = true).textList,
        )
        assertTrue(PopupMenuModel.forSearchBar(inLayout = true).iconRow.isEmpty())
    }


    @Test
    fun apkNameIsSanitized() {
        assertEquals("My_App-1.0.apk", AppSystemActions.sanitize("My App-1.0.apk"))
        assertEquals("a_b_c.apk", AppSystemActions.sanitize("a/b:c.apk"))
    }

    @Test
    fun shortcutToggleFollowsHomeForFoldersAndDrawerForSearch() {
        for (s in listOf(Surface.DESKTOP, Surface.DOCK, Surface.FOLDER)) {
            assertTrue(PopupMenuModel.showsShortcuts(s, homeShortcuts = true, drawerShortcuts = false))
            assertFalse(PopupMenuModel.showsShortcuts(s, homeShortcuts = false, drawerShortcuts = true))
        }
        for (s in listOf(Surface.DRAWER, Surface.SEARCH)) {
            assertTrue(PopupMenuModel.showsShortcuts(s, homeShortcuts = false, drawerShortcuts = true))
            assertFalse(PopupMenuModel.showsShortcuts(s, homeShortcuts = true, drawerShortcuts = false))
        }
    }

    @Test
    fun lockedLayoutDropsRemoveResizeAndReplace() {
        val app = PopupMenuModel.forApp(Surface.DESKTOP, hasShortcuts = true, hasWidgets = true, toggles = noExtras)
        assertEquals(listOf(WIDGETS, APP_INFO, EDIT), PopupMenuModel.applyLock(app, locked = true).iconRow)
        assertEquals(app, PopupMenuModel.applyLock(app, locked = false))
        val widget = PopupMenuModel.applyLock(PopupMenuModel.forWidget(canResize = true), locked = true)
        assertEquals(listOf(PopupAction.CUSTOM_COLOR, APP_INFO, PopupAction.PADDING), widget.textList)
        val bar = PopupMenuModel.applyLock(PopupMenuModel.forSearchBar(inLayout = true), locked = true)
        assertEquals(listOf(PopupAction.WIDGET_SETTINGS), bar.textList)
        assertEquals(listOf(EDIT), PopupMenuModel.applyLock(PopupMenuModel.forShortcut(hasApp = false), locked = true).textList)
    }
}
