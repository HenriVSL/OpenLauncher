package org.openlauncher.settings.backup

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import org.openlauncher.theme.ThemeContexts

/**
 * Restore backup → "also opens backup files from file managers": a translucent activity that
 * receives VIEW / SEND for zip files, asks for confirmation and restores through [BackupUi]
 * (same flow as Settings → Restore backup → Open file). Anything that isn't an OpenLauncher
 * backup is rejected by the archive manifest check before anything is changed.
 */
class BackupOpenActivity : AppCompatActivity() {

    // A field, so BackupUi registers its activity-result launchers before the activity starts.
    private val ui = BackupUi(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Theme once, without ThemeActivities' observer: restoring rewrites Style prefs, and a
        // recreate mid-restore would lose the "Restart" dialog.
        ThemeContexts.applyToActivity(this, windowBackground = false)
        super.onCreate(savedInstanceState)
        ui.onFlowEnd = { finish() }
        val uri = uriOf(intent)
        if (uri == null) {
            finish()
            return
        }
        ui.restoreFromUri(uri)
    }

    override fun onDestroy() {
        ui.destroy()
        super.onDestroy()
    }

    private fun uriOf(i: Intent?): Uri? {
        val uri = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) {
                i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                i.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            else -> null
        }
        // Content URIs only: file:// would need storage permission and leaks paths across apps.
        return uri?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
    }
}
