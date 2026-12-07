package org.openlauncher.settings.screens

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.openlauncher.BuildConfig
import org.openlauncher.R
import org.openlauncher.actions.ActionLabels
import org.openlauncher.actions.Gesture
import org.openlauncher.actions.GestureBindings
import org.openlauncher.app
import org.openlauncher.data.IconShape
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.icons.IconsExtraPrefs
import org.openlauncher.notifications.NotificationAccess
import org.openlauncher.notifications.TestNotification
import org.openlauncher.settings.HideAppsFragment
import org.openlauncher.settings.SearchProviderList
import org.openlauncher.settings.SearchProvidersFragment
import org.openlauncher.settings.SettingsActivity
import org.openlauncher.settings.SettingsExtraPrefs
import org.openlauncher.settings.StyleSurface
import org.openlauncher.settings.framework.ScreenScope
import org.openlauncher.settings.framework.SettingsHost
import org.openlauncher.settings.framework.enabledWhen
import org.openlauncher.settings.framework.visibleWhen
import org.openlauncher.settings.screens.SettingsScreens as S

/** The Settings (behaviour) tab and every screen under it. */
object SettingsTabScreens {

    fun root(s: ScreenScope) = with(s) {
        add(ExtraHomeResetBannerRow())
        nav(R.string.settings_home_screen, S.HOME) { it.getString(R.string.settings_home_screen_summary) }
        nav(R.string.settings_app_drawer, S.DRAWER) { it.getString(R.string.settings_app_drawer_summary) }
        nav(R.string.settings_folders, S.FOLDERS) { it.getString(R.string.settings_folders_summary) }
        nav(R.string.settings_search, S.SEARCH) { it.getString(R.string.settings_search_summary) }
        nav(R.string.settings_look_feel, S.LOOK_FEEL) { it.getString(R.string.settings_look_feel_summary) }
        nav(R.string.settings_gestures, S.GESTURES) { it.getString(R.string.settings_gestures_summary) }
        nav(R.string.settings_feed, S.FEED) { it.getString(R.string.settings_feed_summary) }
        nav(R.string.settings_integrations, S.INTEGRATIONS) { it.getString(R.string.settings_integrations_summary) }
        nav(R.string.settings_badges, S.BADGES) { it.getString(R.string.settings_badges_summary) }
        nav(R.string.settings_backup, S.BACKUP) { it.getString(R.string.settings_backup_summary) }
        divider()
        action(R.string.settings_default_launcher, { if (isDefaultLauncher(it)) it.getString(R.string.settings_default_launcher_yes) else it.getString(R.string.settings_default_launcher_no) }) {
            selectDefaultLauncher(it)
        }
        nav(R.string.settings_about, S.ABOUT) { it.getString(R.string.settings_about_summary, BuildConfig.VERSION_NAME) }
        nav(R.string.settings_faq, S.FAQ) { it.getString(R.string.settings_faq_summary) }
        nav(R.string.settings_support, S.SUPPORT) { it.getString(R.string.settings_support_summary) }
    }

    val all: List<Screen> = listOf(
        Screen(S.HOME, R.string.settings_home_screen, build = { home() }),
        Screen(S.DOCK, R.string.settings_dock, build = { dock() }),
        Screen(S.HOME_ADVANCED, R.string.settings_advanced, build = { homeAdvanced() }),
        Screen(S.DRAWER, R.string.settings_app_drawer, build = { drawer() }),
        Screen(S.HIDDEN_APPS, R.string.settings_hide_apps, fragment = { HideAppsFragment() }),
        Screen(S.FOLDERS, R.string.settings_folders, build = { folders() }),
        Screen(S.SEARCH, R.string.settings_search, build = { search() }),
        Screen(S.SEARCH_PROVIDERS, R.string.settings_search_providers, fragment = { SearchProvidersFragment() }),
        Screen(S.SEARCHBAR_DESKTOP, R.string.settings_searchbar_desktop, build = { searchBar(Bar.DESKTOP) }),
        Screen(S.SEARCHBAR_DRAWER, R.string.settings_searchbar_drawer, build = { searchBar(Bar.DRAWER) }),
        Screen(S.SEARCHBAR_FEED, R.string.settings_searchbar_feed, build = { searchBar(Bar.FEED) }),
        Screen(S.LOOK_FEEL, R.string.settings_look_feel, build = { lookFeel() }),
        Screen(S.POPUP_MENU, R.string.settings_popup_menu, build = { popupMenu() }),
        Screen(S.GESTURES, R.string.settings_gestures, build = { gestures() }),
        Screen(S.FEED, R.string.settings_feed, build = { feed() }),
        Screen(S.INTEGRATIONS, R.string.settings_integrations, fragment = { org.openlauncher.integrations.IntegrationsSettingsFragment() }),
        Screen(S.BADGES, R.string.settings_badges, build = { badges() }),
        Screen(S.BACKUP, R.string.settings_backup, build = { backup() }),
        Screen(S.ABOUT, R.string.settings_about, build = { about() }),
        Screen(S.FAQ, R.string.settings_faq, build = { faq() }),
        Screen(S.SUPPORT, R.string.settings_support, build = { support() }),
    )

