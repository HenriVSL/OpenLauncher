package org.openlauncher.drawer

import android.content.SharedPreferences
import org.openlauncher.data.BarPlacement
import org.openlauncher.data.BoolPref
import org.openlauncher.data.DrawerStyle
import org.openlauncher.data.DrawerTransition
import org.openlauncher.data.Prefs
import org.openlauncher.data.get

/** Drawer settings that are not in the shared Prefs object. */
object DrawerExtraPrefs {
    /** Show the default category folders (Entertainment, Games, ...) in the drawer (DESIGN.md: on). */
    val DRAWER_CATEGORY_FOLDERS = BoolPref("drawer_category_folders", true)
}

/** Snapshot of every setting the drawer reads; compared on reloadSettings() to skip no-op rebuilds. */
data class DrawerConfig(
    val style: DrawerStyle,
    val columns: Int,
    val rows: Int,
    val iconPercent: Int,
    val labels: Boolean,
    val transition: DrawerTransition,
    val searchPlacement: BarPlacement,
    val tabPlacement: BarPlacement,
    val frequentApps: Boolean,
    val frequentShortcuts: Boolean,
    val foldersFirst: Boolean,
    val workTab: Boolean,
    val pullToSearch: Boolean,
    val showKeyboard: Boolean,
    val fastScrollbar: Boolean,
    val autoClose: Boolean,
    val rememberPosition: Boolean,
    val transparency: Int,
    val privateKeyboard: Boolean,
    val disableAnimations: Boolean,
    val categoryFolders: Boolean,
) {
    companion object {
        fun read(sp: SharedPreferences): DrawerConfig {
            val size = sp[Prefs.DRAWER_ICON_SIZE].let { if (it < 0) sp[Prefs.HOME_ICON_SIZE] else it }
            return DrawerConfig(
                style = sp[Prefs.DRAWER_STYLE],
                columns = sp[Prefs.DRAWER_COLUMNS].coerceIn(1, 12),
                rows = sp[Prefs.DRAWER_ROWS].coerceIn(1, 15),
                iconPercent = size.coerceIn(30, 250),
                labels = sp[Prefs.DRAWER_LABELS],
                transition = sp[Prefs.DRAWER_TRANSITION],
                searchPlacement = sp[Prefs.DRAWER_SEARCH_PLACEMENT],
                tabPlacement = sp[Prefs.DRAWER_TAB_PLACEMENT],
                frequentApps = sp[Prefs.DRAWER_FREQUENT_APPS],
                frequentShortcuts = sp[Prefs.DRAWER_FREQUENT_SHORTCUTS],
                foldersFirst = sp[Prefs.DRAWER_FOLDERS_FIRST],
                workTab = sp[Prefs.DRAWER_WORK_TAB],
                pullToSearch = sp[Prefs.DRAWER_PULL_TO_SEARCH],
                showKeyboard = sp[Prefs.DRAWER_SHOW_KEYBOARD],
                fastScrollbar = sp[Prefs.DRAWER_FAST_SCROLLBAR],
                autoClose = sp[Prefs.DRAWER_AUTO_CLOSE],
                rememberPosition = sp[Prefs.DRAWER_REMEMBER_POSITION],
                transparency = sp[Prefs.DRAWER_TRANSPARENCY].coerceIn(0, 100),
                privateKeyboard = sp[Prefs.SEARCH_PRIVATE_KEYBOARD],
                disableAnimations = sp[Prefs.LF_DISABLE_ANIMATIONS],
                categoryFolders = sp[DrawerExtraPrefs.DRAWER_CATEGORY_FOLDERS],
            )
        }
    }
}
