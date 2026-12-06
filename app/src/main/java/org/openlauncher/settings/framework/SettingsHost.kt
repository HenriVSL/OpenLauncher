package org.openlauncher.settings.framework

import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatActivity

/** What settings rows and screens need from the hosting activity. */
interface SettingsHost {
    val prefs: SharedPreferences
    val activity: AppCompatActivity
    /** Selected tab per tabbed row, kept across recreation. */
    val tabState: MutableMap<String, Int>

    /** Navigates to a registered screen (see SettingsScreens). */
    fun open(screenId: String)

    /** Opens the ActionPickerActivity; [onPicked] gets the stored value and its label. */
    fun pickAction(title: CharSequence, onPicked: (value: String, label: String) -> Unit)

    fun requestPermission(permission: String, onResult: (granted: Boolean) -> Unit)
}