    // ---- Home screen ----

    private fun ScreenScope.home() {
        val preview = add(IconPreviewRow(Prefs.HOME_ICON_SIZE, Prefs.HOME_LABELS))
        percent(Prefs.HOME_ICON_SIZE, R.string.settings_icon_size, 50, 200).onLive = preview::setLive
        switch(Prefs.HOME_LABELS, R.string.settings_label)
        grid(Prefs.HOME_ROWS, Prefs.HOME_COLUMNS, R.string.settings_desktop_grid, 3..12, 3..10)
        switch(Prefs.HOME_SUBGRID, R.string.settings_subgrid, R.string.settings_subgrid_summary)
        padding(Prefs.HOME_PADDING_H, Prefs.HOME_PADDING_V, R.string.settings_padding, Prefs.HOME_ROWS, Prefs.HOME_COLUMNS)
        choice(Prefs.HOME_SEARCH_PLACEMENT, R.string.settings_search_bar_placement, R.array.settings_search_placement_entries)
        nav(R.string.settings_searchbar_desktop, S.SEARCHBAR_DESKTOP)
        dpSlider(Prefs.HOME_WIDGET_RADIUS, R.string.settings_widget_radius, 32)
        choice(Prefs.HOME_PAGE_INDICATOR, R.string.settings_page_indicator, R.array.settings_page_indicator_entries)
        nav(R.string.settings_dock, S.DOCK) { it.getString(if (it.app.prefs[Prefs.DOCK_ENABLED]) R.string.settings_on else R.string.settings_off) }

        header(R.string.settings_pages_scrolling)
        choice(Prefs.HOME_WALLPAPER_SCROLL, R.string.settings_wallpaper_scrolling, R.array.settings_wallpaper_scroll_entries)
        choice(Prefs.HOME_TRANSITION, R.string.settings_transition_effect, R.array.settings_transition_entries)
        switch(Prefs.HOME_INFINITE_SCROLL, R.string.settings_infinite_scroll, R.string.settings_infinite_scroll_summary)
        info { it.getString(R.string.settings_default_page_info, it.app.prefs[Prefs.HOME_DEFAULT_PAGE] + 1) }

        header(R.string.settings_new_apps)
        switch(Prefs.HOME_ADD_NEW_APPS, R.string.settings_add_new_apps, R.string.settings_add_new_apps_summary)

        nav(R.string.settings_advanced, S.HOME_ADVANCED)
    }

    private fun ScreenScope.homeAdvanced() {
        switch(Prefs.HOME_LOCK_LAYOUT, R.string.settings_lock_layout, R.string.settings_lock_layout_summary)
        switch(Prefs.HOME_SHOW_SHADOW, R.string.settings_show_shadow, R.string.settings_show_shadow_summary)
        switch(Prefs.HOME_WIDGET_OVERLAP, R.string.settings_widget_overlap, R.string.settings_widget_overlap_summary)
        switch(Prefs.HOME_OVERLAP_PLACING, R.string.settings_overlap_placing, R.string.settings_overlap_placing_summary)
        val zoom = org.openlauncher.home.WallpaperZoom.supported
        switch(Prefs.HOME_WALLPAPER_ZOOM, R.string.settings_wallpaper_zoom, if (zoom) R.string.settings_wallpaper_zoom_summary else R.string.settings_wallpaper_zoom_unavailable)
            .enabledWhen { zoom }
    }

