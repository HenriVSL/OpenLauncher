package org.openlauncher.actions

import android.view.View
import org.openlauncher.ActionController
import org.openlauncher.Launcher

/** PLACEHOLDER — the settings/actions agent replaces this. */
class ActionControllerImpl(private val launcher: Launcher) : ActionController {
    override fun onGesture(gesture: Gesture, source: View?) = false
    override fun run(value: String, source: View?) = false
}
