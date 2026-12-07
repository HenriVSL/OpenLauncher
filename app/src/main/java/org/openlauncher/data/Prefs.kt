package org.openlauncher.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Typed preference keys. Every default here comes from DESIGN.md; change a default there first.
 *
 * All settings live in one SharedPreferences file ([Prefs.FILE]) so backup/export can dump it whole.
 * Feature packages that need extra keys declare them in their own `<Area>ExtraPrefs.kt` object
 * using the same [Pref] types, with a key prefix matching the area.
 */
sealed class Pref<T>(val key: String, val default: T) {
    abstract fun get(sp: SharedPreferences): T
    abstract fun put(ed: SharedPreferences.Editor, value: T)
}

class BoolPref(key: String, default: Boolean) : Pref<Boolean>(key, default) {
    override fun get(sp: SharedPreferences) = sp.getBoolean(key, default)
    override fun put(ed: SharedPreferences.Editor, value: Boolean) { ed.putBoolean(key, value) }
}

class IntPref(key: String, default: Int) : Pref<Int>(key, default) {
    override fun get(sp: SharedPreferences) = sp.getInt(key, default)
    override fun put(ed: SharedPreferences.Editor, value: Int) { ed.putInt(key, value) }
}

class StringPref(key: String, default: String) : Pref<String>(key, default) {
    override fun get(sp: SharedPreferences): String = sp.getString(key, default) ?: default
    override fun put(ed: SharedPreferences.Editor, value: String) { ed.putString(key, value) }
}

/** Stored as the enum constant's name; unknown stored values fall back to the default. */
class EnumPref<E : Enum<E>>(key: String, default: E, private val values: Array<E>) : Pref<E>(key, default) {
    override fun get(sp: SharedPreferences): E {
        val name = sp.getString(key, null) ?: return default
        return values.firstOrNull { it.name == name } ?: default
    }
    override fun put(ed: SharedPreferences.Editor, value: E) { ed.putString(key, value.name) }
}

inline fun <reified E : Enum<E>> enumPref(key: String, default: E) = EnumPref(key, default, enumValues<E>())

// ---- Option enums (names are persisted; never rename a constant, only add) ----

enum class SearchBarPlacement { NONE, WIDGET, DOCK_ABOVE, DOCK_BELOW, PERSISTENT }
enum class PageIndicatorStyle { NONE, CIRCLE, DOT, LINE }
enum class WallpaperScrolling { ON, OFF, REVERSE }
enum class PageTransition { NONE, SIMPLE, CUBE, CARD_STACK, TABLET, REVOLVING_DOOR, FLIP, FLIP_VERTICAL, IN_AND_OUT, ACCORDION, GLASS, WIPE, ZOOM_FADE, THROW }
/** Padding steps for desktop/dock padding dialogs. AUTO lets the layout pick. */
enum class PaddingStep { NONE, SMALL, MEDIUM, LARGE, XLARGE, AUTO }
enum class DrawerStyle { VERTICAL, LIST, HORIZONTAL }
enum class DrawerTransition { ZOOM, SLIDE_UP, FADE }
enum class BarPlacement { NONE, TOP, BOTTOM }
enum class SearchMode { WINDOW, IMMERSIVE }
enum class WebSuggestions { NONE, DUCKDUCKGO, GOOGLE }
enum class FolderMode { WINDOW, IMMERSIVE }
enum class ScrollDirection { HORIZONTAL, VERTICAL }
enum class FolderIconLayout { GRID, RADIAL, FAN, LINE, STACK }
/** Persisted by name; append new shapes at the end (settings_icon_shape_entries follows this order). */
enum class IconShape { ROUND, ROUNDED_SQUARE, SQUIRCLE, FLOWER, CUSTOM, PLATFORM, ADAPTIVE, TEARDROP, HEXAGON, PEBBLE, CYLINDER, SQUARE }
enum class AppAnimation { SYSTEM, ADAPTIVE_ICON, CIRCLE, REVEAL, SLIDE_UP, ZOOM, BLINK, SLIDE_LEFT }
enum class TriState { AUTO, ON, OFF }
enum class PaletteSource { SYSTEM, WALLPAPER, CUSTOM }
enum class ThemeMode { FOLLOW_SYSTEM, LIGHT, DARK, AUTO, SCHEDULE }
enum class BadgeStyle { DYNAMIC, DOTS, NUMERIC }
enum class BadgeSize { LARGE, MEDIUM, SMALL }
enum class SearchBarRightIcon { VOICE, PLAY_STORE, GOOGLE_APP, APP_DRAWER, DATE, NONE }

