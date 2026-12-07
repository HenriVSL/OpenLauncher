package org.openlauncher.settings.backup

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.R
import org.openlauncher.model.ItemType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup & restore flows for the settings screen. Construct it as a field of the activity so the
 * document launchers are registered before the activity starts.
 */
class BackupUi(private val activity: AppCompatActivity) {

    private val manager by lazy { BackupManager(activity) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val createSettingsDoc = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(JSON)) { uri ->
        uri?.let { writeText(it) { manager.exportSettingsJson() } }
    }
    private val createLayoutDoc = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(JSON)) { uri ->
        uri?.let { writeText(it) { manager.exportLayoutJson() } }
    }
    private val openPortable = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { previewPortable(it) }
    }
    private val openBackup = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { confirmRestore(activity.getString(R.string.settings_backup_selected_file)) { activity.contentResolver.openInputStream(it)!! } }
    }

    /**
     * Called when a flow ends without restarting the launcher (cancelled, or an error dialog was
     * dismissed). [BackupOpenActivity] finishes itself here.
     */
    var onFlowEnd: (() -> Unit)? = null

    fun destroy() = scope.cancel()

    /** Restore backup from a file another app handed us (file manager VIEW, share-sheet SEND). */
    fun restoreFromUri(uri: Uri) =
        confirmRestore(activity.getString(R.string.settings_backup_selected_file)) { activity.contentResolver.openInputStream(uri)!! }

    fun exportSettings() = createSettingsDoc.launch("openlauncher-settings-${stamp()}.json")
    fun exportLayout() = createLayoutDoc.launch("openlauncher-layout-${stamp()}.json")
    fun previewImport() = openPortable.launch(arrayOf(JSON, "text/plain", "application/octet-stream"))
    fun openBackupFile() = openBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))

    fun backup() = io(R.string.settings_backup_failed, { manager.writeLocalBackup() }) { file ->
        Toast.makeText(activity, activity.getString(R.string.settings_backup_saved, file.name), Toast.LENGTH_LONG).show()
    }

    fun share() = io(R.string.settings_backup_failed, { manager.writeShareBackup() }) { file ->
        val uri = FileProvider.getUriForFile(activity, manager.shareAuthority, file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(send, activity.getString(R.string.settings_backup_share)))
    }

    fun restore() {
        scope.launch {
            val files = withContext(Dispatchers.IO) { manager.listBackups() }
            val b = MaterialAlertDialogBuilder(activity).setTitle(R.string.settings_backup_restore)
            if (files.isEmpty()) {
                b.setMessage(R.string.settings_backup_none)
            } else {
                val df = DateFormat.getMediumDateFormat(activity)
                val tf = DateFormat.getTimeFormat(activity)
                val labels = files.map { f ->
                    val d = Date(f.lastModified())
                    "${df.format(d)} ${tf.format(d)} · ${Formatter.formatShortFileSize(activity, f.length())}"
                }.toTypedArray()
                b.setItems(labels) { _, which -> val f = files[which]; confirmRestore(labels[which]) { f.inputStream() } }
            }
            b.setNeutralButton(R.string.settings_backup_open_file) { _, _ -> openBackupFile() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    fun reset() {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.settings_reset_title)
            .setMessage(R.string.settings_reset_message)
            .setPositiveButton(R.string.settings_reset_confirm) { _, _ ->
                manager.resetToDefault()
                restartLauncher()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---- flows ----

    private fun confirmRestore(label: String, open: () -> java.io.InputStream) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.settings_backup_restore)
            .setMessage(activity.getString(R.string.settings_backup_restore_confirm, label))
            .setPositiveButton(R.string.settings_backup_restore_button) { _, _ ->
                io(R.string.settings_backup_bad_file, { manager.parseArchive(open().use { BackupArchive.read(it) }) }) { r ->
                    val needSetup = manager.restore(r)
                    var message = activity.getString(R.string.settings_backup_restart_message)
                    if (needSetup > 0) {
                        message += "\n\n" + activity.resources.getQuantityString(R.plurals.settings_backup_widgets_need_setup, needSetup, needSetup)
                    }
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.settings_backup_restored)
                        .setMessage(message)
                        .setCancelable(false)
                        .setPositiveButton(R.string.settings_restart) { _, _ -> restartLauncher() }
                        .show()
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> onFlowEnd?.invoke() }
            .setOnCancelListener { onFlowEnd?.invoke() }
            .show()
    }

    private fun previewPortable(uri: Uri) {
        io(R.string.settings_import_bad_file, {
            val text = activity.contentResolver.openInputStream(uri)!!.use { s ->
                val bytes = s.readBytes()
                if (bytes.size > MAX_IMPORT_BYTES) throw BackupFormatException("File too large")
                bytes.decodeToString()
            }
            text
        }) { text ->
            when (LayoutSerializer.formatOf(text)) {
                SettingsSerializer.FORMAT -> previewSettings(text)
                LayoutSerializer.PORTABLE_FORMAT -> previewLayout(text)
                else -> error(R.string.settings_import_bad_file)
            }
        }
    }

    private fun previewSettings(text: String) {
        val incoming = try { SettingsSerializer.fromJson(text) } catch (e: BackupFormatException) { return error(R.string.settings_import_bad_file) }
        val incomingFiles = runCatching { SettingsSerializer.filesFromJson(text) }.getOrDefault(emptyMap())
        val diff = ImportPreview.settingsDiff(manager.settingsMap(), incoming)
        val msg = buildString {
            append(activity.getString(R.string.settings_import_settings_summary, diff.changed.size, diff.added.size, diff.unchanged))
            val keys = (diff.changed + diff.added).take(12)
            if (keys.isNotEmpty()) {
                append("\n\n")
                keys.forEach { append("• ").append(it).append('\n') }
                if (diff.changed.size + diff.added.size > keys.size) append("…")
            }
        }
        val b = MaterialAlertDialogBuilder(activity).setTitle(R.string.settings_import_preview_title).setMessage(msg.trim())
        if (diff.isEmpty && incomingFiles.isEmpty()) b.setPositiveButton(android.R.string.ok, null)
        else b.setPositiveButton(R.string.settings_import_apply) { _, _ ->
            manager.applySettings(incoming, clearFirst = false)
            manager.applyExtraFiles(incomingFiles, clearFirst = false)
            Toast.makeText(activity, R.string.settings_import_done, Toast.LENGTH_SHORT).show()
        }.setNegativeButton(android.R.string.cancel, null)
        b.show()
    }

    private fun previewLayout(text: String) {
        val plan = try { manager.planPortableLayout(text) } catch (e: BackupFormatException) { return error(R.string.settings_import_bad_file) }
        val diff = ImportPreview.layoutDiff(manager.currentItems(), plan)
        fun count(m: Map<ItemType, Int>, vararg t: ItemType) = t.sumOf { m[it] ?: 0 }
        val msg = activity.getString(
            R.string.settings_import_layout_summary,
            count(diff.currentCounts, ItemType.APP), count(diff.currentCounts, ItemType.FOLDER),
            count(diff.currentCounts, ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT),
            count(diff.incomingCounts, ItemType.APP), count(diff.incomingCounts, ItemType.FOLDER),
            count(diff.incomingCounts, ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT),
            diff.addedComponents, diff.removedComponents, diff.skipped, diff.widgetsKept,
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.settings_import_preview_title)
            .setMessage(msg)
            .setPositiveButton(R.string.settings_import_apply) { _, _ ->
                manager.applyPortableLayout(plan)
                Toast.makeText(activity, R.string.settings_import_done, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun writeText(uri: Uri, content: () -> String) {
        val text = content() // read prefs/layout on the main thread
        io(R.string.settings_export_failed, {
            activity.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.encodeToByteArray()) }
        }) { Toast.makeText(activity, R.string.settings_export_done, Toast.LENGTH_SHORT).show() }
    }

    /** Runs [work] on IO, then [done] on the main thread; any failure shows [errorRes]. */
    private fun <T> io(errorRes: Int, work: () -> T, done: (T) -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(work) }
            result.fold(onSuccess = { runCatching { done(it) }.onFailure { error(errorRes) } }, onFailure = { error(errorRes) })
        }
    }

    private fun error(res: Int) {
        if (activity.isFinishing) return
        MaterialAlertDialogBuilder(activity).setMessage(res).setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener { onFlowEnd?.invoke() }
            .show()
    }

    /** Relaunches the process so every in-memory cache and the first-run defaults rebuild. */
    private fun restartLauncher() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(activity.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        runCatching { activity.startActivity(home) }
        activity.finishAffinity()
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 500)
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    companion object {
        private const val JSON = "application/json"
        private const val MAX_IMPORT_BYTES = 8 * 1024 * 1024
    }
}
