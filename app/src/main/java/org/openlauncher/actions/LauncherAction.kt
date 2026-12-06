package org.openlauncher.actions

/**
 * Every launcher action that a gesture, the Home button, a per-icon swipe or a Launcher-action
 * shortcut can run. [id] is what gets persisted (see Prefs.GESTURE_*); never change an id.
 *
 * Bound values that are not one of these ids are app or shortcut targets:
 *  - "app:<AppKey.flatten()>" launches that app
 *  - "shortcut:<pkg>/<shortcutId>#<userSerial>" starts a deep shortcut
 *  - "intent:<Intent.toUri(0)>" starts a legacy shortcut intent
 *  - "jump_to_page:<n>" jumps to page n (0-based)
 */
enum class LauncherAction(val id: String) {
    NONE("none"),
    ICON("icon"),
    APP_DRAWER("app_drawer"),
    EXPAND_NOTIFICATIONS("expand_notifications"),
    EXPAND_QUICK_SETTINGS("expand_quick_settings"),
    RECENT_APPS("recent_apps"),
    SCREEN_LOCK("screen_lock"),
    SEARCH_WINDOW("search_window"),
    FEED("feed"),
    TOGGLE_NOTIFICATION_BAR("toggle_notification_bar"),
    TOGGLE_DOCK("toggle_dock"),
    DEFAULT_PAGE("default_page"),
    JUMP_TO_PAGE("jump_to_page"),
    DESKTOP_PREVIEWS("desktop_previews"),
    LAUNCHER_SETTINGS("launcher_settings");

    companion object {
        fun of(id: String?): LauncherAction? = entries.firstOrNull { it.id == id }
    }
}

/** Every bindable home-screen input. Matches the Bindings table in DESIGN.md. */
enum class Gesture {
    HOME_BUTTON, SWIPE_UP, SWIPE_DOWN, SWIPE_LEFT, SWIPE_RIGHT, DOUBLE_TAP,
    DOUBLE_TAP_SWIPE_UP, DOUBLE_TAP_SWIPE_DOWN, TWO_FINGER_SWIPE_UP, TWO_FINGER_SWIPE_DOWN,
    PINCH_IN, PINCH_OUT, ROTATE_CCW, ROTATE_CW,
}
