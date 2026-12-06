package org.openlauncher.actions

import android.content.Intent
import android.content.pm.LauncherApps
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.openlauncher.ActionController
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.AppKey
import org.openlauncher.settings.SettingsActivity
import org.openlauncher.util.AppActions

/** Runs gesture bindings, Home-button actions and per-icon swipe actions. */
class ActionControllerImpl(private val launcher: Launcher) : ActionController {

    private val prefs get() = launcher.app.prefs

    override fun onGesture(gesture: Gesture, source: View?): Boolean {
        if (gesture == Gesture.HOME_BUTTON && prefs[Prefs.GESTURE_HOME_MAIN_PAGE_ONLY] && !launcher.home.isOnDefaultPage()) {
            launcher.home.goToDefaultPage()
            return true
        }
        val value = ActionValue.parse(prefs[GestureBindings.prefFor(gesture)])
        if (value == ActionValue.None) return false
        if (gesture == Gesture.SWIPE_DOWN && prefs[Prefs.GESTURE_SWIPE_DOWN_HAPTIC]) {
            (source ?: launcher.window.decorView).performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        return run(value, source)
    }

    override fun run(value: String, source: View?): Boolean = run(ActionValue.parse(value), source)

    private fun run(value: ActionValue, source: View?): Boolean = when (value) {
        ActionValue.None -> false
        is ActionValue.Builtin -> runBuiltin(value.action)
        is ActionValue.JumpToPage -> { launcher.home.jumpToPage(value.page); true }
        is ActionValue.App -> launchApp(value.appKey, source)
        is ActionValue.Shortcut -> startShortcut(value, source)
        is ActionValue.IntentUri -> try {
            AppActions.startIntent(launcher, Intent.parseUri(value.uri, 0), source)
        } catch (e: Exception) {
            false
        }
        is ActionValue.Unknown -> false
    }

    private fun runBuiltin(action: LauncherAction): Boolean = when (action) {
        LauncherAction.NONE, LauncherAction.JUMP_TO_PAGE -> false
        // An Icon binding only gives a dock/desktop button its look; it has no action of its own.
        LauncherAction.ICON -> false
        // The feed page is not built yet.
        LauncherAction.FEED -> false
        LauncherAction.APP_DRAWER -> { launcher.drawer.open(); true }
        LauncherAction.EXPAND_NOTIFICATIONS -> SystemActions.expandNotifications(launcher)
        LauncherAction.EXPAND_QUICK_SETTINGS -> SystemActions.expandQuickSettings(launcher)
        LauncherAction.RECENT_APPS -> SystemActions.recentApps(launcher)
        LauncherAction.SCREEN_LOCK -> SystemActions.lockScreen(launcher)
        LauncherAction.SEARCH_WINDOW -> { launcher.search.open(); true }
        LauncherAction.TOGGLE_NOTIFICATION_BAR -> { toggleStatusBar(); true }
        LauncherAction.TOGGLE_DOCK -> { launcher.home.toggleDock(); true }
        LauncherAction.DEFAULT_PAGE -> { launcher.home.goToDefaultPage(); true }
        LauncherAction.DESKTOP_PREVIEWS -> { launcher.home.enterEditMode(); true }
        LauncherAction.LAUNCHER_SETTINGS -> {
            runCatching { launcher.startActivity(Intent(launcher, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }

    private fun toggleStatusBar() {
        val decor = launcher.window.decorView
        val controller = WindowCompat.getInsetsController(launcher.window, decor)
        val visible = ViewCompat.getRootWindowInsets(decor)?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
        if (visible) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    private fun launchApp(flatKey: String, source: View?): Boolean {
        val key = AppKey.unflatten(flatKey)
        if (key == null || launcher.app.apps.find(key) == null && launcher.app.apps.apps.value.isNotEmpty()) {
            Toast.makeText(launcher, R.string.actions_missing_app, Toast.LENGTH_SHORT).show()
            return false
        }
        return AppActions.launch(launcher, key, source)
    }

    private fun startShortcut(v: ActionValue.Shortcut, source: View?): Boolean {
        val user = launcher.app.apps.userFor(v.userSerial) ?: return false
        return try {
            launcher.getSystemService(LauncherApps::class.java)
                .startShortcut(v.packageName, v.shortcutId, source?.let { AppActions.boundsOf(it) }, null, user)
            launcher.app.usage.recordLaunch(org.openlauncher.drawer.DrawerLogic.shortcutUsageKey(v.packageName, v.shortcutId))
            true
        } catch (e: Exception) {
            // SecurityException when not the default launcher, IllegalStateException when locked user,
            // ActivityNotFoundException when the shortcut was removed.
            Toast.makeText(launcher, R.string.actions_shortcut_failed, Toast.LENGTH_SHORT).show()
            false
        }
    }
}
