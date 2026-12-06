package org.openlauncher.popup

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.AppKey
import org.openlauncher.util.AppActions
import java.io.File

/** Popup extras that reach into the system: Close app, Relaunch, Save APK. */
object AppSystemActions {

    /**
     * Best effort. Android lets a launcher kill only *background* processes of other apps
     * (killBackgroundProcesses, KILL_BACKGROUND_PROCESSES permission); an app with a foreground
     * service or a visible activity keeps running. Force-stop needs a system permission, so the
     * fallback for stubborn apps is App info's Force stop button.
     */
    fun closeApp(launcher: Launcher, packageName: String): Boolean {
        val am = launcher.getSystemService(ActivityManager::class.java)
        val ok = runCatching { am.killBackgroundProcesses(packageName) }.isSuccess
        Toast.makeText(launcher, if (ok) R.string.popup_app_closed else R.string.popup_app_close_failed, Toast.LENGTH_SHORT).show()
        return ok
    }

    /** Close (best effort, see [closeApp]) then start again once the process had time to die. */
    fun relaunch(launcher: Launcher, key: AppKey) {
        val am = launcher.getSystemService(ActivityManager::class.java)
        runCatching { am.killBackgroundProcesses(key.component.packageName) }
        Handler(Looper.getMainLooper()).postDelayed({ AppActions.launch(launcher, key) }, 400)
    }

    /**
     * Copies the app's base APK to Downloads. API 29+: MediaStore Downloads (no permission needed).
     * Older: the system "Save as" document picker, which also needs no storage permission.
     * Split APKs are not bundled; only base.apk is saved.
     */
    fun saveApk(launcher: Launcher, packageName: String, label: String) {
        val ai = runCatching { launcher.packageManager.getApplicationInfo(packageName, 0) }.getOrNull() ?: return
        val src = File(ai.sourceDir)
        val name = sanitize("$label-${versionOf(launcher, packageName)}.apk")
        val scope = CoroutineScope(Dispatchers.Main)
        if (Build.VERSION.SDK_INT >= 29) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME)
                            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        }
                        val uri = launcher.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("insert failed")
                        copy(launcher, src, uri)
                    }.isSuccess
                }
                toastSaved(launcher, ok, name)
            }
        } else {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(APK_MIME)
                .putExtra(Intent.EXTRA_TITLE, name)
            launcher.startForResult(intent) { code, data ->
                val uri = data?.data
                if (code != android.app.Activity.RESULT_OK || uri == null) return@startForResult
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { copy(launcher, src, uri) }.isSuccess }
                    toastSaved(launcher, ok, name)
                }
            }
        }
    }

    private fun copy(launcher: Launcher, src: File, uri: Uri) {
        launcher.contentResolver.openOutputStream(uri)!!.use { out -> src.inputStream().use { it.copyTo(out) } }
    }

    private fun toastSaved(launcher: Launcher, ok: Boolean, name: String) {
        val msg = if (ok) launcher.getString(R.string.popup_apk_saved, name) else launcher.getString(R.string.popup_apk_failed)
        Toast.makeText(launcher, msg, Toast.LENGTH_SHORT).show()
    }

    private fun versionOf(launcher: Launcher, pkg: String): String =
        runCatching { launcher.packageManager.getPackageInfo(pkg, 0).versionName }.getOrNull() ?: "apk"

    fun sanitize(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")

    fun hide(launcher: Launcher, key: AppKey, hidden: Boolean) = launcher.app.hiddenApps.setHidden(key, hidden)

    private const val APK_MIME = "application/vnd.android.package-archive"
}
