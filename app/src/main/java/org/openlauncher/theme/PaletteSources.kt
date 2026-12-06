package org.openlauncher.theme

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi

/** Reads the platform colour sources: Material You system palettes and wallpaper colours. */
internal object PaletteSources {

    /**
     * The device's Material You palettes (Android 12+): system_accent1/2/3 and system_neutral1/2,
     * shades 0…1000 = tones 100…0. Null below 31 or if the resources cannot be read.
     */
    fun systemPalettes(context: Context): CorePalette? {
        if (Build.VERSION.SDK_INT < 31) return null
        return runCatching { readSystem(context) }.getOrNull()
    }

    @RequiresApi(31)
    private fun readSystem(context: Context): CorePalette {
        val res = context.applicationContext.resources
        fun palette(ids: IntArray): TonalPalette {
            val known = HashMap<Int, Int>()
            ids.forEachIndexed { i, id -> known[CorePalette.SYSTEM_TONES[i]] = res.getColor(id, null) }
            return KeyedPalette(known)
        }
        return CorePalette(
            primary = palette(SystemColorIds.ACCENT1),
            secondary = palette(SystemColorIds.ACCENT2),
            tertiary = palette(SystemColorIds.ACCENT3),
            neutral = palette(SystemColorIds.NEUTRAL1),
            neutralVariant = palette(SystemColorIds.NEUTRAL2),
        )
    }

    fun wallpaperColors(context: Context): WallpaperColors? {
        if (Build.VERSION.SDK_INT < 27) return null
        return runCatching {
            WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        }.getOrNull()
    }

    /** Primary wallpaper colour as a seed, or null when unknown. */
    fun wallpaperSeed(colors: WallpaperColors?): Int? {
        if (colors == null || Build.VERSION.SDK_INT < 27) return null
        return colors.primaryColor.toArgb()
    }

    /**
     * Whether the wallpaper is light (dark text reads well on it): the system's
     * HINT_SUPPORTS_DARK_TEXT on Android 12+, the primary colour's luminance on 8.1–11.
     */
    fun wallpaperLight(colors: WallpaperColors?): Boolean? {
        if (colors == null || Build.VERSION.SDK_INT < 27) return null
        return if (Build.VERSION.SDK_INT >= 31) {
            (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
        } else {
            ThemeModeLogic.isLightColor(colors.primaryColor.toArgb())
        }
    }
}

/** Shade order matches [CorePalette.SYSTEM_TONES] (shades 0, 10, 50, 100 … 1000). */
@RequiresApi(31)
private object SystemColorIds {
    val ACCENT1 = intArrayOf(android.R.color.system_accent1_0, android.R.color.system_accent1_10, android.R.color.system_accent1_50, android.R.color.system_accent1_100, android.R.color.system_accent1_200, android.R.color.system_accent1_300, android.R.color.system_accent1_400, android.R.color.system_accent1_500, android.R.color.system_accent1_600, android.R.color.system_accent1_700, android.R.color.system_accent1_800, android.R.color.system_accent1_900, android.R.color.system_accent1_1000)
    val ACCENT2 = intArrayOf(android.R.color.system_accent2_0, android.R.color.system_accent2_10, android.R.color.system_accent2_50, android.R.color.system_accent2_100, android.R.color.system_accent2_200, android.R.color.system_accent2_300, android.R.color.system_accent2_400, android.R.color.system_accent2_500, android.R.color.system_accent2_600, android.R.color.system_accent2_700, android.R.color.system_accent2_800, android.R.color.system_accent2_900, android.R.color.system_accent2_1000)
    val ACCENT3 = intArrayOf(android.R.color.system_accent3_0, android.R.color.system_accent3_10, android.R.color.system_accent3_50, android.R.color.system_accent3_100, android.R.color.system_accent3_200, android.R.color.system_accent3_300, android.R.color.system_accent3_400, android.R.color.system_accent3_500, android.R.color.system_accent3_600, android.R.color.system_accent3_700, android.R.color.system_accent3_800, android.R.color.system_accent3_900, android.R.color.system_accent3_1000)
    val NEUTRAL1 = intArrayOf(android.R.color.system_neutral1_0, android.R.color.system_neutral1_10, android.R.color.system_neutral1_50, android.R.color.system_neutral1_100, android.R.color.system_neutral1_200, android.R.color.system_neutral1_300, android.R.color.system_neutral1_400, android.R.color.system_neutral1_500, android.R.color.system_neutral1_600, android.R.color.system_neutral1_700, android.R.color.system_neutral1_800, android.R.color.system_neutral1_900, android.R.color.system_neutral1_1000)
    val NEUTRAL2 = intArrayOf(android.R.color.system_neutral2_0, android.R.color.system_neutral2_10, android.R.color.system_neutral2_50, android.R.color.system_neutral2_100, android.R.color.system_neutral2_200, android.R.color.system_neutral2_300, android.R.color.system_neutral2_400, android.R.color.system_neutral2_500, android.R.color.system_neutral2_600, android.R.color.system_neutral2_700, android.R.color.system_neutral2_800, android.R.color.system_neutral2_900, android.R.color.system_neutral2_1000)
}
