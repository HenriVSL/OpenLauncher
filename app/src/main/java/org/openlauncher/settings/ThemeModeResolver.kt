package org.openlauncher.settings

import org.openlauncher.data.ThemeMode

/** Resolves Style → Mode to light, dark or "let the system decide". Pure for testing. */
object ThemeModeResolver {
    enum class Night { FOLLOW_SYSTEM, LIGHT, DARK }

    /**
     * [wallpaperIsLight] is null when wallpaper colours are unknown (AUTO then follows the system).
     * [nowMinutes], [darkStart] and [darkEnd] are minutes after midnight; the dark window may wrap
     * past midnight.
     */
    fun resolve(mode: ThemeMode, wallpaperIsLight: Boolean?, nowMinutes: Int, darkStart: Int, darkEnd: Int): Night = when (mode) {
        ThemeMode.FOLLOW_SYSTEM -> Night.FOLLOW_SYSTEM
        ThemeMode.LIGHT -> Night.LIGHT
        ThemeMode.DARK -> Night.DARK
        ThemeMode.AUTO -> when (wallpaperIsLight) {
            null -> Night.FOLLOW_SYSTEM
            true -> Night.LIGHT
            false -> Night.DARK
        }
        ThemeMode.SCHEDULE -> if (inWindow(nowMinutes, darkStart, darkEnd)) Night.DARK else Night.LIGHT
    }

    fun inWindow(now: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> now in start until end
        else -> now >= start || now < end
    }

    fun formatMinutes(m: Int): String = String.format(java.util.Locale.US, "%02d:%02d", (m / 60) % 24, m % 60)
}
