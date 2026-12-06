package org.openlauncher.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.openlauncher.model.AppInfo
import org.openlauncher.model.AppKey
import java.text.Collator

/**
 * The list of every launchable activity across all user profiles, kept current through
 * [LauncherApps.Callback]. [apps] is sorted alphabetically (locale-aware) and excludes nothing;
 * hidden-app filtering is the drawer's and search's job (see [HiddenApps]).
 */
class AppRepository(context: Context) {

    sealed class Change {
        data class Added(val packageName: String, val user: UserHandle) : Change()
        data class Removed(val packageName: String, val user: UserHandle) : Change()
        data class Updated(val packageName: String, val user: UserHandle) : Change()
    }

    private val ctx = context.applicationContext
    private val launcherApps = ctx.getSystemService(LauncherApps::class.java)
    private val userManager = ctx.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps

    private val _changes = MutableSharedFlow<Change>(extraBufferCapacity = 32)
    /** Package-level events, e.g. for auto-adding new apps to the desktop or cleaning the layout. */
    val changes: SharedFlow<Change> = _changes

    private var registered = false

    fun start() {
        if (!registered) {
            registered = true
            launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        }
        reload()
    }

    fun reload() {
        scope.launch { _apps.value = queryAll() }
    }

    fun serialFor(user: UserHandle): Long = userManager.getSerialNumberForUser(user)

    fun userFor(serial: Long): UserHandle? = userManager.getUserForSerialNumber(serial)

    fun find(key: AppKey): AppInfo? = _apps.value.firstOrNull { it.key == key }

    fun findByPackage(packageName: String): List<AppInfo> = _apps.value.filter { it.packageName == packageName }

    private fun queryAll(): List<AppInfo> {
        val me = Process.myUserHandle()
        val collator = Collator.getInstance()
        val out = ArrayList<AppInfo>()
        for (user in launcherApps.profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            for (lai in launcherApps.getActivityList(null, user)) {
                val ai = lai.applicationInfo
                val category = if (Build.VERSION.SDK_INT >= 26) ai.category else ApplicationInfo.CATEGORY_UNDEFINED
                out += AppInfo(
                    key = AppKey(lai.componentName, serial),
                    label = lai.label?.toString()?.trim().orEmpty().ifEmpty { lai.componentName.packageName },
                    user = user,
                    isWorkProfile = user != me,
                    category = category,
                    firstInstallTime = lai.firstInstallTime,
                )
            }
        }
        out.sortWith { a, b -> collator.compare(a.label, b.label) }
        return out
    }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) {
            reload(); _changes.tryEmit(Change.Added(packageName, user))
        }
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            reload(); _changes.tryEmit(Change.Removed(packageName, user))
        }
        override fun onPackageChanged(packageName: String, user: UserHandle) {
            reload(); _changes.tryEmit(Change.Updated(packageName, user))
        }
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) = reload()
        override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) = reload()
    }
}
