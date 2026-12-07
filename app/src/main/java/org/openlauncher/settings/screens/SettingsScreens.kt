package org.openlauncher.settings.screens

import androidx.fragment.app.Fragment
import org.openlauncher.R
import org.openlauncher.settings.framework.ScreenScope

/** A navigable settings screen: either declarative rows ([build]) or a custom [fragment]. */
class Screen(
    val id: String,
    val title: Int,
    val fragment: (() -> Fragment)? = null,
    val build: (ScreenScope.() -> Unit)? = null,
)

/**
 * Registry of every settings screen. The ids are public: open one directly with
 * `SettingsActivity.intent(context, SettingsScreens.SEARCHBAR_DESKTOP)` (e.g. from the desktop
 * search bar's "Widget settings" popup item).
 */
object SettingsScreens {
    const val ROOT = "root"
    const val HOME = "home"
    const val DOCK = "dock"
    const val HOME_ADVANCED = "home_advanced"
    const val DRAWER = "drawer"
    const val HIDDEN_APPS = "hidden_apps"
    const val FOLDERS = "folders"
    const val SEARCH = "search"
    const val SEARCH_PROVIDERS = "search_providers"
    const val SEARCHBAR_DESKTOP = "searchbar_desktop"
    const val SEARCHBAR_DRAWER = "searchbar_drawer"
    const val SEARCHBAR_FEED = "searchbar_feed"
    const val CARDS = "cards"
    const val LOOK_FEEL = "look_feel"
    const val POPUP_MENU = "popup_menu"
    const val GESTURES = "gestures"
    const val FEED = "feed"
    const val INTEGRATIONS = "integrations"
    const val BADGES = "badges"
    const val BACKUP = "backup"
    const val ABOUT = "about"
    const val FAQ = "faq"
    const val SUPPORT = "support"
    /** Style colour pages: "style_" + StyleSurface.key, e.g. "style_drawer". */
    const val STYLE_PREFIX = "style_"

    private val screens: Map<String, Screen> by lazy {
        (listOf(Screen(ROOT, R.string.settings_title, build = { RootScreen.build(this) })) +
            SettingsTabScreens.all + StyleTabScreens.all + ExtraScreens.all).associateBy { it.id }
    }

    fun get(id: String): Screen? = screens[id]
}

private object RootScreen {
    fun build(s: ScreenScope) {
        s.tabs(
            "root",
            R.string.settings_tab_settings to { SettingsTabScreens.root(this) },
            R.string.settings_tab_style to { StyleTabScreens.root(this) },
        )
    }
}
