package org.openlauncher.widgets

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import org.openlauncher.R
import org.openlauncher.Launcher
import org.openlauncher.actions.ActionLabels
import org.openlauncher.actions.ActionPickerActivity
import org.openlauncher.icons.IconPicker
import org.openlauncher.actions.LauncherAction
import org.openlauncher.app
import org.openlauncher.model.AppKey
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/** Builds layout items for shortcut-type entries; shared with [PinItemActivity]. */
object ShortcutItems {
    const val ICON_SIZE_PX = 192

    /** A fresh item of [type] at [placement]'s position and spans. */
    fun at(placement: LayoutItem, type: ItemType) = LayoutItem(
        type = type,
        container = placement.container,
        screen = placement.screen,
        cellX = placement.cellX,
        cellY = placement.cellY,
        spanX = placement.spanX.coerceAtLeast(1),
        spanY = placement.spanY.coerceAtLeast(1),
        subX = placement.subX,
        subY = placement.subY,
    )

    /** First launcher activity of [pkg] for [userSerial], used as an icon/app-info fallback. */
    fun launcherKeyFor(context: Context, pkg: String, userSerial: Long): AppKey? =
        context.app.apps.findByPackage(pkg).firstOrNull { it.key.userSerial == userSerial }?.key

    /** DEEP_SHORTCUT item for a pinned shortcut (intentUri = shortcut id, appKey = owning activity). */
    fun deepShortcut(context: Context, si: ShortcutInfo, placement: LayoutItem): LayoutItem? {
        val serial = context.app.apps.serialFor(si.userHandle)
        val key = si.activity?.let { AppKey(it, serial) } ?: launcherKeyFor(context, si.`package`, serial) ?: return null
        return at(placement, ItemType.DEEP_SHORTCUT).copy(
            appKey = key,
            intentUri = si.id,
            title = si.shortLabel?.toString(),
        )
    }

    /**
     * Item from an ACTION_CREATE_SHORTCUT result: either a pin request (Android 8+ apps) or the
     * legacy EXTRA_SHORTCUT_INTENT/NAME/ICON extras. Returns null when the result is unusable.
     */
    @Suppress("DEPRECATION")
    fun fromCreateShortcutResult(context: Context, data: Intent?, ownerPkg: String, ownerSerial: Long, placement: LayoutItem): LayoutItem? {
        if (data == null) return null
        val request = runCatching { context.getSystemService(LauncherApps::class.java).getPinItemRequest(data) }.getOrNull()
        if (request != null && request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            val si = request.shortcutInfo ?: return null
            if (!request.isValid || !runCatching { request.accept() }.getOrDefault(false)) return null
            return deepShortcut(context, si, placement)
        }
        val intent: Intent = (if (Build.VERSION.SDK_INT >= 33) data.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java)
            else data.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT)) ?: return null
        val name = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)
        val bitmap: Bitmap? = if (Build.VERSION.SDK_INT >= 33) data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON, Bitmap::class.java)
            else data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON)
        val customIcon = bitmap?.let { IconFileStore.save(context, it) } ?: run {
            val res: Intent.ShortcutIconResource? = if (Build.VERSION.SDK_INT >= 33)
                data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE, Intent.ShortcutIconResource::class.java)
            else data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)
            res?.let { iconFromResource(context, it) }
        }
        return at(placement, ItemType.INTENT_SHORTCUT).copy(
            appKey = launcherKeyFor(context, ownerPkg, ownerSerial),
            title = name,
            intentUri = intent.toUri(0),
            customIcon = customIcon,
        )
    }

    private fun iconFromResource(context: Context, res: Intent.ShortcutIconResource): String? = runCatching {
        val r = context.packageManager.getResourcesForApplication(res.packageName)
        @Suppress("DiscouragedApi")
        val id = r.getIdentifier(res.resourceName, null, null)
        val d = r.getDrawableForDensity(id, context.resources.displayMetrics.densityDpi, null)
        IconFileStore.save(context, d, ICON_SIZE_PX)
    }.getOrNull()
}

/**
 * Creates the built-in OpenLauncher items dropped from the widget sheet (see [BuiltInKinds]):
 * the search bar widget, Launcher action, Activity and Apps-or-folder shortcuts, and legacy
 * ACTION_CREATE_SHORTCUT shortcuts of other apps.
 */
class ShortcutItemFactory(private val context: Activity, private val starter: ResultStarter) {

    private val app = context.app