    private fun ScreenScope.dock() {
        val on = { prefs[Prefs.DOCK_ENABLED] }
        switch(Prefs.DOCK_ENABLED, R.string.settings_enable)
        val preview = add(IconPreviewRow(Prefs.DOCK_ICON_SIZE, Prefs.DOCK_LABELS, matchPref = Prefs.HOME_ICON_SIZE, count = 5)).enabledWhen(on)
        percent(Prefs.DOCK_ICON_SIZE, R.string.settings_icon_size, 50, 200, matchPref = Prefs.HOME_ICON_SIZE).enabledWhen(on).onLive = preview::setLive
        switch(Prefs.DOCK_LABELS, R.string.settings_label).enabledWhen(on)
        padding(Prefs.DOCK_PADDING_H, Prefs.DOCK_PADDING_V, R.string.settings_padding, Prefs.HOME_ROWS, Prefs.HOME_COLUMNS).enabledWhen(on)

        header(R.string.settings_dock_background)
        val bg = { on() && prefs[Prefs.DOCK_BACKGROUND] }
        switch(Prefs.DOCK_BACKGROUND, R.string.settings_dock_background).enabledWhen(on)
        color(Prefs.DOCK_BG_COLOR, R.string.settings_color, allowAlpha = true, allowSystem = false).enabledWhen(bg)
        percent(Prefs.DOCK_BG_PADDING_PCT, R.string.settings_dock_bg_padding, 0, 50).enabledWhen(bg)
        dpSlider(Prefs.DOCK_BG_RADIUS_TL, R.string.settings_radius_tl, 48).enabledWhen(bg)
        dpSlider(Prefs.DOCK_BG_RADIUS_TR, R.string.settings_radius_tr, 48).enabledWhen(bg)
        dpSlider(Prefs.DOCK_BG_RADIUS_BL, R.string.settings_radius_bl, 48).enabledWhen(bg)
        dpSlider(Prefs.DOCK_BG_RADIUS_BR, R.string.settings_radius_br, 48).enabledWhen(bg)
        switch(Prefs.DOCK_BG_BEHIND_NAV, R.string.settings_dock_behind_nav).enabledWhen(bg)

        header(R.string.settings_dock_pages_header)
        slider(Prefs.DOCK_ICONS, R.string.settings_dock_icons, 2, 9).enabledWhen(on)
        slider(Prefs.DOCK_PAGES, R.string.settings_dock_pages, 1, 5).enabledWhen(on)
        switch(Prefs.DOCK_INFINITE_SCROLL, R.string.settings_infinite_scroll).enabledWhen { on() && prefs[Prefs.DOCK_PAGES] > 1 }

        header(R.string.settings_advanced)
        switch(Prefs.DOCK_OVERLAY, R.string.settings_dock_overlay, R.string.settings_dock_overlay_summary).enabledWhen(on)
        switch(Prefs.DOCK_AUTO_CLOSE, R.string.settings_auto_close, R.string.settings_dock_auto_close_summary).enabledWhen { on() && prefs[Prefs.DOCK_OVERLAY] }
        switch(Prefs.DOCK_REMEMBER_POSITION, R.string.settings_remember_position, R.string.settings_dock_remember_summary).enabledWhen(on)
    }

    // ---- App drawer ----

    private fun ScreenScope.drawer() {
        val preview = add(IconPreviewRow(Prefs.DRAWER_ICON_SIZE, Prefs.DRAWER_LABELS, matchPref = Prefs.HOME_ICON_SIZE, count = 5))
        percent(Prefs.DRAWER_ICON_SIZE, R.string.settings_icon_size, 50, 200, matchPref = Prefs.HOME_ICON_SIZE).onLive = preview::setLive
        switch(Prefs.DRAWER_LABELS, R.string.settings_label)
        grid(Prefs.DRAWER_ROWS, Prefs.DRAWER_COLUMNS, R.string.settings_drawer_grid, 3..12, 3..10)
        choice(Prefs.DRAWER_STYLE, R.string.settings_drawer_style, R.array.settings_drawer_style_entries)
        choice(Prefs.DRAWER_TRANSITION, R.string.settings_transition_animation, R.array.settings_drawer_transition_entries)
        choice(Prefs.DRAWER_SEARCH_PLACEMENT, R.string.settings_search_bar_placement, R.array.settings_bar_placement_entries)
        choice(Prefs.DRAWER_TAB_PLACEMENT, R.string.settings_tab_bar_placement, R.array.settings_bar_placement_entries)
        nav(R.string.settings_colors, S.STYLE_PREFIX + StyleSurface.DRAWER.key)
        nav(R.string.settings_searchbar_drawer, S.SEARCHBAR_DRAWER)

        header(R.string.settings_content_rows)
        switch(Prefs.DRAWER_FREQUENT_APPS, R.string.settings_frequent_apps, R.string.settings_frequent_apps_summary)
        switch(Prefs.DRAWER_FREQUENT_SHORTCUTS, R.string.settings_frequent_shortcuts)
        switch(Prefs.DRAWER_FOLDERS_FIRST, R.string.settings_folders_first)
        switch(Prefs.DRAWER_WORK_TAB, R.string.settings_work_tab)

        header(R.string.settings_opening)
        nav(R.string.settings_open_drawer, S.GESTURES) { ActionLabels.label(it, it.app.prefs[Prefs.GESTURE_SWIPE_UP]).let { l -> it.getString(R.string.settings_open_drawer_summary, l) } }
        switch(Prefs.DRAWER_PULL_TO_SEARCH, R.string.settings_pull_to_search, R.string.settings_pull_to_search_summary)
        switch(Prefs.DRAWER_SHOW_KEYBOARD, R.string.settings_show_keyboard)
        switch(Prefs.DRAWER_FAST_SCROLLBAR, R.string.settings_fast_scrollbar)

        header(R.string.settings_hiding_apps)
        nav(R.string.settings_hide_apps, S.HIDDEN_APPS) {
            val n = it.app.hiddenApps.hidden.value.size
            it.resources.getQuantityString(R.plurals.settings_hidden_count, n, n)
        }
        nav(R.string.extra_groups_title, ExtraScreens.DRAWER_GROUPS) { ExtraScreens.groupsSummary(it) }

        header(R.string.settings_advanced)
        switch(Prefs.DRAWER_AUTO_CLOSE, R.string.settings_auto_close, R.string.settings_drawer_auto_close_summary)
        switch(Prefs.DRAWER_REMEMBER_POSITION, R.string.settings_remember_position, R.string.settings_drawer_remember_summary)
    }

