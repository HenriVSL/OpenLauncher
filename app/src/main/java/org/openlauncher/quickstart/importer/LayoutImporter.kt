package org.openlauncher.quickstart.importer

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.BitmapFactory
import android.os.Process
import android.os.UserHandle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.icons.IconCache
import org.openlauncher.model.AppInfo
import org.openlauncher.model.ItemType
import org.openlauncher.settings.backup.BackupItem
import org.openlauncher.settings.backup.BackupManager
import org.openlauncher.settings.backup.BackupMapper
import org.openlauncher.settings.backup.ImportPlan
import org.openlauncher.settings.backup.LayoutSerializer
import java.io.File
import java.util.UUID

/**
 * Device side of layout import: matches parsed rows to installed apps, re-pins pinned shortcuts
 * where Android allows it, saves legacy shortcut icons, and replaces the home layout.
 *
 * [plan] and [prepare] block (run them on Dispatchers.IO); [apply] writes the layout and must run on
 * the main thread (LayoutRepository contract). App widgets already on the desktop are kept, as with
 * Backup & restore's portable import.
 */
class LayoutImporter(context: Context) {
    private val ctx = context.applicationContext
    private val app = ctx.app
    private val manager = BackupManager(ctx)
    private val launcherApps = ctx.getSystemService(LauncherApps::class.java)

    fun target(grid: GridSize? = null): TargetLayout = TargetLayout(
        grid ?: GridSize(app.prefs[Prefs.HOME_COLUMNS].coerceAtLeast(1), app.prefs[Prefs.HOME_ROWS].coerceAtLeast(1)),
        dockSlots = app.prefs[Prefs.DOCK_ICONS].coerceAtLeast(1),
        dockPages = app.prefs[Prefs.DOCK_PAGES].coerceAtLeast(1),
    )

    /** Waits briefly for the first app list (Quick start can open before it has loaded). */
    suspend fun awaitApps(): List<AppInfo> =
        withTimeoutOrNull(5_000) { app.apps.apps.first { it.isNotEmpty() } } ?: app.apps.apps.value

    /** Pinned shortcuts can be re-pinned only by the default launcher (shortcut host permission). */
    fun canPinShortcuts(): Boolean = runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)

    fun plan(source: ParsedSource, target: TargetLayout, apps: List<AppInfo>): ImportResult? = when (source) {
        is ParsedSource.Favorites -> FavoritesMapper.map(
            source.rows, source.info, target, installed(apps), canPinShortcuts(),
            manager.mainSerial(), manager.workSerial(), firstId(),
        )
        is ParsedSource.OpenLauncherLayout -> {
            val declared = LayoutSerializer.portableGrid(source.json)?.let { (c, r) -> GridSize(c, r) }
            val (plan, stats) = PlanRescaler.rescale(manager.planPortableLayout(source.json), target, declared)
            ImportResult(plan, stats)
        }
        is ParsedSource.Failure -> null
    }

    /** Ids after the widgets that stay, as BackupManager.planPortableLayout does. */
    private fun firstId(): Long =
        (app.layout.items.value.filter { it.type == ItemType.WIDGET }.maxOfOrNull { it.id } ?: 0L) + 1

    private fun installed(apps: List<AppInfo>) = object : InstalledApps {
        override fun launchable(component: String?, packageName: String?, work: Boolean): String? {
            val pool = apps.filter { it.isWorkProfile == work }
            if (component != null) pool.firstOrNull { it.key.component.flattenToString() == component }?.let { return component }
            val pkg = packageName ?: component?.substringBefore('/') ?: return null
            return pool.firstOrNull { it.packageName == pkg }?.key?.component?.flattenToString()
        }

        override fun isPackageInstalled(packageName: String, work: Boolean): Boolean {
            if (apps.any { it.isWorkProfile == work && it.packageName == packageName }) return true
            val user = if (work) apps.firstOrNull { it.isWorkProfile }?.user else Process.myUserHandle()
            return user != null && runCatching { launcherApps.isPackageEnabled(packageName, user) }.getOrDefault(false)
        }
    }

    /**
     * Saves shortcut icons as custom icon files and re-pins pinned shortcuts, dropping any that
     * the publishing app no longer offers. Returns the plan to [apply].
     */
    fun prepare(result: ImportResult): ImportPlan {
        val iconRefs = HashMap<Long, String>()
        for ((id, bytes) in result.icons) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outWidth > 1024 || bounds.outHeight > 1024) continue
            val name = "import-${UUID.randomUUID()}.png"
            if (runCatching { File(IconCache.iconDir(ctx), name).writeBytes(bytes) }.isSuccess) iconRefs[id] = IconCache.FILE + name
        }
        val pinned = pinShortcuts(result.plan)
        val items = result.plan.items.mapNotNull { item ->
            val key = item.component?.substringBefore('/') to item.userSerial
            if (item.type == ItemType.DEEP_SHORTCUT && item.intentUri !in pinned[key].orEmpty()) null
            else iconRefs[item.id]?.let { item.copy(customIcon = it) } ?: item
        }
        // Folders emptied by dropped shortcuts go too.
        val nonEmpty = items.filter { it.container > 0 }.map { it.container }.toSet()
        val final = items.filter { it.type != ItemType.FOLDER || it.id in nonEmpty }
        return ImportPlan(final, result.plan.skipped + (result.plan.items.size - final.size))
    }

    /** (package, user serial) → shortcut ids now pinned by us. */
    private fun pinShortcuts(plan: ImportPlan): Map<Pair<String?, Long?>, Set<String>> {
        val wanted = plan.items.filter { it.type == ItemType.DEEP_SHORTCUT && it.component != null && it.intentUri != null }
            .groupBy { it.component!!.substringBefore('/') to it.userSerial }
        if (wanted.isEmpty() || !canPinShortcuts()) return emptyMap()
        val out = HashMap<Pair<String?, Long?>, Set<String>>()
        for ((key, items) in wanted) {
            val (pkg, serial) = key
            val user: UserHandle = serial?.let { app.apps.userFor(it) } ?: continue
            runCatching {
                val existing = pinnedIds(pkg, user)
                launcherApps.pinShortcuts(pkg, (existing + items.mapNotNull { it.intentUri }).distinct(), user)
                out[key] = pinnedIds(pkg, user).toSet()
            }
        }
        return out
    }

    private fun pinnedIds(pkg: String, user: UserHandle): List<String> =
        launcherApps.getShortcuts(LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), user)
            ?.map { it.id }.orEmpty()

    /** Replaces the home layout (widgets stay). Main thread. */
    fun apply(plan: ImportPlan) {
        manager.applyPortableLayout(plan)
        app.prefs.set(Prefs.HOME_DEFAULT_PAGE, 0)
    }

    /** Icon for a planned item, for the preview thumbnails. Blocking. */
    fun previewIcon(item: BackupItem) = runCatching { app.icons.getForItem(BackupMapper.toLayout(item)) }.getOrNull()
}
