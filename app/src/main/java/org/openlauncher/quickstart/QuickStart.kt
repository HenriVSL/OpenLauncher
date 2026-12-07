package org.openlauncher.quickstart

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.openlauncher.data.get
import org.openlauncher.data.set

/**
 * Entry points for Quick start (first-run setup).
 *
 * Launcher hook (one line at the end of Launcher.onCreate):
 * `org.openlauncher.quickstart.QuickStart.onLauncherCreate(this, savedInstanceState)`
 */
object QuickStart {

    fun isDone(ctx: Context): Boolean = QuickStartPrefs.sp(ctx)[QuickStartPrefs.QUICKSTART_DONE]

    fun markDone(ctx: Context) = QuickStartPrefs.sp(ctx).set(QuickStartPrefs.QUICKSTART_DONE, true)

    /** Starts the wizard on first run; otherwise runs the Home reset check. */
    fun onLauncherCreate(activity: Activity, savedInstanceState: Bundle?) {
        if (savedInstanceState != null) return
        if (!isDone(activity)) {
            start(activity, firstRun = true)
        } else {
            HomeReset.onLauncherStart(activity)
        }
    }

    /** Task of the wizard while its default-home dialog is up, else -1. Set and cleared by the wizard. */
    @Volatile var returnToTaskAfterRole = -1

    /**
     * Launcher hook (Launcher.onResume). If the launcher came up while the wizard's role dialog
     * was open, the system jumped home after the user picked us: put the wizard back in front.
     */
    fun onLauncherResume(activity: Activity) {
        val task = returnToTaskAfterRole
        if (task == -1) return
        returnToTaskAfterRole = -1
        val am = activity.getSystemService(android.app.ActivityManager::class.java) ?: return
        runCatching { am.appTasks.firstOrNull { it.taskInfo?.id() == task }?.moveToFront() }
    }

    @Suppress("DEPRECATION")
    private fun android.app.ActivityManager.RecentTaskInfo.id(): Int =
        if (android.os.Build.VERSION.SDK_INT >= 29) taskId else persistentId

    /** Opens the wizard (Settings → Backup & restore → Quick start, or first run). */
    fun start(context: Context, firstRun: Boolean = false) {
        val i = Intent(context, QuickStartActivity::class.java).putExtra(QuickStartActivity.EXTRA_FIRST_RUN, firstRun)
        // First run: its own task, so pressing Home (Launcher clears its task on launch) or
        // visiting the role dialog doesn't throw the wizard away. From Settings: on top of Settings.
        if (firstRun || context !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }
    }
}
