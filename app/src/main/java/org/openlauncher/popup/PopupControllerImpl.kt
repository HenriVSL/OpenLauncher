package org.openlauncher.popup

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.Toast
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.PopupController
import org.openlauncher.R
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.folder.FolderActions
import org.openlauncher.model.AppInfo
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.settings.SettingsActivity
import org.openlauncher.settings.screens.SettingsScreens
import org.openlauncher.util.AppActions

/**
 * Hooks other areas fill in later. [notificationSection] returns the notifications block shown at
 * the top of an app's popup (badges package), or null for none.
 */
object PopupHooks {
    var notificationSection: ((launcher: Launcher, packageName: String, user: UserHandle) -> View?)? = null
}

/** Long-press popups for icons, folders and widgets, plus the Edit shortcut dialog. */
class PopupControllerImpl(private val launcher: Launcher) : PopupController {

    private var popup: PopupContainer? = null
    private var sheet: AppWidgetsSheet? = null
    private val app get() = launcher.app

    override val isShowing: Boolean get() = popup != null || sheet != null

    // Any drag that starts while a popup is up (the icon itself, a drawer drag) closes the popup.
    private val dragWatcher = ViewTreeObserver.OnPreDrawListener {
        if (popup != null && launcher.drag.isDragging) dismissPopup(animate = false)
        true
    }

    override fun showForItem(item: LayoutItem, anchor: View, surface: Surface) {
        when (item.type) {
            ItemType.FOLDER -> showForFolder(item, anchor)
            ItemType.WIDGET, ItemType.SEARCH_WIDGET -> showForWidget(item, anchor)
            ItemType.APP -> {
                val key = item.appKey ?: return
                val user = app.apps.find(key)?.user ?: app.apps.userFor(key.userSerial) ?: return
                showAppPopup(key, user, app.apps.find(key)?.label ?: key.component.packageName, item, anchor, surface)
            }
            ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT -> {
                val key = item.appKey?.takeIf { item.type == ItemType.DEEP_SHORTCUT }
                val spec = PopupMenuModel.forShortcut(hasApp = key != null)
                show(anchor, null, emptyList(), spec.textList.map { a ->
                    entry(a) {
                        when (a) {
                            PopupAction.REMOVE -> UndoBar.remove(launcher, item)
                            PopupAction.APP_INFO -> key?.let { AppActions.openAppInfo(launcher, it, anchor) }
                            PopupAction.EDIT -> openEditDialog(item)
                            else -> {}
                        }
                    }
                }, emptyList())
            }
        }
    }

    override fun showForApp(app: AppInfo, anchor: View, surface: Surface) {
        showAppPopup(app.key, app.user, app.label, null, anchor, surface)
    }

