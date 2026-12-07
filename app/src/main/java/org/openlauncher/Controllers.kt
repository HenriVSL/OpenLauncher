package org.openlauncher

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.ShortcutInfo
import android.view.View
import org.openlauncher.model.AppInfo
import org.openlauncher.model.LayoutItem

/**
 * Contracts between feature packages. [Launcher] owns one implementation of each and wires them
 * together; feature code talks to other features only through these interfaces (via `launcher.x`),
 * never by reaching into another package's views.
 */

/** Which surface a popup / drag started from; popups and drop rules differ per surface. */
enum class Surface { DESKTOP, DOCK, DRAWER, FOLDER, SEARCH }

/** What is being dragged. */
sealed class DragPayload {
    /** An app from the drawer, search or a folder window (not yet on the desktop). */
    data class App(val app: AppInfo) : DragPayload()
    /** A pinned-shortcut drag from a popup's drag handle. */
    data class Shortcut(val shortcut: ShortcutInfo) : DragPayload()
    /** An item already in the layout (desktop, dock or folder) being moved. */
    data class Existing(val item: LayoutItem) : DragPayload()
    /** A widget preview from the widget sheet. */
    data class Widget(val info: AppWidgetProviderInfo, val spanX: Int, val spanY: Int) : DragPayload()
    /** A built-in OpenLauncher item from the widget sheet (search bar widget, launcher action...). */
    data class BuiltIn(val kind: String, val spanX: Int, val spanY: Int) : DragPayload()
}

/** Implemented by the home package. Owns the drag layer and every drop target on the home screen. */
interface DragController {
    /**
     * Starts a drag of [payload] with [view] as the visual. [touchX]/[touchY] are raw screen
     * coordinates of the finger. The caller closes its own surface (drawer, popup, folder) right
     * after this call; home then shows the desktop, tracks the finger and handles the drop.
     * Implementations must keep receiving the in-flight touch stream (via [Launcher]'s
     * dispatchTouchEvent hook) even though the gesture began in another view.
     */
    fun startDrag(payload: DragPayload, view: View, touchX: Float, touchY: Float, source: Surface)
    val isDragging: Boolean
}

/** Desktop, dock, page indicator, desktop search bar, edit mode. */
interface HomeController {
    val currentPage: Int
    val pageCount: Int
    fun isOnDefaultPage(): Boolean
    fun goToDefaultPage(animate: Boolean = true)
    fun jumpToPage(page: Int)
    fun enterEditMode()
    fun exitEditMode()
    val isInEditMode: Boolean
    fun toggleDock()
    /** Toggle notification bar action: flips the home status bar from its configured visibility. */
    fun toggleStatusBar()
    /** Re-reads settings and rebuilds layout (called after settings change). */
    fun reloadSettings()
    /** Returns true if it consumed Back (e.g. leaving edit mode). */
    fun onBackPressed(): Boolean
    /** The live view showing a layout item, for popup anchoring and folder open animations. */
    fun viewFor(itemId: Long): View?
    /** Shows the resize frame for a placed widget (from the widget popup's Resize item). */
    fun startResize(itemId: Long)
    /**
     * Finds the first free cell area of [spanX]×[spanY] on the desktop (current page first, then
     * later pages, adding a page when full) and returns a placement LayoutItem template, or null
     * when the layout is locked. Used by Pin-item requests and auto-add of new apps.
     */
    fun findPlacement(spanX: Int, spanY: Int): LayoutItem?
    /**
     * Zero-height view at the top of whatever covers the bottom of home (dock, search bar, page
     * indicator, or the widget sheet in edit mode). Undo bars anchor to it so they never cover them.
     */
    val undoAnchor: View? get() = null
    /**
     * Wallpaper zoom driven by a surface that tracks a gesture or animation (the drawer while it
     * opens and closes): 0 = none, 1 = fully zoomed out. No-op when Wallpaper zoom effects is off.
     */
    fun setWallpaperZoom(progress: Float) {}
}

interface DrawerController {
    val isOpen: Boolean
    fun open(animate: Boolean = true)
    fun close(animate: Boolean = true)
    fun onBackPressed(): Boolean
    fun reloadSettings()
}

interface SearchController {
    val isOpen: Boolean
    fun open(initialQuery: String = "")
    fun close()
    fun onBackPressed(): Boolean
}