object Prefs {
    const val FILE = "openlauncher_settings"

    fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ---- Home screen: grid and layout ----
    val HOME_ICON_SIZE = IntPref("home_icon_size", 125)            // percent
    val HOME_LABELS = BoolPref("home_labels", true)
    val HOME_ROWS = IntPref("home_rows", 6)
    val HOME_COLUMNS = IntPref("home_columns", 5)
    val HOME_SUBGRID = BoolPref("home_subgrid", true)
    val HOME_PADDING_H = enumPref("home_padding_h", PaddingStep.NONE)
    val HOME_PADDING_V = enumPref("home_padding_v", PaddingStep.NONE)
    val HOME_SEARCH_PLACEMENT = enumPref("home_search_placement", SearchBarPlacement.DOCK_BELOW)
    val HOME_WIDGET_RADIUS = IntPref("home_widget_radius_dp", 16)
    val HOME_PAGE_INDICATOR = enumPref("home_page_indicator", PageIndicatorStyle.LINE)
    // pages and scrolling
    val HOME_WALLPAPER_SCROLL = enumPref("home_wallpaper_scroll", WallpaperScrolling.ON)
    val HOME_TRANSITION = enumPref("home_transition", PageTransition.SIMPLE)
    val HOME_INFINITE_SCROLL = BoolPref("home_infinite_scroll", false)
    val HOME_DEFAULT_PAGE = IntPref("home_default_page", 0)
    val HOME_PAGE_COUNT = IntPref("home_page_count", 1)
    // new apps
    val HOME_ADD_NEW_APPS = BoolPref("home_add_new_apps", false)
    // advanced
    val HOME_LOCK_LAYOUT = BoolPref("home_lock_layout", false)
    val HOME_SHOW_SHADOW = BoolPref("home_show_shadow", true)
    val HOME_WIDGET_OVERLAP = BoolPref("home_widget_overlap", false)
    val HOME_OVERLAP_PLACING = BoolPref("home_overlap_placing", false)
    val HOME_WALLPAPER_ZOOM = BoolPref("home_wallpaper_zoom", true)

    // ---- Dock ----
    val DOCK_ENABLED = BoolPref("dock_enabled", true)
    val DOCK_ICON_SIZE = IntPref("dock_icon_size", -1)             // -1 = match desktop
    val DOCK_LABELS = BoolPref("dock_labels", false)
    val DOCK_PADDING_H = enumPref("dock_padding_h", PaddingStep.AUTO)
    val DOCK_PADDING_V = enumPref("dock_padding_v", PaddingStep.MEDIUM)
    val DOCK_BACKGROUND = BoolPref("dock_background", false)
    val DOCK_BG_COLOR = IntPref("dock_bg_color", 0x66000000)
    val DOCK_BG_RADIUS_TL = IntPref("dock_bg_radius_tl", 24)
    val DOCK_BG_RADIUS_TR = IntPref("dock_bg_radius_tr", 24)
    val DOCK_BG_RADIUS_BL = IntPref("dock_bg_radius_bl", 24)
    val DOCK_BG_RADIUS_BR = IntPref("dock_bg_radius_br", 24)
    val DOCK_BG_PADDING_PCT = IntPref("dock_bg_padding_pct", 0)
    val DOCK_BG_BEHIND_NAV = BoolPref("dock_bg_behind_nav", false)
    val DOCK_ICONS = IntPref("dock_icons", 5)
    val DOCK_PAGES = IntPref("dock_pages", 1)
    val DOCK_INFINITE_SCROLL = BoolPref("dock_infinite_scroll", false)
    val DOCK_OVERLAY = BoolPref("dock_overlay", false)
    val DOCK_AUTO_CLOSE = BoolPref("dock_auto_close", false)
    val DOCK_REMEMBER_POSITION = BoolPref("dock_remember_position", false)