    // ---- Folders ----

    private fun ScreenScope.folders() {
        header(R.string.settings_folder_window)
        val preview = add(FolderPreviewRow())
        percent(Prefs.FOLDER_ICON_SIZE, R.string.settings_icon_size, 50, 200, matchPref = Prefs.HOME_ICON_SIZE).onLive = preview::setLive
        switch(Prefs.FOLDER_LABELS, R.string.settings_label)
        nav(R.string.settings_colors, S.STYLE_PREFIX + StyleSurface.FOLDER.key)
        choice(Prefs.FOLDER_MODE, R.string.settings_mode, R.array.settings_folder_mode_entries)
        switch(Prefs.FOLDER_SHADOW, R.string.settings_shadow)
        dpSlider(Prefs.FOLDER_RADIUS, R.string.settings_corner_radius, 48)
        switch(Prefs.FOLDER_SHOW_NAME, R.string.settings_show_folder_name)
        grid(Prefs.FOLDER_GRID_ROWS, Prefs.FOLDER_GRID_COLUMNS, R.string.settings_grid, 1..8, 1..8, allowAuto = true)
        choice(Prefs.FOLDER_SCROLL, R.string.settings_scroll_direction, R.array.settings_scroll_entries)

        header(R.string.settings_folder_icon)
        choice(Prefs.FOLDER_ICON_LAYOUT, R.string.settings_folder_icon_layout, R.array.settings_folder_icon_layout_entries)
        choice(
            Prefs.FOLDER_ICON_SHAPE, R.string.settings_background_shape, R.array.settings_icon_shape_entries,
            only = listOf(IconShape.ADAPTIVE, IconShape.ROUND, IconShape.ROUNDED_SQUARE, IconShape.SQUIRCLE, IconShape.FLOWER, IconShape.PLATFORM),
            more = MORE_SHAPES, moreLabel = R.string.settings_more_shapes,
        )
        switch(Prefs.FOLDER_CLIP, R.string.settings_folder_clip)
        switch(Prefs.FOLDER_OUTLINE, R.string.settings_folder_outline)
        switch(Prefs.FOLDER_MATCH_WINDOW, R.string.settings_folder_match_window)
    }

    // ---- Search ----

    private fun ScreenScope.search() {
        add(ExtraSearchPreviewRow())
        header(R.string.settings_search_window)
        choice(Prefs.SEARCH_MODE, R.string.settings_mode, R.array.settings_search_mode_entries)
        switch(Prefs.SEARCH_APPS_ONE_ROW, R.string.settings_apps_one_row)
        switch(Prefs.SEARCH_MICRORESULTS, R.string.settings_microresults, R.string.settings_microresults_summary)
        switch(Prefs.SEARCH_FOLDERS, R.string.settings_search_folders)
        switch(Prefs.SEARCH_CONTACTS, R.string.settings_contact_search, R.string.settings_contact_search_summary) { next, commit ->
            if (!next) commit()
            else host.requestPermission(Manifest.permission.READ_CONTACTS) { granted -> if (granted) commit() }
        }
        switch(Prefs.SEARCH_CONTACT_CARD, R.string.settings_contact_card).enabledWhen { prefs[Prefs.SEARCH_CONTACTS] }
        choice(Prefs.SEARCH_WEB_SUGGESTIONS, R.string.settings_web_suggestions, R.array.settings_web_suggestions_entries)
        nav(R.string.settings_search_providers, S.SEARCH_PROVIDERS) { ctx ->
            SearchProviderList.parse(ctx.app.prefs[Prefs.SEARCH_PROVIDERS]).joinToString(", ") { providerLabel(ctx, it) }
        }
        switch(Prefs.SEARCH_RECENT_SHORTCUTS, R.string.settings_recent_shortcuts)
        switch(Prefs.SEARCH_PRIVATE_KEYBOARD, R.string.settings_private_keyboard, R.string.settings_private_keyboard_summary)

        header(R.string.settings_search_bars)
        nav(R.string.settings_searchbar_desktop, S.SEARCHBAR_DESKTOP)
        nav(R.string.settings_searchbar_drawer, S.SEARCHBAR_DRAWER)
        nav(R.string.settings_searchbar_feed, S.SEARCHBAR_FEED)
    }

