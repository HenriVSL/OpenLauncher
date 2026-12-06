package org.openlauncher.popup

import android.content.Context
import org.openlauncher.R
import org.openlauncher.actions.LauncherAction
import org.openlauncher.app
import org.openlauncher.model.AppKey

/** Human-readable text for a stored action value (see [LauncherAction] for the value formats). */
object ActionLabels {
    fun describe(context: Context, value: String?): String {
        if (value.isNullOrEmpty()) return context.getString(R.string.popup_action_none)
        if (value.startsWith("app:")) {
            val label = AppKey.unflatten(value.removePrefix("app:"))?.let { context.app.apps.find(it)?.label }
            return label?.let { context.getString(R.string.popup_action_launch, it) } ?: context.getString(R.string.popup_action_shortcut)
        }
        if (value.startsWith("shortcut:") || value.startsWith("intent:")) return context.getString(R.string.popup_action_shortcut)
        if (value.startsWith("jump_to_page:")) {
            val n = value.substringAfter(':').toIntOrNull() ?: 0
            return context.getString(R.string.popup_action_jump_to_page, n + 1)
        }
        val res = when (LauncherAction.of(value)) {
            LauncherAction.NONE, null -> R.string.popup_action_none
            LauncherAction.ICON -> R.string.popup_action_icon
            LauncherAction.APP_DRAWER -> R.string.popup_action_app_drawer
            LauncherAction.EXPAND_NOTIFICATIONS -> R.string.popup_action_expand_notifications
            LauncherAction.EXPAND_QUICK_SETTINGS -> R.string.popup_action_expand_quick_settings
            LauncherAction.RECENT_APPS -> R.string.popup_action_recent_apps
            LauncherAction.SCREEN_LOCK -> R.string.popup_action_screen_lock
            LauncherAction.SEARCH_WINDOW -> R.string.popup_action_search_window
            LauncherAction.FEED -> R.string.popup_action_feed
            LauncherAction.TOGGLE_NOTIFICATION_BAR -> R.string.popup_action_toggle_notification_bar
            LauncherAction.TOGGLE_DOCK -> R.string.popup_action_toggle_dock
            LauncherAction.DEFAULT_PAGE -> R.string.popup_action_default_page
            LauncherAction.JUMP_TO_PAGE -> return context.getString(R.string.popup_action_jump_to_page, 1)
            LauncherAction.DESKTOP_PREVIEWS -> R.string.popup_action_desktop_previews
            LauncherAction.LAUNCHER_SETTINGS -> R.string.popup_action_launcher_settings
        }
        return context.getString(res)
    }
}