    // ---- App drawer ----
    val DRAWER_ICON_SIZE = IntPref("drawer_icon_size", 125)        // -1 = match desktop
    val DRAWER_LABELS = BoolPref("drawer_labels", true)
    val DRAWER_ROWS = IntPref("drawer_rows", 6)
    val DRAWER_COLUMNS = IntPref("drawer_columns", 5)
    val DRAWER_STYLE = enumPref("drawer_style", DrawerStyle.VERTICAL)
    val DRAWER_TRANSITION = enumPref("drawer_transition", DrawerTransition.SLIDE_UP)
    val DRAWER_SEARCH_PLACEMENT = enumPref("drawer_search_placement", BarPlacement.TOP)
    val DRAWER_TAB_PLACEMENT = enumPref("drawer_tab_placement", BarPlacement.NONE)
    val DRAWER_FREQUENT_APPS = BoolPref("drawer_frequent_apps", true)
    val DRAWER_FREQUENT_SHORTCUTS = BoolPref("drawer_frequent_shortcuts", true)
    val DRAWER_FOLDERS_FIRST = BoolPref("drawer_folders_first", false)
    val DRAWER_WORK_TAB = BoolPref("drawer_work_tab", true)
    val DRAWER_PULL_TO_SEARCH = BoolPref("drawer_pull_to_search", false)
    val DRAWER_SHOW_KEYBOARD = BoolPref("drawer_show_keyboard", true)
    val DRAWER_FAST_SCROLLBAR = BoolPref("drawer_fast_scrollbar", true)
    val DRAWER_AUTO_CLOSE = BoolPref("drawer_auto_close", false)
    val DRAWER_REMEMBER_POSITION = BoolPref("drawer_remember_position", false)
    /** Hidden apps: set of [org.openlauncher.model.AppKey.flatten] strings. */
    const val DRAWER_HIDDEN_APPS_KEY = "drawer_hidden_apps"

    // ---- Search ----
    val SEARCH_MODE = enumPref("search_mode", SearchMode.IMMERSIVE)
    val SEARCH_APPS_ONE_ROW = BoolPref("search_apps_one_row", false)
    val SEARCH_MICRORESULTS = BoolPref("search_microresults", true)
    val SEARCH_FOLDERS = BoolPref("search_folders", true)
    val SEARCH_CONTACTS = BoolPref("search_contacts", true)
    val SEARCH_CONTACT_CARD = BoolPref("search_contact_card", true)
    val SEARCH_WEB_SUGGESTIONS = enumPref("search_web_suggestions", WebSuggestions.GOOGLE)
    /** Ordered, comma-separated provider ids; see search package for the built-in id list. */
    val SEARCH_PROVIDERS = StringPref("search_providers", "google,play_store,wikipedia,google_maps,spotify,youtube")
    val SEARCH_RECENT_SHORTCUTS = BoolPref("search_recent_shortcuts", false)
    val SEARCH_PRIVATE_KEYBOARD = BoolPref("search_private_keyboard", true)
    val SEARCHBAR_RADIUS = IntPref("searchbar_radius_dp", 22)
    val SEARCHBAR_RIGHT_ICON = enumPref("searchbar_right_icon", SearchBarRightIcon.VOICE)

