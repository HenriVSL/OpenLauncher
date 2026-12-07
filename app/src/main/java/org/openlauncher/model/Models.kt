package org.openlauncher.model

import android.content.ComponentName
import android.os.UserHandle

/**
 * Stable identity of a launchable activity for one user profile.
 * [userSerial] comes from UserManager.getSerialNumberForUser and survives reboots.
 */
data class AppKey(val component: ComponentName, val userSerial: Long) {
    fun flatten(): String = "${component.flattenToString()}#$userSerial"

    companion object {
        fun unflatten(s: String): AppKey? {
            val i = s.lastIndexOf('#')
            if (i <= 0) return null
            val cn = ComponentName.unflattenFromString(s.substring(0, i)) ?: return null
            val serial = s.substring(i + 1).toLongOrNull() ?: return null
            return AppKey(cn, serial)
        }
    }
}

/** A launchable app as listed by LauncherApps. Icons are loaded separately via IconCache. */
data class AppInfo(
    val key: AppKey,
    val label: String,
    val user: UserHandle,
    val isWorkProfile: Boolean,
    /** android:appCategory of the app (ApplicationInfo.CATEGORY_*), or -1 when undeclared. */
    val category: Int,
    val firstInstallTime: Long,
) {
    val packageName: String get() = key.component.packageName
}

/** Container ids for [LayoutItem.container]. Positive values are folder item ids. */
object Container {
    const val DESKTOP = -100L
    const val DOCK = -101L
    const val DRAWER_FOLDER_ROOT = -102L
    /**
     * The feed (widget page). Only WIDGET items; [LayoutItem.cellX] is the order from the top and
     * the height in dp is extras "h" (the width is always the page width).
     */
    const val FEED = -103L
}

enum class ItemType(val id: Int) {
    APP(0),
    /** Pinned deep shortcut (ShortcutManager / LauncherApps.ShortcutInfo). */
    DEEP_SHORTCUT(1),
    FOLDER(2),
    WIDGET(3),
    /** Legacy intent shortcut or launcher-action / activity shortcut. */
    INTENT_SHORTCUT(4),
    /** The built-in movable search bar widget. */
    SEARCH_WIDGET(5);

    companion object {
        fun of(id: Int) = entries.firstOrNull { it.id == id } ?: APP
    }
}

/**
 * One row of the layout database: an icon, folder, widget or shortcut placed on the desktop,
 * in the dock, or inside a folder.
 *
 * Grid coordinates are always whole cells; with subgrid positioning on, [subX]/[subY]
 * (0 or 1) shift the item by half a cell.
 * For DOCK items, [cellX] is the slot index and [screen] the dock page.
 * For items in a folder, [cellX] is the rank (order) inside the folder.
 * For FEED items, [cellX] is the order from the top and extras "h" the height in dp.
 */
data class LayoutItem(
    val id: Long = 0,
    val type: ItemType,
    val container: Long,
    val screen: Int = 0,
    val cellX: Int = 0,
    val cellY: Int = 0,
    val spanX: Int = 1,
    val spanY: Int = 1,
    val subX: Int = 0,
    val subY: Int = 0,
    /** APP: the app key; DEEP_SHORTCUT: the owning app's component. */
    val appKey: AppKey? = null,
    /** Custom title; null = use the app's label. Empty string = hide the label for this item. */
    val title: String? = null,
    /** INTENT_SHORTCUT: Intent.toUri(0). DEEP_SHORTCUT: the shortcut id. */
    val intentUri: String? = null,
    val appWidgetId: Int = -1,
    /** Custom icon reference: "pack:<pkg>/<drawable>", "app:<flattened AppKey>", "file:<name>", or null. */
    val customIcon: String? = null,
    /** Per-item gesture actions (LauncherAction ids), null = none. */
    val swipeUpAction: String? = null,
    val swipeDownAction: String? = null,
    /** FOLDER: tap launches first app, swipe opens folder. */
    val swipeToOpen: Boolean = false,
    /** Free-form JSON for feature-specific data (widget padding flag, colour overrides, ...). */
    val extras: String? = null,
)
