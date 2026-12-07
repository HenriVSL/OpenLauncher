package org.openlauncher.popup

import org.openlauncher.Surface

/** Every action a long-press popup can offer. */
enum class PopupAction {
    REMOVE, UNINSTALL, WIDGETS, APP_INFO, HIDE, EDIT, PLAY_STORE, CLOSE_APP, RELAUNCH, SAVE_APK,
    // Folder icon
    SELECT_APPS, SORT,
    // Widget
    CUSTOM_COLOR, PADDING, RESIZE,
    // Feed widget
    MOVE_UP, MOVE_DOWN, RECONFIGURE,
    // Desktop search bar
    REPLACE, WIDGET_SETTINGS,
}

/** Per-surface toggles from Look & feel → Popup menu. */
data class PopupToggles(
    val uninstall: Boolean = true,
    val playStore: Boolean = false,
    val closeApp: Boolean = false,
    val relaunch: Boolean = false,
    val saveApk: Boolean = false,
    val hide: Boolean = true,
)

/**
 * What a popup shows. With shortcuts the actions are an icon row ([iconRow]) above the shortcut rows;
 * without, they are a plain text list ([textList]). Exactly one of the two is non-empty.
 */
data class PopupSpec(val iconRow: List<PopupAction>, val textList: List<PopupAction>)

/** Decides popup contents; pure so the per-surface rules are unit-tested. */
object PopupMenuModel {

    /** Home-tab toggles apply to desktop, dock and folder windows; Drawer-tab to drawer and search. */
    fun isHomeSurface(surface: Surface) = surface == Surface.DESKTOP || surface == Surface.DOCK || surface == Surface.FOLDER

    /** Popup menu → App shortcuts section toggle for [surface] (folder apps follow Home, search follows Drawer). */
    fun showsShortcuts(surface: Surface, homeShortcuts: Boolean, drawerShortcuts: Boolean): Boolean =
        if (isHomeSurface(surface)) homeShortcuts else drawerShortcuts

    /** Actions that change the desktop layout; Lock layout (Home → Advanced) hides them. */
    private val LAYOUT_EDITS = setOf(PopupAction.REMOVE, PopupAction.RESIZE, PopupAction.REPLACE)

    /** [spec] without Remove / Resize / Replace when the home layout is [locked]. */
    fun applyLock(spec: PopupSpec, locked: Boolean): PopupSpec =
        if (!locked) spec else PopupSpec(spec.iconRow - LAYOUT_EDITS, spec.textList - LAYOUT_EDITS)

    /**
     * Popup for an app (or an app icon in the layout).
     *
     * Remove (layout items only), App info and Edit are always present; Uninstall, Hide, Play Store,
     * Close app, Relaunch and Save APK follow the surface's toggles. Widgets is an icon-row item, so it
     * only appears in the shortcut layout. The toggles are authoritative on every surface (Popup menu
     * settings), so the DESIGN.md desktop row (Remove, Widgets, App info, Edit) is what the Home tab
     * gives with Uninstall/Hide switched off, and the drawer row (Uninstall, Widgets, App info, Hide,
     * Edit) is the Drawer tab's default. [inLayout]: the icon is a layout item (desktop/dock/folder).
     * [isSystemApp]: hides Uninstall.
     */
    fun forApp(
        surface: Surface,
        hasShortcuts: Boolean,
        hasWidgets: Boolean,
        toggles: PopupToggles,
        inLayout: Boolean = isHomeSurface(surface),
        isSystemApp: Boolean = false,
    ): PopupSpec {
        val list = ArrayList<PopupAction>()
        if (inLayout) list += PopupAction.REMOVE
        if (toggles.uninstall && !isSystemApp) list += PopupAction.UNINSTALL
        if (hasShortcuts && hasWidgets) list += PopupAction.WIDGETS
        list += PopupAction.APP_INFO
        if (toggles.hide) list += PopupAction.HIDE
        if (toggles.playStore) list += PopupAction.PLAY_STORE
        if (toggles.closeApp) list += PopupAction.CLOSE_APP
        if (toggles.relaunch) list += PopupAction.RELAUNCH
        if (toggles.saveApk) list += PopupAction.SAVE_APK
        list += PopupAction.EDIT
        return if (hasShortcuts) PopupSpec(list, emptyList()) else PopupSpec(emptyList(), list)
    }

    /** Pinned or legacy shortcut in the layout: Remove, App info (deep shortcuts only), Edit. */
    fun forShortcut(hasApp: Boolean): PopupSpec =
        PopupSpec(emptyList(), listOfNotNull(PopupAction.REMOVE, PopupAction.APP_INFO.takeIf { hasApp }, PopupAction.EDIT))

    fun forFolder(): PopupSpec =
        PopupSpec(emptyList(), listOf(PopupAction.REMOVE, PopupAction.SELECT_APPS, PopupAction.SORT, PopupAction.EDIT))

    fun forWidget(canResize: Boolean): PopupSpec = PopupSpec(
        emptyList(),
        listOfNotNull(PopupAction.CUSTOM_COLOR, PopupAction.APP_INFO, PopupAction.REMOVE, PopupAction.PADDING, PopupAction.RESIZE.takeIf { canResize }),
    )

    /**
     * Widget on the feed page (DESIGN.md → Feed page): Remove, Resize, Move up / Move down (where
     * there is room), Padding, App info and Reconfigure (only when the provider supports it).
     */
    fun forFeedWidget(canMoveUp: Boolean, canMoveDown: Boolean, canReconfigure: Boolean, hasApp: Boolean = true): PopupSpec = PopupSpec(
        emptyList(),
        listOfNotNull(
            PopupAction.REMOVE, PopupAction.RESIZE,
            PopupAction.MOVE_UP.takeIf { canMoveUp }, PopupAction.MOVE_DOWN.takeIf { canMoveDown },
            PopupAction.PADDING, PopupAction.APP_INFO.takeIf { hasApp }, PopupAction.RECONFIGURE.takeIf { canReconfigure },
        ),
    )

    /**
     * Desktop search bar: Replace (swap it for an installed widget) and Widget settings (the bar's
     * style page). The movable search widget ([inLayout]) can also be removed and resized.
     */
    fun forSearchBar(inLayout: Boolean): PopupSpec = PopupSpec(
        emptyList(),
        listOf(PopupAction.REPLACE, PopupAction.WIDGET_SETTINGS) +
            (if (inLayout) listOf(PopupAction.REMOVE, PopupAction.RESIZE) else emptyList()),
    )
}
