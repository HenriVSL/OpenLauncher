package org.openlauncher.actions

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.AppKey

/** Human-readable labels for stored action values (gesture rows, edit dialogs). */
object ActionLabels {

    private const val LABEL_FILE = "openlauncher_action_labels"

    fun labelRes(action: LauncherAction): Int = when (action) {
        LauncherAction.NONE -> R.string.actions_none
        LauncherAction.ICON -> R.string.actions_icon
        LauncherAction.APP_DRAWER -> R.string.actions_app_drawer
        LauncherAction.EXPAND_NOTIFICATIONS -> R.string.actions_expand_notifications
        LauncherAction.EXPAND_QUICK_SETTINGS -> R.string.actions_expand_quick_settings
        LauncherAction.RECENT_APPS -> R.string.actions_recent_apps
        LauncherAction.SCREEN_LOCK -> R.string.actions_screen_lock
        LauncherAction.SEARCH_WINDOW -> R.string.actions_search_window
        LauncherAction.FEED -> R.string.actions_feed
        LauncherAction.TOGGLE_NOTIFICATION_BAR -> R.string.actions_toggle_notification_bar
        LauncherAction.TOGGLE_DOCK -> R.string.actions_toggle_dock
        LauncherAction.DEFAULT_PAGE -> R.string.actions_default_page
        LauncherAction.JUMP_TO_PAGE -> R.string.actions_jump_to_page
        LauncherAction.DESKTOP_PREVIEWS -> R.string.actions_desktop_previews
        LauncherAction.LAUNCHER_SETTINGS -> R.string.actions_launcher_settings
    }

    fun gestureLabelRes(gesture: Gesture): Int = when (gesture) {
        Gesture.HOME_BUTTON -> R.string.actions_gesture_home
        Gesture.SWIPE_UP -> R.string.actions_gesture_swipe_up
        Gesture.SWIPE_DOWN -> R.string.actions_gesture_swipe_down
        Gesture.SWIPE_LEFT -> R.string.actions_gesture_swipe_left
        Gesture.SWIPE_RIGHT -> R.string.actions_gesture_swipe_right
        Gesture.DOUBLE_TAP -> R.string.actions_gesture_double_tap
        Gesture.DOUBLE_TAP_SWIPE_UP -> R.string.actions_gesture_double_tap_swipe_up
        Gesture.DOUBLE_TAP_SWIPE_DOWN -> R.string.actions_gesture_double_tap_swipe_down
        Gesture.TWO_FINGER_SWIPE_UP -> R.string.actions_gesture_two_finger_up
        Gesture.TWO_FINGER_SWIPE_DOWN -> R.string.actions_gesture_two_finger_down
        Gesture.PINCH_IN -> R.string.actions_gesture_pinch_in
        Gesture.PINCH_OUT -> R.string.actions_gesture_pinch_out
        Gesture.ROTATE_CCW -> R.string.actions_gesture_rotate_ccw
        Gesture.ROTATE_CW -> R.string.actions_gesture_rotate_cw
    }

    /**
     * Remembers the label the picker returned for an app/shortcut/intent value, so rows can show
     * e.g. a legacy shortcut's name, which cannot be recovered from the intent alone.
     */
    fun remember(context: Context, value: String, label: String) {
        if (ActionValue.parse(value) is ActionValue.Builtin || label.isBlank()) return
        context.getSharedPreferences(LABEL_FILE, Context.MODE_PRIVATE).edit().putString(value, label).apply()
    }

    fun label(context: Context, value: String?): String {
        val res = context.resources
        return when (val v = ActionValue.parse(value)) {
            ActionValue.None -> res.getString(R.string.actions_none)
            is ActionValue.Builtin -> res.getString(labelRes(v.action))
            is ActionValue.JumpToPage -> res.getString(R.string.actions_jump_to_page_n, v.page + 1)
            is ActionValue.App -> AppKey.unflatten(v.appKey)?.let { context.app.apps.find(it)?.label }
                ?: remembered(context, value) ?: res.getString(R.string.actions_missing_app)
            is ActionValue.Shortcut -> remembered(context, value) ?: shortcutLabel(context, v) ?: v.shortcutId
            is ActionValue.IntentUri -> remembered(context, value) ?: intentLabel(context, v.uri)
                ?: res.getString(R.string.actions_tab_shortcuts)
            is ActionValue.Unknown -> v.raw
        }
    }

    private fun remembered(context: Context, value: String?): String? =
        value?.let { context.getSharedPreferences(LABEL_FILE, Context.MODE_PRIVATE).getString(it, null) }

    private fun shortcutLabel(context: Context, v: ActionValue.Shortcut): String? = try {
        val user = context.app.apps.userFor(v.userSerial) ?: return null
        val q = LauncherApps.ShortcutQuery().setPackage(v.packageName).setShortcutIds(listOf(v.shortcutId))
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
            )
        context.getSystemService(LauncherApps::class.java).getShortcuts(q, user)?.firstOrNull()?.shortLabel?.toString()
    } catch (e: Exception) {
        null // SecurityException when not the default launcher
    }

    private fun intentLabel(context: Context, uri: String): String? = try {
        val intent = Intent.parseUri(uri, 0)
        context.packageManager.resolveActivity(intent, 0)?.loadLabel(context.packageManager)?.toString()
    } catch (e: Exception) {
        null
    }
}
