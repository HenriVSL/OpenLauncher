package org.openlauncher

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import org.openlauncher.data.AppRepository
import org.openlauncher.data.HiddenApps
import org.openlauncher.data.LayoutDatabase
import org.openlauncher.data.LayoutRepository
import org.openlauncher.data.Prefs
import org.openlauncher.data.UsageStore
import org.openlauncher.icons.IconCache

/** Process-wide singletons. Access with `context.app`. */
class LauncherApp : Application() {
    val prefs: SharedPreferences by lazy { Prefs.sp(this) }
    val apps: AppRepository by lazy { AppRepository(this) }
    val layout: LayoutRepository by lazy { LayoutRepository(LayoutDatabase(this)) }
    val usage: UsageStore by lazy { UsageStore(this) }
    val hiddenApps: HiddenApps by lazy { HiddenApps(prefs) }
    val icons: IconCache by lazy { IconCache(this, apps) }

    override fun onCreate() {
        super.onCreate()
        apps.start()
        layout.load()
    }
}

val Context.app: LauncherApp get() = applicationContext as LauncherApp