    // ---- Folders ----
    val FOLDER_ICON_SIZE = IntPref("folder_icon_size", -1)         // -1 = match desktop
    val FOLDER_LABELS = BoolPref("folder_labels", true)
    val FOLDER_MODE = enumPref("folder_mode", FolderMode.WINDOW)
    val FOLDER_SHADOW = BoolPref("folder_shadow", true)
    val FOLDER_RADIUS = IntPref("folder_radius_dp", 24)
    val FOLDER_SHOW_NAME = BoolPref("folder_show_name", true)
    val FOLDER_GRID_ROWS = IntPref("folder_grid_rows", 0)          // 0 = auto
    val FOLDER_GRID_COLUMNS = IntPref("folder_grid_columns", 0)    // 0 = auto
    val FOLDER_SCROLL = enumPref("folder_scroll", ScrollDirection.HORIZONTAL)
    val FOLDER_ICON_LAYOUT = enumPref("folder_icon_layout", FolderIconLayout.GRID)
    val FOLDER_ICON_SHAPE = enumPref("folder_icon_shape", IconShape.ADAPTIVE)
    val FOLDER_CLIP = BoolPref("folder_clip", false)
    val FOLDER_OUTLINE = BoolPref("folder_outline", false)
    val FOLDER_MATCH_WINDOW = BoolPref("folder_match_window", false)

    // ---- Look & feel / icon style ----
    val ICON_PACK = StringPref("icon_pack", "")                    // "" = system
    val ICON_SHAPE = enumPref("icon_shape", IconShape.ROUND)
    val ICON_RESHAPE_LEGACY = BoolPref("icon_reshape_legacy", true)
    val ICON_ADAPTIVE_ANIM = BoolPref("icon_adaptive_anim", true)
    val ICON_SHADOW = BoolPref("icon_shadow", true)
    val ICON_LEGACY_71 = BoolPref("icon_legacy_71", false)
    val LF_ALLOW_ROTATION = BoolPref("lf_allow_rotation", false)
    /** Set by Reset to default / restore when the layout ended up empty; home then lays out defaults. */
    val HOME_NEEDS_DEFAULT_LAYOUT = BoolPref("home_needs_default_layout", false)
    val LF_APP_ANIMATION = enumPref("lf_app_animation", AppAnimation.SYSTEM)
    val LF_DROP_TARGETS = BoolPref("lf_drop_targets", false)
    val LF_UNDO_BAR = BoolPref("lf_undo_bar", true)
    val LF_DISABLE_ANIMATIONS = BoolPref("lf_disable_animations", false)
    val LF_SHOW_STATUS_BAR = BoolPref("lf_show_status_bar", true)
    val LF_TRANSPARENT_STATUS = BoolPref("lf_transparent_status", true)
    val LF_TRANSPARENT_NAV = BoolPref("lf_transparent_nav", true)
    val LF_DARK_ICONS = enumPref("lf_dark_icons", TriState.AUTO)

    // ---- Popup menu (per surface) ----
    val POPUP_HOME_UNINSTALL = BoolPref("popup_home_uninstall", true)
    val POPUP_HOME_PLAY_STORE = BoolPref("popup_home_play_store", false)
    val POPUP_HOME_CLOSE_APP = BoolPref("popup_home_close_app", false)
    val POPUP_HOME_RELAUNCH = BoolPref("popup_home_relaunch", false)
    val POPUP_HOME_SAVE_APK = BoolPref("popup_home_save_apk", false)
    val POPUP_HOME_HIDE = BoolPref("popup_home_hide", true)
    val POPUP_DRAWER_UNINSTALL = BoolPref("popup_drawer_uninstall", true)
    val POPUP_DRAWER_PLAY_STORE = BoolPref("popup_drawer_play_store", false)
    val POPUP_DRAWER_CLOSE_APP = BoolPref("popup_drawer_close_app", false)
    val POPUP_DRAWER_RELAUNCH = BoolPref("popup_drawer_relaunch", false)
    val POPUP_DRAWER_SAVE_APK = BoolPref("popup_drawer_save_apk", false)
    val POPUP_DRAWER_HIDE = BoolPref("popup_drawer_hide", true)
    val POPUP_CARD_BACKGROUND = BoolPref("popup_card_background", true)
    val POPUP_GROUP_SHORTCUTS = BoolPref("popup_group_shortcuts", false)
    val POPUP_RADIUS = IntPref("popup_radius_dp", 8)

