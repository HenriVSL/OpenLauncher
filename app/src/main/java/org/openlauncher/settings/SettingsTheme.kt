package org.openlauncher.settings

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import java.util.Calendar

/** Applies Style → Mode to the settings UI (and the action picker) via AppCompatDelegate. */
object SettingsTheme {

    fun nightMode(context: Context): Int {
        val prefs = context.app.prefs
        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val night = ThemeModeResolver.resolve(
            prefs[Prefs.STYLE_MODE],
            if (prefs[Prefs.STYLE_MODE] == org.openlauncher.data.ThemeMode.AUTO) wallpaperIsLight(context) else null,
            now,
            prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_START],
            prefs[SettingsExtraPrefs.STYLE_SCHEDULE_DARK_END],
        )
        return when (night) {
            ThemeModeResolver.Night.FOLLOW_SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            ThemeModeResolver.Night.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            ThemeModeResolver.Night.DARK -> AppCompatDelegate.MODE_NIGHT_YES
        }
    }

    /** Local (per-activity) so the launcher's own windows are untouched. */
    fun applyTo(activity: AppCompatActivity) {
        val mode = nightMode(activity)
        if (activity.delegate.localNightMode != mode) activity.delegate.localNightMode = mode
    }

    fun wallpaperIsLight(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < 27) return null
        val colors: WallpaperColors = runCatching {
            WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        }.getOrNull() ?: return null
        return if (Build.VERSION.SDK_INT >= 31) {
            (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
        } else {
            colors.primaryColor.luminance() > 0.5f
        }
    }
}
