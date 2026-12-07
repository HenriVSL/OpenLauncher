package org.openlauncher.home

import android.content.SharedPreferences
import org.openlauncher.data.PageIndicatorStyle
import org.openlauncher.data.PageTransition
import org.openlauncher.data.PaddingStep
import org.openlauncher.data.Prefs
import org.openlauncher.data.SearchBarPlacement
import org.openlauncher.data.WallpaperScrolling
import org.openlauncher.data.get

/**
 * Snapshot of every setting that shapes the home screen. Page count and default page are left
 * out on purpose: they change during normal use (adding pages, edit mode) and must not force a
 * full rebuild.
 */
data class HomeConfig(
    val rows: Int,
    val columns: Int,
    val iconSize: Int,
    val labels: Boolean,
    val subgrid: Boolean,
    val paddingH: PaddingStep,
    val paddingV: PaddingStep,
    val searchPlacement: SearchBarPlacement,
    val searchRadius: Int,
    val widgetRadius: Int,
    val indicator: PageIndicatorStyle,
    val wallpaperScroll: WallpaperScrolling,
    val transition: PageTransition,
    val infinite: Boolean,
    val showShadow: Boolean,
    val dockEnabled: Boolean,
    val dockIconSize: Int,
    val dockLabels: Boolean,
    val dockPaddingH: PaddingStep,
    val dockPaddingV: PaddingStep,
    val dockBackground: Boolean,
    val dockBgColor: Int,
    val dockRadii: List<Int>,
    val dockBgPaddingPct: Int,
    val dockBgBehindNav: Boolean,
    val dockIcons: Int,
    val dockPages: Int,
    val dockInfinite: Boolean,
    val dockOverlay: Boolean,
    val disableAnimations: Boolean,
    /** Settings owned by other areas that change how icons and folder icons look. */
    val iconStyle: List<Any>,
) {
    val effectiveDockIconSize: Int get() = if (dockIconSize < 0) iconSize else dockIconSize

    companion object {
        fun read(sp: SharedPreferences) = HomeConfig(
            rows = sp[Prefs.HOME_ROWS].coerceIn(1, 20),
            columns = sp[Prefs.HOME_COLUMNS].coerceIn(1, 20),
            iconSize = sp[Prefs.HOME_ICON_SIZE].coerceIn(20, 300),
            labels = sp[Prefs.HOME_LABELS],
            subgrid = sp[Prefs.HOME_SUBGRID],
            paddingH = sp[Prefs.HOME_PADDING_H],
            paddingV = sp[Prefs.HOME_PADDING_V],
            searchPlacement = sp[Prefs.HOME_SEARCH_PLACEMENT],
            searchRadius = sp[Prefs.SEARCHBAR_RADIUS],
            widgetRadius = sp[Prefs.HOME_WIDGET_RADIUS],
            indicator = sp[Prefs.HOME_PAGE_INDICATOR],
            wallpaperScroll = sp[Prefs.HOME_WALLPAPER_SCROLL],
            transition = sp[Prefs.HOME_TRANSITION],
            infinite = sp[Prefs.HOME_INFINITE_SCROLL],
            showShadow = sp[Prefs.HOME_SHOW_SHADOW],
            dockEnabled = sp[Prefs.DOCK_ENABLED],
            dockIconSize = sp[Prefs.DOCK_ICON_SIZE],
            dockLabels = sp[Prefs.DOCK_LABELS],
            dockPaddingH = sp[Prefs.DOCK_PADDING_H],
            dockPaddingV = sp[Prefs.DOCK_PADDING_V],
            dockBackground = sp[Prefs.DOCK_BACKGROUND],
            dockBgColor = sp[Prefs.DOCK_BG_COLOR],
            dockRadii = listOf(sp[Prefs.DOCK_BG_RADIUS_TL], sp[Prefs.DOCK_BG_RADIUS_TR], sp[Prefs.DOCK_BG_RADIUS_BR], sp[Prefs.DOCK_BG_RADIUS_BL]),
            dockBgPaddingPct = sp[Prefs.DOCK_BG_PADDING_PCT],
            dockBgBehindNav = sp[Prefs.DOCK_BG_BEHIND_NAV],
            dockIcons = sp[Prefs.DOCK_ICONS].coerceIn(1, 12),
            dockPages = sp[Prefs.DOCK_PAGES].coerceIn(1, 10),
            dockInfinite = sp[Prefs.DOCK_INFINITE_SCROLL],
            dockOverlay = sp[Prefs.DOCK_OVERLAY],
            disableAnimations = sp[Prefs.LF_DISABLE_ANIMATIONS],
            iconStyle = listOf(
                sp[Prefs.ICON_PACK], sp[Prefs.ICON_SHAPE], sp[Prefs.ICON_RESHAPE_LEGACY], sp[Prefs.ICON_SHADOW],
                sp[Prefs.ICON_LEGACY_71], sp[Prefs.BADGES_ENABLED], sp[Prefs.BADGES_STYLE], sp[Prefs.BADGES_SIZE],
                sp[Prefs.FOLDER_ICON_LAYOUT], sp[Prefs.FOLDER_ICON_SHAPE], sp[Prefs.FOLDER_CLIP], sp[Prefs.FOLDER_OUTLINE],
                sp[Prefs.FOLDER_MATCH_WINDOW], sp[Prefs.STYLE_PALETTE], sp[Prefs.STYLE_SEED_COLOR], sp[Prefs.STYLE_MODE],
                sp[Prefs.SEARCHBAR_RIGHT_ICON],
            ),
        )

        /** Padding in dp for a step; [auto] is what AUTO resolves to in that context. */
        fun paddingDp(step: PaddingStep, auto: Int): Int = when (step) {
            PaddingStep.NONE -> 0
            PaddingStep.SMALL -> 8
            PaddingStep.MEDIUM -> 16
            PaddingStep.LARGE -> 32
            PaddingStep.XLARGE -> 48
            PaddingStep.AUTO -> auto
        }
    }
}