    fun create(kind: String, placement: LayoutItem, onResult: (LayoutItem?) -> Unit) {
        val add: (LayoutItem?) -> LayoutItem? = { item -> item?.let { app.layout.add(it) }.also(onResult) }
        val store: (LayoutItem?) -> Unit = { add(it) }
        when {
            kind == BuiltInKinds.SEARCH_BAR -> store(ShortcutItems.at(placement, ItemType.SEARCH_WIDGET))
            kind == BuiltInKinds.LAUNCHER_ACTION -> pickLauncherAction(placement, add)
            kind == BuiltInKinds.ACTIVITY -> pickActivity(placement, store)
            kind == BuiltInKinds.APPS_OR_FOLDER -> pickAppOrFolder(placement, store)
            kind.startsWith(BuiltInKinds.CREATE_SHORTCUT_PREFIX) -> createLegacy(kind.removePrefix(BuiltInKinds.CREATE_SHORTCUT_PREFIX), placement, store)
            else -> onResult(null)
        }
    }

    private fun builtInIconFile(iconRes: Int): String? =
        IconFileStore.save(context, WidgetCatalog.builtInIcon(context, iconRes, ShortcutItems.ICON_SIZE_PX), ShortcutItems.ICON_SIZE_PX)

    // ---- Launcher action ----

    /** [done] stores the item (null = cancelled) and returns the stored copy. */
    private fun pickLauncherAction(placement: LayoutItem, done: (LayoutItem?) -> LayoutItem?) {
        val intent = Intent(context, ActionPickerActivity::class.java)
            .putExtra(ActionPickerActivity.EXTRA_TITLE, context.getString(R.string.widgets_builtin_launcher_action))
        try {
            starter.startForResult(intent) { code, data ->
                val value = data?.getStringExtra(ActionPickerActivity.EXTRA_VALUE)
                if (code != Activity.RESULT_OK || value.isNullOrEmpty() || value == LauncherAction.NONE.id) {
                    done(null)
                    return@startForResult
                }
                if (value == LauncherAction.ICON.id) {
                    createIconButton(placement, value, done)
                    return@startForResult
                }
                val label = data.getStringExtra(ActionPickerActivity.EXTRA_LABEL)
                val appKey = if (value.startsWith("app:")) AppKey.unflatten(value.removePrefix("app:")) else null
                done(
                    ShortcutItems.at(placement, ItemType.INTENT_SHORTCUT).copy(
                        title = label,
                        intentUri = InternalActionUri.intentUri(value, context.packageName),
                        appKey = appKey,
                        customIcon = if (appKey == null) builtInIconFile(R.drawable.widgets_ic_action) else null,
                    )
                )
            }
        } catch (e: ActivityNotFoundException) {
            done(null)
        }
    }

    /**
     * Launcher action Icon: a drawer button with an icon of the user's choice. The button is stored
     * right away with the built-in apps icon (the icon picker can't report a cancel), then the
     * picker replaces that icon with the chosen one.
     */
    private fun createIconButton(placement: LayoutItem, value: String, done: (LayoutItem?) -> LayoutItem?) {
        val defaultIcon = builtInIconFile(R.drawable.widgets_ic_apps)
        val stored = done(
            ShortcutItems.at(placement, ItemType.INTENT_SHORTCUT).copy(
                title = context.getString(ActionLabels.labelRes(LauncherAction.APP_DRAWER)),
                intentUri = InternalActionUri.intentUri(value, context.packageName),
                customIcon = defaultIcon,
            )
        ) ?: return
        val launcher = context as? Launcher ?: return
        IconPicker(launcher, null) { ref ->
            if (ref == null) return@IconPicker // Reset: keep the default icon
            val latest = app.layout.get(stored.id) ?: return@IconPicker
            app.layout.update(latest.copy(customIcon = ref))
            if (defaultIcon != null && latest.customIcon == defaultIcon && ref != defaultIcon) {
                java.io.File(IconFileStore.dir(context), defaultIcon.removePrefix("file:")).delete()
            }
        }.show()
    }

    // ---- Activity ----

