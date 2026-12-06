package org.openlauncher.popup

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.LayoutItem

/**
 * Stub for widget popup → Custom color: a few fixed swatches stored as [ItemExtras.COLOR]. The
 * widgets package decides how to paint it; the full colour picker belongs to the Style settings.
 */
object WidgetColorDialog {
    private val SWATCHES = listOf(
        R.string.popup_color_white to 0xFFFFFFFF.toInt(),
        R.string.popup_color_black to 0xFF000000.toInt(),
        R.string.popup_color_dark to 0x99000000.toInt(),
        R.string.popup_color_light to 0x99FFFFFF.toInt(),
        R.string.popup_color_transparent to 0x00000000,
    )

    fun show(launcher: Launcher, item: LayoutItem) {
        val names = arrayOf(launcher.getString(R.string.popup_color_default)) + SWATCHES.map { launcher.getString(it.first) }
        MaterialAlertDialogBuilder(launcher)
            .setTitle(R.string.popup_custom_color)
            .setItems(names) { _, which ->
                val current = launcher.app.layout.get(item.id) ?: return@setItems
                val color = if (which == 0) null else SWATCHES[which - 1].second
                launcher.app.layout.update(ItemExtras.put(current, ItemExtras.COLOR, color))
            }
            .show()
    }
}
