package org.openlauncher.settings

import org.openlauncher.data.IntPref
import org.openlauncher.data.Prefs
import org.openlauncher.data.SearchBarRightIcon
import org.openlauncher.data.enumPref
import org.openlauncher.data.BoolPref

/**
 * Settings exposed by the settings app that DESIGN.md lists but Prefs.kt does not (yet) hold.
 * Integrators: feature code reads these exactly like Prefs (`app.prefs[SettingsExtraPrefs.X]`).
 *
 * Colour values are ARGB ints; [SYSTEM_COLOR] (0) means "use the system palette (Material You)".
 * Transparency is a separate 0–100 % pref per surface.
 */
object SettingsExtraPrefs {
    /** Colour pref value meaning "follow the system / dynamic palette". */
    const val SYSTEM_COLOR = 0

    // ---- Style: per-surface colours (key pattern style_<surface>_{surface,text,accent}_color) ----
    fun surfaceColor(s: StyleSurface) = IntPref("style_${s.key}_surface_color", SYSTEM_COLOR)
    fun textColor(s: StyleSurface) = IntPref("style_${s.key}_text_color", SYSTEM_COLOR)
    fun accentColor(s: StyleSurface) = IntPref("style_${s.key}_accent_color", SYSTEM_COLOR)
    /** Transparency %; drawer, folders and feed reuse the keys already in Prefs. */
    fun transparency(s: StyleSurface): IntPref = when (s) {
        StyleSurface.DRAWER -> Prefs.DRAWER_TRANSPARENCY
        StyleSurface.FOLDER -> Prefs.FOLDER_TRANSPARENCY
        StyleSurface.FEED -> Prefs.FEED_TRANSPARENCY
        else -> IntPref("style_${s.key}_transparency", 0)
    }

    /** Style → Mode → Schedule: dark between start and end, minutes after midnight. */
    val STYLE_SCHEDULE_DARK_START = IntPref("style_schedule_dark_start", 19 * 60)
    val STYLE_SCHEDULE_DARK_END = IntPref("style_schedule_dark_end", 7 * 60)

    // ---- Search bars (Desktop bar uses Prefs.SEARCHBAR_RADIUS / SEARCHBAR_RIGHT_ICON) ----
    val SEARCHBAR_DRAWER_RADIUS = IntPref("settings_searchbar_drawer_radius_dp", 22)
    val SEARCHBAR_FEED_RADIUS = IntPref("settings_searchbar_feed_radius_dp", 22)
    val SEARCHBAR_DRAWER_RIGHT_ICON = enumPref("settings_searchbar_drawer_right_icon", SearchBarRightIcon.VOICE)
    val SEARCHBAR_FEED_RIGHT_ICON = enumPref("settings_searchbar_feed_right_icon", SearchBarRightIcon.VOICE)
    val SEARCHBAR_DESKTOP_LOGO = enumPref("settings_searchbar_desktop_logo", SearchBarLogo.COLOR)
    val SEARCHBAR_DRAWER_LOGO = enumPref("settings_searchbar_drawer_logo", SearchBarLogo.COLOR)
    val SEARCHBAR_FEED_LOGO = enumPref("settings_searchbar_feed_logo", SearchBarLogo.COLOR)
    val SEARCHBAR_DESKTOP_INTERFACE = enumPref("settings_searchbar_desktop_interface", SearchInterface.OPENLAUNCHER)
    val SEARCHBAR_DRAWER_INTERFACE = enumPref("settings_searchbar_drawer_interface", SearchInterface.OPENLAUNCHER)
    val SEARCHBAR_FEED_INTERFACE = enumPref("settings_searchbar_feed_interface", SearchInterface.OPENLAUNCHER)

    // ---- Popup menu: show the app-shortcuts section ----
    val POPUP_HOME_SHORTCUTS = BoolPref("settings_popup_home_shortcuts", true)
    val POPUP_DRAWER_SHORTCUTS = BoolPref("settings_popup_drawer_shortcuts", true)
    /** Drawer tab's Notifications section; the Home tab uses Prefs.BADGES_IN_POPUP. */
    val POPUP_DRAWER_NOTIFICATIONS = BoolPref("settings_popup_drawer_notifications", true)

    // ---- Feed page ----
    val FEED_TRANSITION = enumPref("settings_feed_transition", FeedTransition.PAGE)
    val FEED_THEME = enumPref("settings_feed_theme", FeedTheme.FOLLOW_LAUNCHER)
}

/** Surfaces with their own Style colour page. [key] is persisted; never change it. */
enum class StyleSurface(val key: String) {
    SETTINGS("settings"),
    HOME("home"),
    DRAWER("drawer"),
    FOLDER("folder"),
    POPUP("popup"),
    FEED("feed"),
    SEARCHBAR_DESKTOP("searchbar_desktop"),
    SEARCHBAR_DRAWER("searchbar_drawer"),
    SEARCHBAR_FEED("searchbar_feed"),
}

// Option enums: names are persisted; only add constants.
enum class SearchBarLogo { COLOR, MONOCHROME, NONE }
enum class SearchInterface { OPENLAUNCHER, GOOGLE_APP }
enum class FeedTransition { PAGE, FADE, SLIDE }
enum class FeedTheme { FOLLOW_LAUNCHER, LIGHT, DARK }