    private fun showAppPopup(key: AppKey, user: UserHandle, label: String, item: LayoutItem?, anchor: View, surface: Surface) {
        val pkg = key.component.packageName
        val shortcuts = Shortcuts.forApp(launcher, pkg, key.component, user)
        val widgets = if (shortcuts.isNotEmpty()) Shortcuts.widgetsFor(launcher, pkg, user) else emptyList()
        val ai = runCatching { launcher.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
        val isSystem = ai != null && (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
        val spec = PopupMenuModel.forApp(
            surface, shortcuts.isNotEmpty(), widgets.isNotEmpty(), toggles(surface),
            inLayout = item != null, isSystemApp = isSystem,
        )
        val hidden = app.hiddenApps.isHidden(key)
        fun run(a: PopupAction) {
            when (a) {
                PopupAction.REMOVE -> item?.let { UndoBar.remove(launcher, it) }
                PopupAction.UNINSTALL -> AppActions.uninstall(launcher, pkg)
                PopupAction.WIDGETS -> showWidgetsSheet(label, widgets, surface)
                PopupAction.APP_INFO -> AppActions.openAppInfo(launcher, key, anchor)
                PopupAction.HIDE -> {
                    AppSystemActions.hide(launcher, key, !hidden)
                    if (!hidden) Toast.makeText(launcher, R.string.popup_hidden, Toast.LENGTH_SHORT).show()
                }
                PopupAction.EDIT -> if (item != null) openEditDialog(item) else {
                    app.apps.find(key)?.let { EditShortcutDialog(launcher).showForApp(it) }
                }
                PopupAction.PLAY_STORE -> AppActions.openPlayStore(launcher, pkg)
                PopupAction.CLOSE_APP -> AppSystemActions.closeApp(launcher, pkg)
                PopupAction.RELAUNCH -> AppSystemActions.relaunch(launcher, key)
                PopupAction.SAVE_APK -> AppSystemActions.saveApk(launcher, pkg, label)
                else -> {}
            }
        }
        fun e(a: PopupAction) = entry(a, if (a == PopupAction.HIDE && hidden) R.string.popup_unhide else null) { run(a) }
        val scEntries = shortcuts.map { info ->
            ShortcutEntry(
                label = (info.shortLabel ?: info.longLabel ?: info.id).toString(),
                icon = Shortcuts.icon(launcher, info),
                onClick = { v -> dismiss(); Shortcuts.start(launcher, info, v) },
                onDrag = { v, x, y ->
                    launcher.drag.startDrag(DragPayload.Shortcut(info), v, x, y, surface)
                    dismissPopup(animate = false)
                },
            )
        }
        val header = if (app.prefs[Prefs.BADGES_ENABLED] && app.prefs[Prefs.BADGES_IN_POPUP]) {
            PopupHooks.notificationSection?.invoke(launcher, pkg, user)
        } else null
        show(anchor, header, spec.iconRow.map { e(it) }, spec.textList.map { e(it) }, scEntries)
    }

    override fun showForFolder(folder: LayoutItem, anchor: View) {
        val entries = PopupMenuModel.forFolder().textList.map { a ->
            entry(a) {
                when (a) {
                    PopupAction.REMOVE -> UndoBar.remove(launcher, folder)
                    PopupAction.SELECT_APPS -> FolderActions.selectApps(launcher, folder.id)
                    PopupAction.SORT -> FolderActions.sortAlphabetically(launcher, folder.id)
                    PopupAction.EDIT -> openEditDialog(folder)
                    else -> {}
                }
            }
        }
        show(anchor, null, emptyList(), entries, emptyList())
    }

    override fun showForSearchBar(item: LayoutItem?, anchor: View) {
        val entries = PopupMenuModel.forSearchBar(inLayout = item != null).textList.map { a ->
            entry(a) {
                when (a) {
                    PopupAction.REPLACE -> launcher.widgets.replaceSearchBar(item)
                    PopupAction.WIDGET_SETTINGS -> AppActions.startIntent(
                        launcher, SettingsActivity.intent(launcher, SettingsScreens.SEARCHBAR_DESKTOP),
                    )
                    PopupAction.REMOVE -> item?.let { UndoBar.remove(launcher, it) }
                    PopupAction.RESIZE -> item?.let { launcher.home.startResize(it.id) }
                    else -> {}
                }
            }
        }
        show(anchor, null, emptyList(), entries, emptyList())
    }

    override fun showForWidget(item: LayoutItem, anchor: View) {
        if (item.type == ItemType.SEARCH_WIDGET) return showForSearchBar(item, anchor)
        val provider = if (item.type == ItemType.WIDGET && item.appWidgetId >= 0) {
            runCatching { AppWidgetManager.getInstance(launcher).getAppWidgetInfo(item.appWidgetId)?.provider }.getOrNull()
        } else null
        val pkg = provider?.packageName ?: item.appKey?.component?.packageName
        val padded = launcher.widgets.isPaddingEnabled(item)
        val actions = PopupMenuModel.forWidget(canResize = true).textList.filter {
            when (it) {
                PopupAction.APP_INFO -> pkg != null
                PopupAction.CUSTOM_COLOR -> item.type == ItemType.WIDGET
                else -> true
            }
        }
        val entries = actions.map { a ->
            val labelRes = if (a == PopupAction.PADDING) (if (padded) R.string.popup_padding_on else R.string.popup_padding_off) else null
            entry(a, labelRes) {
                when (a) {
                    PopupAction.CUSTOM_COLOR -> launcher.widgets.showCustomColorSheet(item)
                    PopupAction.APP_INFO -> pkg?.let { openPackageDetails(it) }
                    PopupAction.REMOVE -> UndoBar.remove(launcher, item)
                    PopupAction.PADDING -> launcher.widgets.setWidgetPadding(item, !padded)
                    PopupAction.RESIZE -> launcher.home.startResize(item.id)
                    else -> {}
                }
            }
        }
        show(anchor, null, emptyList(), entries, emptyList())
    }

    override fun openEditDialog(item: LayoutItem) {
        dismiss()
        EditShortcutDialog(launcher).showForItem(item)
    }

    override fun dismiss() {
        dismissPopup(animate = true)
        sheet?.close(animate = true)
    }

    // ---- internals ----

    private fun dismissPopup(animate: Boolean) {
        popup?.dismiss(animate)
    }

    private fun show(anchor: View, header: View?, iconRow: List<PopupEntry>, textList: List<PopupEntry>, shortcuts: List<ShortcutEntry>) {
        if (launcher.drag.isDragging) return
        popup?.dismiss(animate = false)
        sheet?.close(animate = false)
        val p = PopupContainer(launcher) {
            if (popup != null) {
                popup = null
                launcher.overlayLayer.viewTreeObserver.removeOnPreDrawListener(dragWatcher)
            }
        }
        popup = p
        launcher.overlayLayer.addView(p, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        p.build(header, iconRow, textList, shortcuts)
        p.showAt(anchor)
        launcher.overlayLayer.viewTreeObserver.addOnPreDrawListener(dragWatcher)
    }

    private fun showWidgetsSheet(label: String, widgets: List<android.appwidget.AppWidgetProviderInfo>, surface: Surface) {
        if (widgets.isEmpty()) {
            launcher.widgets.showSheet()
            return
        }
        val s = AppWidgetsSheet(launcher, label, widgets, surface) { sheet = null }
        sheet = s
        s.show()
    }

    /** A popup entry that closes the popup and then runs [action]. */
    private fun entry(a: PopupAction, labelOverride: Int? = null, action: () -> Unit): PopupEntry {
        val (label, icon) = labelAndIcon(a)
        return PopupEntry(launcher.getString(labelOverride ?: label), icon) {
            dismissPopup(animate = true)
            action()
        }
    }

    private fun openPackageDetails(pkg: String) {
        AppActions.startIntent(launcher, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
    }

    private fun toggles(surface: Surface): PopupToggles {
        val p = app.prefs
        return if (PopupMenuModel.isHomeSurface(surface)) PopupToggles(
            p[Prefs.POPUP_HOME_UNINSTALL], p[Prefs.POPUP_HOME_PLAY_STORE], p[Prefs.POPUP_HOME_CLOSE_APP],
            p[Prefs.POPUP_HOME_RELAUNCH], p[Prefs.POPUP_HOME_SAVE_APK], p[Prefs.POPUP_HOME_HIDE],
        ) else PopupToggles(
            p[Prefs.POPUP_DRAWER_UNINSTALL], p[Prefs.POPUP_DRAWER_PLAY_STORE], p[Prefs.POPUP_DRAWER_CLOSE_APP],
            p[Prefs.POPUP_DRAWER_RELAUNCH], p[Prefs.POPUP_DRAWER_SAVE_APK], p[Prefs.POPUP_DRAWER_HIDE],
        )
    }

    companion object {
        fun labelAndIcon(a: PopupAction): Pair<Int, Int> = when (a) {
            PopupAction.REMOVE -> R.string.popup_remove to R.drawable.popup_ic_remove
            PopupAction.UNINSTALL -> R.string.popup_uninstall to R.drawable.popup_ic_uninstall
            PopupAction.WIDGETS -> R.string.popup_widgets to R.drawable.popup_ic_widgets
            PopupAction.APP_INFO -> R.string.popup_app_info to R.drawable.popup_ic_info
            PopupAction.HIDE -> R.string.popup_hide to R.drawable.popup_ic_hide
            PopupAction.EDIT -> R.string.popup_edit to R.drawable.popup_ic_edit
            PopupAction.PLAY_STORE -> R.string.popup_play_store to R.drawable.popup_ic_store
            PopupAction.CLOSE_APP -> R.string.popup_close_app to R.drawable.popup_ic_close_app
            PopupAction.RELAUNCH -> R.string.popup_relaunch to R.drawable.popup_ic_relaunch
            PopupAction.SAVE_APK -> R.string.popup_save_apk to R.drawable.popup_ic_save
            PopupAction.SELECT_APPS -> R.string.popup_select_apps to R.drawable.popup_ic_edit
            PopupAction.SORT -> R.string.popup_sort to R.drawable.popup_ic_edit
            PopupAction.CUSTOM_COLOR -> R.string.popup_custom_color to R.drawable.popup_ic_edit
            PopupAction.PADDING -> R.string.popup_padding to R.drawable.popup_ic_edit
            PopupAction.RESIZE -> R.string.popup_resize to R.drawable.popup_ic_edit
            PopupAction.REPLACE -> R.string.popup_replace to R.drawable.popup_ic_widgets
            PopupAction.WIDGET_SETTINGS -> R.string.popup_widget_settings to R.drawable.popup_ic_edit
        }
    }
}