    fun providerLabel(ctx: Context, id: String): String {
        if (id.startsWith(org.openlauncher.search.logic.SearchProviders.CUSTOM_PREFIX)) {
            return org.openlauncher.search.SearchExtraPrefs.customProviders(ctx.app.prefs).firstOrNull { it.id == id }?.name ?: id
        }
        val i = SearchProviderList.BUILT_IN.indexOf(id)
        return ctx.resources.getStringArray(R.array.settings_provider_names).getOrNull(i) ?: id
    }

    private enum class Bar { DESKTOP, DRAWER, FEED }

    private fun ScreenScope.searchBar(bar: Bar) {
        val x = SettingsExtraPrefs
        val (surface, radius, icon, logo, iface) = when (bar) {
            Bar.DESKTOP -> Quint(StyleSurface.SEARCHBAR_DESKTOP, Prefs.SEARCHBAR_RADIUS, Prefs.SEARCHBAR_RIGHT_ICON, x.SEARCHBAR_DESKTOP_LOGO, x.SEARCHBAR_DESKTOP_INTERFACE)
            Bar.DRAWER -> Quint(StyleSurface.SEARCHBAR_DRAWER, x.SEARCHBAR_DRAWER_RADIUS, x.SEARCHBAR_DRAWER_RIGHT_ICON, x.SEARCHBAR_DRAWER_LOGO, x.SEARCHBAR_DRAWER_INTERFACE)
            Bar.FEED -> Quint(StyleSurface.SEARCHBAR_FEED, x.SEARCHBAR_FEED_RADIUS, x.SEARCHBAR_FEED_RIGHT_ICON, x.SEARCHBAR_FEED_LOGO, x.SEARCHBAR_FEED_INTERFACE)
        }
        nav(R.string.settings_colors, S.STYLE_PREFIX + surface.key)
        dpSlider(radius, R.string.settings_corner_radius, 32)
        choice(logo, R.string.settings_searchbar_logo, R.array.settings_searchbar_logo_entries)
        choice(icon, R.string.settings_searchbar_right_icon, R.array.settings_searchbar_right_icon_entries)
        choice(iface, R.string.settings_search_interface, R.array.settings_search_interface_entries)
    }

    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    // ---- Look & feel ----

    private fun ScreenScope.lookFeel() {
        header(R.string.settings_icon_style)
        add(iconStylePreview(ctx, Prefs.HOME_ICON_SIZE, Prefs.HOME_LABELS))
        action(R.string.settings_icon_theme, { iconPackLabel(it) }) { pickIconPack(it) }
        choice(
            Prefs.ICON_SHAPE, R.string.settings_icon_shape, R.array.settings_icon_shape_entries,
            only = listOf(IconShape.ROUND, IconShape.ROUNDED_SQUARE, IconShape.SQUIRCLE, IconShape.FLOWER, IconShape.CUSTOM),
            more = MORE_SHAPES, moreLabel = R.string.settings_more_shapes,
        )
        // Percent of half the icon side: 0 = square, 100 = circle (what IconCache and folders read).
        percent(IconsExtraPrefs.CUSTOM_RADIUS, R.string.settings_icon_corner_radius, 0, 100, 1)
            .visibleWhen { prefs[Prefs.ICON_SHAPE] == IconShape.CUSTOM }
        switch(Prefs.ICON_RESHAPE_LEGACY, R.string.settings_reshape_legacy, R.string.settings_reshape_legacy_summary)
        switch(Prefs.ICON_ADAPTIVE_ANIM, R.string.settings_adaptive_anim, R.string.settings_adaptive_anim_summary)
        switch(Prefs.ICON_SHADOW, R.string.settings_shadow)
        switch(Prefs.ICON_LEGACY_71, R.string.settings_legacy_71, R.string.settings_legacy_71_summary)

        header(R.string.settings_general)
        switch(Prefs.LF_ALLOW_ROTATION, R.string.settings_allow_rotation)
        choice(Prefs.LF_APP_ANIMATION, R.string.settings_app_animation, R.array.settings_app_animation_entries)
        nav(R.string.settings_popup_menu, S.POPUP_MENU)

        header(R.string.settings_drag_drop)
        switch(Prefs.LF_DROP_TARGETS, R.string.settings_drop_targets, R.string.settings_drop_targets_summary)
        switch(Prefs.LF_UNDO_BAR, R.string.settings_undo_bar)
        switch(Prefs.LF_DISABLE_ANIMATIONS, R.string.settings_disable_animations)

        header(R.string.settings_notification_bar)
        switch(Prefs.LF_SHOW_STATUS_BAR, R.string.settings_show_status_bar)
        switch(Prefs.LF_TRANSPARENT_STATUS, R.string.settings_transparent_status).enabledWhen { prefs[Prefs.LF_SHOW_STATUS_BAR] }
        switch(Prefs.LF_TRANSPARENT_NAV, R.string.settings_transparent_nav)
        choice(Prefs.LF_DARK_ICONS, R.string.settings_dark_icons, R.array.settings_tristate_entries)
    }