    // ---- Style tab ----
    val STYLE_PALETTE = enumPref("style_palette", PaletteSource.SYSTEM)
    val STYLE_SEED_COLOR = IntPref("style_seed_color", 0xFF3F6FD8.toInt())
    val STYLE_MODE = enumPref("style_mode", ThemeMode.FOLLOW_SYSTEM)
    val DRAWER_TRANSPARENCY = IntPref("style_drawer_transparency", 0)     // percent
    val FOLDER_TRANSPARENCY = IntPref("style_folder_transparency", 0)
    val FEED_TRANSPARENCY = IntPref("style_feed_transparency", 50)

    // ---- Gestures: values are LauncherAction ids (see actions.LauncherAction) ----
    val GESTURE_HOME = StringPref("gesture_home", "search_window")
    val GESTURE_HOME_MAIN_PAGE_ONLY = BoolPref("gesture_home_main_page_only", true)
    val GESTURE_SWIPE_UP = StringPref("gesture_swipe_up", "app_drawer")
    val GESTURE_SWIPE_DOWN = StringPref("gesture_swipe_down", "expand_notifications")
    val GESTURE_SWIPE_DOWN_HAPTIC = BoolPref("gesture_swipe_down_haptic", true)
    val GESTURE_SWIPE_LEFT = StringPref("gesture_swipe_left", "none")
    val GESTURE_SWIPE_RIGHT = StringPref("gesture_swipe_right", "none")
    val GESTURE_DOUBLE_TAP = StringPref("gesture_double_tap", "none")
    val GESTURE_DOUBLE_TAP_SWIPE_UP = StringPref("gesture_double_tap_swipe_up", "none")
    val GESTURE_DOUBLE_TAP_SWIPE_DOWN = StringPref("gesture_double_tap_swipe_down", "none")
    val GESTURE_TWO_FINGER_UP = StringPref("gesture_two_finger_up", "launcher_settings")
    val GESTURE_TWO_FINGER_DOWN = StringPref("gesture_two_finger_down", "search_window")
    val GESTURE_PINCH_IN = StringPref("gesture_pinch_in", "desktop_previews")
    val GESTURE_PINCH_OUT = StringPref("gesture_pinch_out", "recent_apps")
    val GESTURE_ROTATE_CCW = StringPref("gesture_rotate_ccw", "none")
    val GESTURE_ROTATE_CW = StringPref("gesture_rotate_cw", "none")

    // ---- Feed ----
    val FEED_ENABLED = BoolPref("feed_enabled", true)
    /** Feed → Search bar at the top of the widget page. */
    val FEED_SEARCH_BAR = BoolPref("feed_search_bar", true)
    /** Feed → Widget spacing (dp between widgets). */
    val FEED_WIDGET_SPACING = IntPref("feed_widget_spacing_dp", 12)
    val FEED_SHOW_KEYBOARD = BoolPref("feed_show_keyboard", false)
    val FEED_EDGE_SWIPE = BoolPref("feed_edge_swipe", false)

    // ---- Badges ----
    val BADGES_ENABLED = BoolPref("badges_enabled", false)
    val BADGES_STYLE = enumPref("badges_style", BadgeStyle.DOTS)
    val BADGES_SIZE = enumPref("badges_size", BadgeSize.MEDIUM)
    val BADGES_IN_POPUP = BoolPref("badges_in_popup", true)
}

/** Convenience accessors bound to a SharedPreferences instance. */
operator fun <T> SharedPreferences.get(pref: Pref<T>): T = pref.get(this)

fun <T> SharedPreferences.set(pref: Pref<T>, value: T) {
    val ed = edit()
    pref.put(ed, value)
    ed.apply()
}
