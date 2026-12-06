package org.openlauncher.actions

import android.app.Activity
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/**
 * PLACEHOLDER — the settings/actions agent replaces this with the full-screen picker
 * (Apps / Launcher / Shortcuts tabs).
 *
 * Contract: start it for a result; on success it returns RESULT_OK with
 * [EXTRA_VALUE] = an action value as documented on [LauncherAction] and [EXTRA_LABEL] = a
 * human-readable label. Pass [EXTRA_TITLE] to set the screen title.
 */
class ActionPickerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    companion object {
        const val EXTRA_VALUE = "org.openlauncher.extra.ACTION_VALUE"
        const val EXTRA_LABEL = "org.openlauncher.extra.ACTION_LABEL"
        const val EXTRA_TITLE = "org.openlauncher.extra.TITLE"
    }
}
