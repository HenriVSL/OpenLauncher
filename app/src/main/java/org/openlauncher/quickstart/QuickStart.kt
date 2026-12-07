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

    /** Opens the wizard (Settings → Backup & restore → Quick start, or first run). */
    fun start(context: Context, firstRun: Boolean = false) {
        val i = Intent(context, QuickStartActivity::class.java).putExtra(QuickStartActivity.EXTRA_FIRST_RUN, firstRun)
        // First run: its own task, so pressing Home (Launcher clears its task on launch) or
        // visiting the role dialog doesn't throw the wizard away. From Settings: on top of Settings.
        if (firstRun || context !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }
    }
}
