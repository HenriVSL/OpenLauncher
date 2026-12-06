package org.openlauncher.actions

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context

/** Device admin with only the force-lock policy: the Screen lock fallback before Android 9. */
class LauncherDeviceAdmin : DeviceAdminReceiver() {
    companion object {
        fun component(context: Context) = ComponentName(context, LauncherDeviceAdmin::class.java)

        fun isActive(context: Context): Boolean =
            context.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(component(context)) == true
    }
}
