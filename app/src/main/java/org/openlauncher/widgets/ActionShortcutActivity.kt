package org.openlauncher.widgets

import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.actions.ActionLabels
import org.openlauncher.actions.ActionPickerActivity
import org.openlauncher.actions.LauncherAction

/**
 * Invisible trampoline for `openlauncher://action/<value>` intents ([InternalActionUri]).
 *
 * Reached in two ways: our home tap handler starting an action shortcut's intentUri as a plain
 * intent (fallback when it doesn't route [InternalActionUri.parse] itself), and another launcher
 * starting a pinned "Launcher action" shortcut created by [LauncherActionShortcutActivity].
 */
class ActionShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val value = InternalActionUri.parse(intent?.dataString)
        val launcher = WidgetControllerImpl.current?.get()
        if (value != null) {
            if (launcher == null || launcher.isFinishing) {
                startActivity(Intent(this, Launcher::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                // Launcher actions (drawer, search, ...) need the launcher in front; app targets don't.
                val needsUi = LauncherAction.of(value.substringBefore(':')) != null || value.startsWith(InternalActionUri.FOLDER_PREFIX)
                if (needsUi && !launcher.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    startActivity(Intent(this, Launcher::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                (launcher.widgets as? WidgetControllerImpl)?.runInternalAction(value) ?: launcher.actions.run(value)
            }
        }
        finish()
    }
}

/**
 * Shortcut-create activity (ACTION_CREATE_SHORTCUT) that lets other launchers and apps create a
 * "Launcher action" shortcut. Returns a pinned shortcut (Android 8+ style) whose intent targets
 * [ActionShortcutActivity], which can stay unexported because pinned shortcuts start as our app.
 */
class LauncherActionShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val pick = Intent(this, ActionPickerActivity::class.java)
            .putExtra(ActionPickerActivity.EXTRA_TITLE, getString(R.string.widgets_builtin_launcher_action))
        @Suppress("DEPRECATION")
        startActivityForResult(pick, REQUEST_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val value = data?.getStringExtra(ActionPickerActivity.EXTRA_VALUE)
        if (requestCode != REQUEST_PICK || resultCode != RESULT_OK || value.isNullOrEmpty() || value == LauncherAction.NONE.id) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        // Icon is a drawer button; other launchers set their own icon, so it gets the apps icon here.
        val isIcon = value == LauncherAction.ICON.id
        val label = (if (isIcon) getString(ActionLabels.labelRes(LauncherAction.APP_DRAWER)) else null)
            ?: data.getStringExtra(ActionPickerActivity.EXTRA_LABEL)?.ifEmpty { null }
            ?: getString(R.string.widgets_action_shortcut_label)
        val target = Intent(Intent.ACTION_VIEW, Uri.parse(InternalActionUri.build(value)))
            .setClass(this, ActionShortcutActivity::class.java)
        val sizePx = ShortcutItems.ICON_SIZE_PX
        val bmp = IconFileStore.toBitmap(WidgetCatalog.builtInIcon(this, if (isIcon) R.drawable.widgets_ic_apps else R.drawable.widgets_ic_action, sizePx), sizePx)
        val si = ShortcutInfo.Builder(this, "action:$value")
            .setShortLabel(label)
            .setIntent(target)
            .setIcon(Icon.createWithBitmap(bmp))
            .build()
        val result = runCatching { getSystemService(ShortcutManager::class.java).createShortcutResultIntent(si) }.getOrNull()
        setResult(if (result != null) RESULT_OK else RESULT_CANCELED, result)
        finish()
    }

    private companion object {
        const val REQUEST_PICK = 1
    }
}