    private fun pickActivity(placement: LayoutItem, done: (LayoutItem?) -> Unit) {
        // PackageManager can only start activities in our own profile, so work apps are left out.
        val apps = app.apps.apps.value.filter { !it.isWorkProfile }.distinctBy { it.packageName }
        val entries = apps.map { a -> PickerDialog.Entry(a, a.label) { app.icons.get(a.key) } }
        PickerDialog.show(context, context.getString(R.string.widgets_pick_app), entries) { chosen ->
            if (chosen == null) { done(null); return@show }
            val pm = context.packageManager
            val activities = exportedActivities(pm, chosen.packageName)
            if (activities.isEmpty()) {
                Toast.makeText(context, R.string.widgets_no_activities, Toast.LENGTH_SHORT).show()
                done(null)
                return@show
            }
            val actEntries = activities.map { ai ->
                PickerDialog.Entry(ai, ai.loadLabel(pm).toString(), ai.name.removePrefix(chosen.packageName)) { ai.loadIcon(pm) }
            }
            PickerDialog.show(context, context.getString(R.string.widgets_pick_activity), actEntries) { ai ->
                if (ai == null) { done(null); return@show }
                val cn = ComponentName(ai.packageName, ai.name)
                val intent = Intent(Intent.ACTION_MAIN).setComponent(cn)
                done(
                    ShortcutItems.at(placement, ItemType.INTENT_SHORTCUT).copy(
                        title = ai.loadLabel(pm).toString(),
                        intentUri = intent.toUri(0),
                        appKey = chosen.key,
                        customIcon = IconFileStore.save(context, ai.loadIcon(pm), ShortcutItems.ICON_SIZE_PX),
                    )
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun exportedActivities(pm: PackageManager, pkg: String): List<ActivityInfo> {
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
            else pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
        }.getOrNull() ?: return emptyList()
        return info.activities.orEmpty().filter { it.exported && it.enabled }.sortedBy { it.loadLabel(pm).toString().lowercase() }
    }

    // ---- Apps or folder ----

    private sealed class AppOrFolder {
        data class App(val info: org.openlauncher.model.AppInfo) : AppOrFolder()
        data class Folder(val item: LayoutItem) : AppOrFolder()
    }

    private fun pickAppOrFolder(placement: LayoutItem, done: (LayoutItem?) -> Unit) {
        val folderLabel = context.getString(R.string.widgets_folder_subtitle)
        val folders = app.layout.items.value
            .filter { it.type == ItemType.FOLDER && (it.container == Container.DESKTOP || it.container == Container.DOCK) }
            .map { f ->
                PickerDialog.Entry<AppOrFolder>(AppOrFolder.Folder(f), f.title?.ifEmpty { null } ?: context.getString(R.string.widgets_folder_unnamed), folderLabel) {
                    WidgetCatalog.builtInIcon(context, R.drawable.widgets_ic_apps, ShortcutItems.ICON_SIZE_PX)
                }
            }
        val apps = app.apps.apps.value.map { a ->
            PickerDialog.Entry<AppOrFolder>(AppOrFolder.App(a), a.label) { app.icons.get(a.key) }
        }
        PickerDialog.show(context, context.getString(R.string.widgets_pick_app_or_folder), folders + apps) { chosen ->
            when (chosen) {
                null -> done(null)
                is AppOrFolder.App -> done(ShortcutItems.at(placement, ItemType.APP).copy(appKey = chosen.info.key))
                is AppOrFolder.Folder -> done(
                    ShortcutItems.at(placement, ItemType.INTENT_SHORTCUT).copy(
                        title = chosen.item.title?.ifEmpty { null } ?: context.getString(R.string.widgets_folder_unnamed),
                        intentUri = InternalActionUri.intentUri(InternalActionUri.FOLDER_PREFIX + chosen.item.id, context.packageName),
                        customIcon = builtInIconFile(R.drawable.widgets_ic_apps),
                    )
                )
            }
        }
    }

    // ---- Legacy ACTION_CREATE_SHORTCUT of another app ----

    private fun createLegacy(flatKey: String, placement: LayoutItem, done: (LayoutItem?) -> Unit) {
        val key = AppKey.unflatten(flatKey) ?: return done(null)
        val user = app.apps.userFor(key.userSerial) ?: return done(null)
        val pkg = key.component.packageName
        val onResult: (Int, Intent?) -> Unit = { code, data ->
            if (code == Activity.RESULT_OK) {
                val item = ShortcutItems.fromCreateShortcutResult(context, data, pkg, key.userSerial, placement)
                if (item == null) Toast.makeText(context, R.string.widgets_shortcut_failed, Toast.LENGTH_SHORT).show()
                done(item)
            } else {
                done(null)
            }
        }
        val la = context.getSystemService(LauncherApps::class.java)
        val lai = runCatching { la.getShortcutConfigActivityList(pkg, user) }.getOrNull()?.firstOrNull { it.componentName == key.component }
        try {
            if (lai != null) {
                // The IntentSender route works across profiles and is what LauncherApps expects.
                val sender = la.getShortcutConfigActivityIntent(lai) ?: return done(null)
                val code = starter.allocateRequestCode(onResult)
                context.startIntentSenderForResult(sender, code, null, 0, 0, 0)
            } else {
                starter.startForResult(Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(key.component), onResult)
            }
        } catch (e: Exception) {
            Toast.makeText(context, R.string.widgets_shortcut_failed, Toast.LENGTH_SHORT).show()
            done(null)
        }
    }
}
