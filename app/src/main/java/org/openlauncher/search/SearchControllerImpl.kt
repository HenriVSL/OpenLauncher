package org.openlauncher.search

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import org.openlauncher.Launcher
import org.openlauncher.SearchController
import org.openlauncher.util.AppActions

/**
 * The search window (DESIGN.md → Search). Renders into [container] (the launcher's search layer,
 * above home and drawer). Each open builds a fresh [SearchWindow]; nothing is kept between opens.
 *
 * Must be constructed during Launcher.onCreate: it registers the Contacts permission request.
 */
class SearchControllerImpl(private val launcher: Launcher, private val container: FrameLayout) : SearchController {

    private var window: SearchWindow? = null
    /** Set when the system stops showing the permission dialog; Allow then opens app settings. */
    private var contactsDeniedForever = false

    private val contactsPermission = launcher.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted && !launcher.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) contactsDeniedForever = true
        window?.onContactsPermissionResult(granted)
    }

    override val isOpen: Boolean get() = window != null

    override fun open(initialQuery: String) {
        val w = window ?: SearchWindow(launcher, container, this).also {
            window = it
            it.show()
        }
        w.setQuery(initialQuery)
    }

    override fun close() {
        window?.dismiss(animated = true)
        window = null
    }

    /** Closes without animation: after launching something or handing a drag to home. */
    internal fun closeNow() {
        window?.dismiss(animated = false)
        window = null
    }

    override fun onBackPressed(): Boolean = false

    internal fun requestContactsPermission() {
        if (contactsDeniedForever) {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", launcher.packageName, null))
            AppActions.startIntent(launcher, intent)
            return
        }
        contactsPermission.launch(Manifest.permission.READ_CONTACTS)
    }
}
