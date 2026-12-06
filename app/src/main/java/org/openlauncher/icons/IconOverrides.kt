package org.openlauncher.icons

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.openlauncher.model.AppKey

/**
 * Per-app icon and label overrides set from the drawer's Edit dialog (apps that have no layout
 * item). Keyed by [AppKey.flatten]. Icon values use the same references as LayoutItem.customIcon.
 * Label: absent = app label, "" = hide the label.
 */
class IconOverrides(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    /** Bumps on every change so drawer/search can rebind. */
    val version: StateFlow<Int> = _version

    fun icon(key: AppKey): String? = sp.getString(ICON + key.flatten(), null)
    fun label(key: AppKey): String? = sp.getString(LABEL + key.flatten(), null)

    fun set(key: AppKey, icon: String?, label: String?) {
        sp.edit().apply {
            if (icon == null) remove(ICON + key.flatten()) else putString(ICON + key.flatten(), icon)
            if (label == null) remove(LABEL + key.flatten()) else putString(LABEL + key.flatten(), label)
        }.apply()
        _version.value++
    }

    /** Tells observers the file was rewritten underneath (backup restore, reset). */
    fun reloaded() {
        _version.value++
    }

    companion object {
        const val FILE = "openlauncher_icons"
        private const val ICON = "icon:"
        private const val LABEL = "label:"
    }
}
