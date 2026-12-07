package org.openlauncher.theme

import org.openlauncher.data.ThemeMode
import org.openlauncher.data.TriState
import org.openlauncher.settings.FeedTheme

/**
 * Pure decisions behind Style → Mode, Feed → Theme and Look & feel → Dark icons.
 */
object ThemeModeLogic {

    const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * Whether the launcher uses its dark scheme.
     * [wallpaperLight] is null when wallpaper colours are unknown; AUTO then follows the system.
     * [nowMinutes], [darkStart], [darkEnd] are minutes after local midnight; the dark window may
     * wrap past midnight, and start == end means "never dark".
     */
    fun isDark(mode: ThemeMode, systemDark: Boolean, wallpaperLight: Boolean?, nowMinutes: Int, darkStart: Int, darkEnd: Int): Boolean =
        when (mode) {
            ThemeMode.FOLLOW_SYSTEM -> systemDark
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.AUTO -> wallpaperLight?.not() ?: systemDark
            ThemeMode.SCHEDULE -> inDarkWindow(nowMinutes, darkStart, darkEnd)
        }

    fun inDarkWindow(now: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> now in start until end
        else -> now >= start || now < end
    }

    /**
     * Milliseconds from [nowMsOfDay] (ms after local midnight) to the next schedule boundary, or
     * null when the schedule has none (start == end). Never 0: a boundary at "now" counts as a day away.
     */
    fun millisToNextBoundary(nowMsOfDay: Long, darkStart: Int, darkEnd: Int): Long? {
        if (darkStart == darkEnd) return null
        val now = Math.floorMod(nowMsOfDay, DAY_MS)
        return listOf(darkStart, darkEnd).minOf { b ->
            val d = Math.floorMod(b.toLong() * 60_000 - now, DAY_MS)
            if (d == 0L) DAY_MS else d
        }
    }

    /** Feed → Theme: follow the launcher's mode or force light/dark (also used by the feed search bar). */
    fun feedDark(theme: FeedTheme, launcherDark: Boolean): Boolean = when (theme) {
        FeedTheme.FOLLOW_LAUNCHER -> launcherDark
        FeedTheme.LIGHT -> false
        FeedTheme.DARK -> true
    }

    /**
     * Look & feel → Dark icons on home. True = dark status/navigation bar icons
     * (`isAppearanceLightStatusBars = true`). AUTO uses the wallpaper; unknown → light icons.
     */
    fun darkStatusBarIcons(choice: TriState, wallpaperLight: Boolean?): Boolean = when (choice) {
        TriState.ON -> true
        TriState.OFF -> false
        TriState.AUTO -> wallpaperLight == true
    }

    /** "HH:mm" for a Schedule time stored as minutes after midnight. */
    fun formatMinutes(m: Int): String = String.format(java.util.Locale.US, "%02d:%02d", (m / 60) % 24, m % 60)

    /** Fallback "is the wallpaper light" below Android 12, from its primary colour. */
    fun isLightColor(argb: Int): Boolean = ColorScience.luminance(argb) > 0.5
}
