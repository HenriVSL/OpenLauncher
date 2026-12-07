package org.openlauncher.actions

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.theme.ThemeContexts
import org.openlauncher.R

/**
 * System-level actions: status bar panels, recents and screen lock. Each tries the most direct API
 * first and, when it needs a service the user has not enabled, explains why and links to the
 * system settings screen.
 */
object SystemActions {

    fun expandNotifications(activity: Activity): Boolean =
        invokeStatusBar(activity, "expandNotificationsPanel") ||
            globalAction(activity, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)

    fun expandQuickSettings(activity: Activity): Boolean =
        invokeStatusBar(activity, "expandSettingsPanel") ||
            globalAction(activity, AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)

    fun recentApps(activity: Activity): Boolean =
        globalAction(activity, AccessibilityService.GLOBAL_ACTION_RECENTS)

    fun lockScreen(activity: Activity): Boolean {
        // The accessibility lock keeps biometric unlock working; device admin lockNow forces the
        // PIN/password on next unlock, so it is only the fallback.
        if (Build.VERSION.SDK_INT >= 28 && LauncherAccessibilityService.perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) return true
        if (LauncherDeviceAdmin.isActive(activity)) {
            return runCatching { activity.getSystemService(DevicePolicyManager::class.java).lockNow() }.isSuccess
        }
        showLockSetupDialog(activity)
        return false
    }

    /** StatusBarManager panel methods are hidden API, guarded by EXPAND_STATUS_BAR; reflect and fall back. */
    @SuppressLint("WrongConstant")
    private fun invokeStatusBar(activity: Activity, method: String): Boolean = try {
        val sbm = activity.getSystemService("statusbar") ?: return false
        sbm.javaClass.getMethod(method).invoke(sbm)
        true
    } catch (t: Throwable) {
        false
    }

    private fun globalAction(activity: Activity, action: Int): Boolean {
        if (LauncherAccessibilityService.perform(action)) return true
        showAccessibilityDialog(activity)
        return false
    }

    fun showAccessibilityDialog(activity: Activity) {
        if (activity.isFinishing) return
        MaterialAlertDialogBuilder(ThemeContexts.forDialog(activity))
            .setTitle(R.string.actions_accessibility_needed_title)
            .setMessage(R.string.actions_accessibility_needed_message)
            .setPositiveButton(R.string.actions_open_settings) { _, _ -> openAccessibilitySettings(activity) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLockSetupDialog(activity: Activity) {
        if (activity.isFinishing) return
        val b = MaterialAlertDialogBuilder(ThemeContexts.forDialog(activity)).setTitle(R.string.actions_lock_needed_title)
        if (Build.VERSION.SDK_INT >= 28) {
            b.setMessage(R.string.actions_lock_needed_message)
                .setPositiveButton(R.string.actions_accessibility_button) { _, _ -> openAccessibilitySettings(activity) }
                .setNeutralButton(R.string.actions_device_admin_button) { _, _ -> requestDeviceAdmin(activity) }
        } else {
            b.setMessage(R.string.actions_lock_needed_message_admin)
                .setPositiveButton(R.string.actions_device_admin_button) { _, _ -> requestDeviceAdmin(activity) }
        }
        b.setNegativeButton(android.R.string.cancel, null).show()
    }

    fun openAccessibilitySettings(activity: Activity) {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun requestDeviceAdmin(activity: Activity) {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, LauncherDeviceAdmin.component(activity))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, activity.getString(R.string.actions_device_admin_explanation))
        runCatching { activity.startActivity(intent) }
    }
}
