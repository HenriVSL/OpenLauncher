package org.openlauncher.actions

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Exists only to perform global actions (lock screen, recents, notifications, quick settings) for
 * gesture bindings. It reads no window content and ignores events.
 */
class LauncherAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    companion object {
        // Only set while the system has the service bound; cleared on unbind, so no leak.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        var instance: LauncherAccessibilityService? = null
            private set

        val isRunning: Boolean get() = instance != null

        /** Performs [action] (AccessibilityService.GLOBAL_ACTION_*); false when the service is off. */
        fun perform(action: Int): Boolean = instance?.performGlobalAction(action) ?: false
    }
}