/** Long-press popups (app shortcuts, actions, notifications) and the Edit shortcut dialog. */
interface PopupController {
    val isShowing: Boolean
    /** Popup for an item on the desktop, dock or in a folder. */
    fun showForItem(item: LayoutItem, anchor: View, surface: Surface)
    /** Popup for an app in the drawer or search results. */
    fun showForApp(app: AppInfo, anchor: View, surface: Surface)
    /** Popup for a folder icon (Remove, Select apps, Sort, Edit). */
    fun showForFolder(folder: LayoutItem, anchor: View)
    /** Popup for a placed widget (Custom color, App info, Remove, Padding, Resize). */
    fun showForWidget(item: LayoutItem, anchor: View)
    /**
     * Popup for the desktop search bar (Replace, Widget settings). [item] is the movable search
     * widget, or null for the bar laid out by home in the dock / pinned position.
     */
    fun showForSearchBar(item: LayoutItem?, anchor: View)
    fun openEditDialog(item: LayoutItem)
    fun dismiss()
}

/** Folder windows and folder icon rendering. */
interface FolderController {
    val isOpen: Boolean
    fun open(folder: LayoutItem, anchor: View)
    fun close(animate: Boolean = true)
    /** Creates the icon view for a folder item on the desktop or dock; home lays it out. */
    fun createFolderIcon(folder: LayoutItem): View
    /** Creates a folder at [target]'s position containing [target] and [dropped]. */
    fun createFolder(target: LayoutItem, dropped: LayoutItem): LayoutItem
}

/** AppWidgetHost, widget sheet and widget views. */
interface WidgetController {
    /** Shows the widget sheet at the bottom of edit mode. */
    fun showSheet()
    fun hideSheet()
    val isSheetShowing: Boolean
    /** Creates the hosted view for a WIDGET or SEARCH_WIDGET layout item. */
    fun createWidgetView(item: LayoutItem): View
    /**
     * Allocates/binds a widget id for a dropped provider, running the bind-permission and
     * configure flows; [onResult] gets the stored item, or null when the user cancelled.
     */
    fun bindDroppedWidget(info: AppWidgetProviderInfo, placement: LayoutItem, onResult: (LayoutItem?) -> Unit)
    /**
     * Like [bindDroppedWidget] for an item outside the grid (the feed): [template]'s container,
     * order (cellX) and extras are kept, and the provider is told [widthDp]×[heightDp].
     */
    fun bindWidget(info: AppWidgetProviderInfo, template: LayoutItem, widthDp: Int, heightDp: Int, onResult: (LayoutItem?) -> Unit)
    /** The widget picker (searchable, grouped by app, tap to choose) used by the feed's Add widget. */
    fun showPicker(onPick: (AppWidgetProviderInfo) -> Unit)
    /** Whether the widget's provider can be reconfigured after placing (Android 9+ RECONFIGURABLE). */
    fun canReconfigure(item: LayoutItem): Boolean
    /** Opens the provider's configuration activity for a placed widget; cancelling keeps the widget. */
    fun reconfigure(item: LayoutItem)
    fun deleteWidget(item: LayoutItem)
    /**
     * Creates and stores the item for a [DragPayload.BuiltIn] drop at [placement] (search bar,
     * launcher action, activity, apps-or-folder, legacy create-shortcut). Shortcut kinds open a
     * picker first; [onResult] gets the stored item, or null when cancelled.
     */
    fun createBuiltInItem(kind: String, placement: LayoutItem, onResult: (LayoutItem?) -> Unit)
    /**
     * Opens an INTENT_SHORTCUT item: an internal `openlauncher://action/...` URI runs its action
     * (folder:<id> opens the folder), anything else is started as an Intent.toUri(0) intent.
     */
    fun openIntentShortcut(item: LayoutItem, source: View?): Boolean
    /** Widget popup → Custom color. */
    fun showCustomColorSheet(item: LayoutItem)
    /** Widget popup → Padding: turns the widget's built-in padding on or off. */
    fun setWidgetPadding(item: LayoutItem, enabled: Boolean)
    fun isPaddingEnabled(item: LayoutItem): Boolean
    /**
     * Search bar → Replace: picks an installed widget ("Tap to select a widget") and puts it in
     * place of the search bar. [searchItem] is the search widget item, or null for home's own bar
     * (search bar placement then becomes None and the widget goes on the desktop).
     */
    fun replaceSearchBar(searchItem: LayoutItem?)
}

/** Runs actions bound to gestures, the Home button and per-icon swipes. */
interface ActionController {
    /** Runs the binding stored for [gesture]; returns false when bound to None. */
    fun onGesture(gesture: org.openlauncher.actions.Gesture, source: View? = null): Boolean
    /** Runs a stored action value (a LauncherAction id or an app/shortcut/intent target). */
    fun run(value: String, source: View? = null): Boolean
}
