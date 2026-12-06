package org.openlauncher.actions

import org.openlauncher.data.Prefs
import org.openlauncher.data.StringPref

/**
 * Parsed form of a stored action value (gesture binding, per-icon swipe, launcher-action shortcut).
 * See [LauncherAction] for the string formats. Pure Kotlin so the formats are unit-tested.
 */
sealed class ActionValue {
    data object None : ActionValue()
    data class Builtin(val action: LauncherAction) : ActionValue()
    data class JumpToPage(val page: Int) : ActionValue()
    /** [appKey] is an AppKey.flatten() string ("<component>#<userSerial>"). */
    data class App(val appKey: String) : ActionValue()
    data class Shortcut(val packageName: String, val shortcutId: String, val userSerial: Long) : ActionValue()
    /** [uri] is Intent.toUri(0) of a legacy shortcut. */
    data class IntentUri(val uri: String) : ActionValue()
    data class Unknown(val raw: String) : ActionValue()

    fun format(): String = when (this) {
        None -> LauncherAction.NONE.id
        is Builtin -> action.id
        is JumpToPage -> jumpToPage(page)
        is App -> app(appKey)
        is Shortcut -> shortcut(packageName, shortcutId, userSerial)
        is IntentUri -> intent(uri)
        is Unknown -> raw
    }

    companion object {
        const val APP_PREFIX = "app:"
        const val SHORTCUT_PREFIX = "shortcut:"
        const val INTENT_PREFIX = "intent:"
        const val JUMP_PREFIX = "jump_to_page:"

        fun app(flattenedKey: String) = APP_PREFIX + flattenedKey
        fun shortcut(packageName: String, id: String, userSerial: Long) = "$SHORTCUT_PREFIX$packageName/$id#$userSerial"
        fun intent(uri: String) = INTENT_PREFIX + uri
        fun jumpToPage(page: Int) = JUMP_PREFIX + page

        fun parse(value: String?): ActionValue {
            if (value.isNullOrBlank()) return None
            when {
                value.startsWith(APP_PREFIX) -> {
                    val key = value.substring(APP_PREFIX.length)
                    val hash = key.lastIndexOf('#')
                    val slash = key.indexOf('/')
                    return if (slash > 0 && hash > slash + 1 && key.substring(hash + 1).toLongOrNull() != null) App(key)
                    else Unknown(value)
                }
                value.startsWith(SHORTCUT_PREFIX) -> {
                    // Package names never contain '/' or '#'; the shortcut id may contain either.
                    val rest = value.substring(SHORTCUT_PREFIX.length)
                    val slash = rest.indexOf('/')
                    val hash = rest.lastIndexOf('#')
                    if (slash <= 0 || hash <= slash + 1) return Unknown(value)
                    val serial = rest.substring(hash + 1).toLongOrNull() ?: return Unknown(value)
                    return Shortcut(rest.substring(0, slash), rest.substring(slash + 1, hash), serial)
                }
                value.startsWith(INTENT_PREFIX) -> {
                    val uri = value.substring(INTENT_PREFIX.length)
                    return if (uri.isEmpty()) Unknown(value) else IntentUri(uri)
                }
                value.startsWith(JUMP_PREFIX) -> {
                    val n = value.substring(JUMP_PREFIX.length).toIntOrNull()
                    return if (n != null && n >= 0) JumpToPage(n) else Unknown(value)
                }
            }
            val action = LauncherAction.of(value) ?: return Unknown(value)
            return when (action) {
                LauncherAction.NONE -> None
                LauncherAction.JUMP_TO_PAGE -> JumpToPage(0)
                else -> Builtin(action)
            }
        }
    }
}

/** Which preference stores each gesture's binding. */
object GestureBindings {
    fun prefFor(gesture: Gesture): StringPref = when (gesture) {
        Gesture.HOME_BUTTON -> Prefs.GESTURE_HOME
        Gesture.SWIPE_UP -> Prefs.GESTURE_SWIPE_UP
        Gesture.SWIPE_DOWN -> Prefs.GESTURE_SWIPE_DOWN
        Gesture.SWIPE_LEFT -> Prefs.GESTURE_SWIPE_LEFT
        Gesture.SWIPE_RIGHT -> Prefs.GESTURE_SWIPE_RIGHT
        Gesture.DOUBLE_TAP -> Prefs.GESTURE_DOUBLE_TAP
        Gesture.DOUBLE_TAP_SWIPE_UP -> Prefs.GESTURE_DOUBLE_TAP_SWIPE_UP
        Gesture.DOUBLE_TAP_SWIPE_DOWN -> Prefs.GESTURE_DOUBLE_TAP_SWIPE_DOWN
        Gesture.TWO_FINGER_SWIPE_UP -> Prefs.GESTURE_TWO_FINGER_UP
        Gesture.TWO_FINGER_SWIPE_DOWN -> Prefs.GESTURE_TWO_FINGER_DOWN
        Gesture.PINCH_IN -> Prefs.GESTURE_PINCH_IN
        Gesture.PINCH_OUT -> Prefs.GESTURE_PINCH_OUT
        Gesture.ROTATE_CCW -> Prefs.GESTURE_ROTATE_CCW
        Gesture.ROTATE_CW -> Prefs.GESTURE_ROTATE_CW
    }

    /** Actions offered on the picker's Launcher tab, in DESIGN.md order. */
    val PICKER_ORDER = listOf(
        LauncherAction.NONE, LauncherAction.ICON, LauncherAction.APP_DRAWER,
        LauncherAction.EXPAND_NOTIFICATIONS, LauncherAction.EXPAND_QUICK_SETTINGS, LauncherAction.RECENT_APPS,
        LauncherAction.SCREEN_LOCK, LauncherAction.SEARCH_WINDOW, LauncherAction.FEED,
        LauncherAction.TOGGLE_NOTIFICATION_BAR, LauncherAction.TOGGLE_DOCK, LauncherAction.DEFAULT_PAGE,
        LauncherAction.JUMP_TO_PAGE, LauncherAction.DESKTOP_PREVIEWS, LauncherAction.LAUNCHER_SETTINGS,
    )
}
