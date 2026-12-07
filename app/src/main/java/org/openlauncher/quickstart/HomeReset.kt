package org.openlauncher.quickstart

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.R
import org.openlauncher.data.get
import org.openlauncher.data.set

/**
 * Home reset (DESIGN.md → System integration points): notices when OpenLauncher stopped being the
 * default home app (a crash loop, an OEM "reset launcher", a system update) and offers a one-tap
 * way back. Android does not let an app make itself default silently; the user always confirms in
 * the system's role dialog or Home settings.
 */
object HomeReset {
    /** Request code for the role dialog; outside the range Launcher.startForResult hands out. */
    const val REQUEST_ROLE = 0x4F4C

    enum class State { DEFAULT, NOT_DEFAULT, LOST }

    private var promptedThisProcess = false

    fun isDefault(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) return rm.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == ctx.packageName
    }

    /** Current state; also remembers that we were default, so a later loss reads as [State.LOST]. */
    fun check(ctx: Context): State {
        val sp = QuickStartPrefs.sp(ctx)
        if (isDefault(ctx)) {
            if (!sp[QuickStartPrefs.QUICKSTART_WAS_DEFAULT]) sp.set(QuickStartPrefs.QUICKSTART_WAS_DEFAULT, true)
            return State.DEFAULT
        }
        return if (sp[QuickStartPrefs.QUICKSTART_WAS_DEFAULT]) State.LOST else State.NOT_DEFAULT
    }

    fun dontAsk(ctx: Context): Boolean = QuickStartPrefs.sp(ctx)[QuickStartPrefs.QUICKSTART_HOME_RESET_DONT_ASK]

    fun setDontAsk(ctx: Context, value: Boolean) = QuickStartPrefs.sp(ctx).set(QuickStartPrefs.QUICKSTART_HOME_RESET_DONT_ASK, value)

    /**
     * Opens the system's way to pick the home app: the HOME role dialog (Android 10+), else Home
     * settings, else Default apps, else Settings.
     */
    @Suppress("DEPRECATION")
    fun requestDefault(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = activity.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                // The role dialog needs startActivityForResult: it reads the calling package.
                if (runCatching { activity.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_ROLE) }.isSuccess) return
            }
        }
        val fallbacks = listOf(
            Intent(Settings.ACTION_HOME_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (i in fallbacks) if (runCatching { activity.startActivity(i) }.isSuccess) return
    }

    /** Called when the Launcher starts: after a lost default, asks once per process. */
    fun onLauncherStart(activity: Activity) {
        if (check(activity) != State.LOST || dontAsk(activity) || promptedThisProcess) return
        promptedThisProcess = true
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.quickstart_home_reset_title)
            .setMessage(R.string.quickstart_home_reset_message)
            .setPositiveButton(R.string.quickstart_set_default) { _, _ -> requestDefault(activity) }
            .setNegativeButton(R.string.quickstart_not_now, null)
            .setNeutralButton(R.string.quickstart_dont_ask) { _, _ -> setDontAsk(activity, true) }
            .show()
    }
}