    /** Icon shapes offered under "More shapes" (Look & feel and folder background). */
    private val MORE_SHAPES = listOf(IconShape.TEARDROP, IconShape.HEXAGON, IconShape.PEBBLE, IconShape.CYLINDER, IconShape.SQUARE)

    private val ICON_PACK_ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme")

    private fun iconPacks(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        return ICON_PACK_ACTIONS.flatMap { pm.queryIntentActivities(Intent(it), 0) }
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    private fun iconPackLabel(ctx: Context): String {
        val pkg = ctx.app.prefs[Prefs.ICON_PACK]
        if (pkg.isEmpty()) return ctx.getString(R.string.settings_icon_theme_system)
        return runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    private fun pickIconPack(host: SettingsHost) {
        val ctx = host.activity
        val packs = listOf("" to ctx.getString(R.string.settings_icon_theme_system)) + iconPacks(ctx)
        val current = packs.indexOfFirst { it.first == host.prefs[Prefs.ICON_PACK] }
        val b = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.settings_icon_theme)
            .setSingleChoiceItems(packs.map { it.second }.toTypedArray(), current) { d, which ->
                host.prefs.set(Prefs.ICON_PACK, packs[which].first)
                d.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
        if (packs.size == 1) b.setMessage(R.string.settings_icon_theme_none)
        b.show()
    }

    private fun ScreenScope.popupMenu() {
        tabs(
            "popup",
            R.string.settings_tab_home to {
                header(R.string.settings_popup_sections)
                switch(Prefs.BADGES_IN_POPUP, R.string.settings_popup_notifications)
                switch(SettingsExtraPrefs.POPUP_HOME_SHORTCUTS, R.string.settings_popup_shortcuts)
                header(R.string.settings_popup_actions)
                info(R.string.settings_popup_always)
                switch(Prefs.POPUP_HOME_UNINSTALL, R.string.settings_popup_uninstall)
                switch(Prefs.POPUP_HOME_PLAY_STORE, R.string.settings_popup_play_store)
                switch(Prefs.POPUP_HOME_CLOSE_APP, R.string.settings_popup_close_app)
                switch(Prefs.POPUP_HOME_RELAUNCH, R.string.settings_popup_relaunch)
                switch(Prefs.POPUP_HOME_SAVE_APK, R.string.settings_popup_save_apk)
                switch(Prefs.POPUP_HOME_HIDE, R.string.settings_popup_hide)
            },
            R.string.settings_tab_drawer to {
                header(R.string.settings_popup_sections)
                switch(SettingsExtraPrefs.POPUP_DRAWER_NOTIFICATIONS, R.string.settings_popup_notifications)
                switch(SettingsExtraPrefs.POPUP_DRAWER_SHORTCUTS, R.string.settings_popup_shortcuts)
                header(R.string.settings_popup_actions)
                info(R.string.settings_popup_always)
                switch(Prefs.POPUP_DRAWER_UNINSTALL, R.string.settings_popup_uninstall)
                switch(Prefs.POPUP_DRAWER_PLAY_STORE, R.string.settings_popup_play_store)
                switch(Prefs.POPUP_DRAWER_CLOSE_APP, R.string.settings_popup_close_app)
                switch(Prefs.POPUP_DRAWER_RELAUNCH, R.string.settings_popup_relaunch)
                switch(Prefs.POPUP_DRAWER_SAVE_APK, R.string.settings_popup_save_apk)
                switch(Prefs.POPUP_DRAWER_HIDE, R.string.settings_popup_hide)
            },
        )
        header(R.string.settings_popup_style)
        nav(R.string.settings_colors, S.STYLE_PREFIX + StyleSurface.POPUP.key)
        switch(Prefs.POPUP_CARD_BACKGROUND, R.string.settings_popup_card_background)
        switch(Prefs.POPUP_GROUP_SHORTCUTS, R.string.settings_popup_group_shortcuts)
        dpSlider(Prefs.POPUP_RADIUS, R.string.settings_corner_radius, 32)
    }

    // ---- Gestures & inputs ----

    private fun ScreenScope.gestures() {
        header(R.string.settings_home_button)
        gestureRow(Gesture.HOME_BUTTON)
        switch(Prefs.GESTURE_HOME_MAIN_PAGE_ONLY, R.string.settings_main_page_only, R.string.settings_main_page_only_summary)
        header(R.string.settings_gestures_header)
        for (g in Gesture.entries) {
            if (g == Gesture.HOME_BUTTON) continue
            gestureRow(g)
            if (g == Gesture.SWIPE_DOWN) {
                switch(Prefs.GESTURE_SWIPE_DOWN_HAPTIC, R.string.settings_haptic_feedback)
                    .enabledWhen { prefs[Prefs.GESTURE_SWIPE_DOWN] != "none" }
            }
        }
        info(R.string.settings_gestures_info)
    }

    private fun ScreenScope.gestureRow(g: Gesture) {
        val pref = GestureBindings.prefFor(g)
        val title = ActionLabels.gestureLabelRes(g)
        action(title, { ActionLabels.label(it, it.app.prefs[pref]) }) { host ->
            host.pickAction(host.activity.getString(title)) { value, _ -> host.prefs.set(pref, value) }
        }
    }

    // ---- Feed ----

    private fun ScreenScope.feed() {
        val on = { prefs[Prefs.FEED_ENABLED] }
        switch(Prefs.FEED_ENABLED, R.string.settings_feed_show, R.string.settings_feed_show_summary)
        nav(R.string.settings_colors, S.STYLE_PREFIX + StyleSurface.FEED.key).enabledWhen(on)
        val bar = { on() && prefs[Prefs.FEED_SEARCH_BAR] }
        switch(Prefs.FEED_SEARCH_BAR, R.string.settings_feed_search_bar, R.string.settings_feed_search_bar_summary).enabledWhen(on)
        nav(R.string.settings_searchbar_feed, S.SEARCHBAR_FEED).enabledWhen(bar)
        switch(Prefs.FEED_SHOW_KEYBOARD, R.string.settings_show_keyboard, R.string.settings_feed_show_keyboard_summary).enabledWhen(bar)
        dpSlider(Prefs.FEED_WIDGET_SPACING, R.string.settings_feed_widget_spacing, 32).enabledWhen(on)
        nav(R.string.settings_widget_radius, S.HOME) {
            it.getString(R.string.settings_feed_widget_radius_summary, it.app.prefs[Prefs.HOME_WIDGET_RADIUS])
        }.enabledWhen(on)
        choice(SettingsExtraPrefs.FEED_TRANSITION, R.string.settings_transition_animation, R.array.settings_feed_transition_entries).enabledWhen(on)
        choice(SettingsExtraPrefs.FEED_THEME, R.string.settings_feed_theme, R.array.settings_feed_theme_entries).enabledWhen(on)
        header(R.string.settings_advanced)
        switch(Prefs.FEED_EDGE_SWIPE, R.string.settings_feed_edge_swipe, R.string.settings_feed_edge_swipe_summary).enabledWhen(on)
    }

    // ---- Notification badges ----

    private fun ScreenScope.badges() {
        val on = { prefs[Prefs.BADGES_ENABLED] }
        switch(Prefs.BADGES_ENABLED, R.string.settings_badges, R.string.settings_badges_enable_summary) { next, commit ->
            commit()
            if (next && !hasListenerAccess(host.activity)) openListenerSettings(host)
        }
        action(R.string.settings_badges_access, {
            it.getString(if (hasListenerAccess(it)) R.string.settings_badges_access_granted else R.string.settings_badges_access_missing)
        }) { openListenerSettings(it) }.visibleWhen(on)
        choice(Prefs.BADGES_STYLE, R.string.settings_badges_style, R.array.settings_badge_style_entries).enabledWhen(on)
        choice(Prefs.BADGES_SIZE, R.string.settings_badges_size, R.array.settings_badge_size_entries).enabledWhen(on)
        switch(Prefs.BADGES_IN_POPUP, R.string.settings_popup_notifications, R.string.settings_badges_in_popup_summary).enabledWhen(on)
        action(R.string.settings_badges_test, { it.getString(R.string.settings_badges_test_summary) }) { postTestNotification(it) }.enabledWhen(on)
    }

    private fun hasListenerAccess(ctx: Context) = NotificationAccess.isAccessGranted(ctx)

    /** OpenLauncher's own notification-access detail page (falls back to the listener list). */
    private fun openListenerSettings(host: SettingsHost) {
        NotificationAccess.openSettings(host.activity)
    }

    private fun postTestNotification(host: SettingsHost) {
        val ctx = host.activity
        if (TestNotification.needsPermission(ctx)) {
            if (Build.VERSION.SDK_INT >= 33) {
                host.requestPermission(Manifest.permission.POST_NOTIFICATIONS) { if (it) postTestNotification(host) }
            }
            return
        }
        TestNotification.post(ctx)
        // Without listener access the badge can't appear; say why instead of doing nothing.
        if (!hasListenerAccess(ctx)) openListenerSettings(host)
    }

    // ---- Backup & restore ----

    private fun ScreenScope.backup() {
        val ui = { h: SettingsHost -> (h.activity as SettingsActivity).backup }
        header(R.string.settings_backup_portable)
        action(R.string.settings_export_layout, { it.getString(R.string.settings_export_layout_summary) }) { ui(it).exportLayout() }
        action(R.string.settings_export_settings, { it.getString(R.string.settings_export_settings_summary) }) { ui(it).exportSettings() }
        action(R.string.settings_import_preview, { it.getString(R.string.settings_import_preview_summary) }) { ui(it).previewImport() }
        header(R.string.settings_backup_local)
        action(R.string.settings_backup_create, { it.getString(R.string.settings_backup_create_summary) }) { ui(it).backup() }
        action(R.string.settings_backup_share, { it.getString(R.string.settings_backup_share_summary) }) { ui(it).share() }
        action(R.string.settings_backup_restore, { it.getString(R.string.settings_backup_restore_summary) }) { ui(it).restore() }
        header(R.string.settings_backup_other)
        action(R.string.settings_quick_start, { it.getString(R.string.settings_quick_start_summary) }) { org.openlauncher.quickstart.QuickStart.start(it.activity) }
        action(R.string.settings_reset_title, { it.getString(R.string.settings_reset_summary) }) { ui(it).reset() }
    }

    // ---- About / default launcher ----

    private fun ScreenScope.about() {
        info { it.getString(R.string.settings_about_text, BuildConfig.VERSION_NAME) }
        action(R.string.settings_default_launcher, { if (isDefaultLauncher(it)) it.getString(R.string.settings_default_launcher_yes) else it.getString(R.string.settings_default_launcher_no) }) {
            selectDefaultLauncher(it)
        }
    }

    private val FAQ_ENTRIES = listOf(
        R.string.settings_faq_q_default to R.string.settings_faq_a_default,
        R.string.settings_faq_q_hidden to R.string.settings_faq_a_hidden,
        R.string.settings_faq_q_badges to R.string.settings_faq_a_badges,
        R.string.settings_faq_q_lock to R.string.settings_faq_a_lock,
        R.string.settings_faq_q_layout to R.string.settings_faq_a_layout,
        R.string.settings_faq_q_backup to R.string.settings_faq_a_backup,
        R.string.settings_faq_q_privacy to R.string.settings_faq_a_privacy,
        R.string.settings_faq_q_reset to R.string.settings_faq_a_reset,
    )

    private fun ScreenScope.faq() {
        for ((q, a) in FAQ_ENTRIES) {
            header(q)
            info(a)
        }
    }

    private fun ScreenScope.support() {
        info(R.string.settings_support_text)
        action(R.string.settings_support_share, { it.getString(R.string.settings_support_share_summary) }) { host ->
            val text = diagnostics(host.activity)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, host.activity.getString(R.string.settings_support_subject, BuildConfig.VERSION_NAME))
                .putExtra(Intent.EXTRA_TEXT, text)
            runCatching { host.activity.startActivity(Intent.createChooser(send, host.activity.getString(R.string.settings_support))) }
        }
        action(R.string.settings_faq, { it.getString(R.string.settings_faq_summary) }) { it.open(S.FAQ) }
    }

    /** Device and app facts for a bug report; nothing personal (no app list, no settings values). */
    private fun diagnostics(ctx: Context): String = buildString {
        appendLine("OpenLauncher ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device ${Build.MANUFACTURER} ${Build.MODEL}")
        val dm = ctx.resources.displayMetrics
        appendLine("Display ${dm.widthPixels}x${dm.heightPixels} @${dm.densityDpi}dpi")
        appendLine("Default launcher: ${isDefaultLauncher(ctx)}")
        appendLine()
        appendLine(ctx.getString(R.string.settings_support_describe))
    }

    fun isDefaultLauncher(ctx: Context): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == ctx.packageName
    }

    @Suppress("DEPRECATION")
    fun selectDefaultLauncher(host: SettingsHost) {
        val a = host.activity
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = a.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                if (runCatching { a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 0) }.isSuccess) return
            }
        }
        runCatching { a.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { runCatching { a.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }
}
