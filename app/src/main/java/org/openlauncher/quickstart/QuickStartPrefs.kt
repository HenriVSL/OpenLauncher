package org.openlauncher.quickstart

import android.content.Context
import android.content.SharedPreferences
import org.openlauncher.data.BoolPref

/**
 * Quick start and Home reset state. Kept in its own file rather than the settings file: these are
 * facts about this install ("setup already ran", "user declined the default-home prompt"), so a
 * settings export, restore or Reset to default must not carry them to another device or re-trigger
 * the first-run wizard.
 */
object QuickStartPrefs {
    const val FILE = "openlauncher_quickstart"

    /** First-run setup finished or skipped. Unset → Launcher starts the wizard. */
    val QUICKSTART_DONE = BoolPref("quickstart_done", false)

    /** OpenLauncher held the HOME role at some point, so losing it means a reset happened. */
    val QUICKSTART_WAS_DEFAULT = BoolPref("quickstart_was_default", false)

    /** "Don't ask again" on the Home reset prompt and banner. */
    val QUICKSTART_HOME_RESET_DONT_ASK = BoolPref("quickstart_home_reset_dont_ask", false)

    fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
