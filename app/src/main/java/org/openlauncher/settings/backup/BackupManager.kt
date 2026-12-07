package org.openlauncher.settings.backup

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.LauncherApps
import android.os.Process
import androidx.core.content.FileProvider
import org.openlauncher.BuildConfig
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.UsageStore
import org.openlauncher.actions.ActionLabels
import org.openlauncher.drawer.DrawerGroupStore
import org.openlauncher.integrations.IntegrationStore
import org.openlauncher.icons.IconOverrides
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.widgets.WidgetRestore
import java.io.File

/** FileProvider subclass so its manifest entry cannot clash with another feature's provider. */
class SettingsFileProvider : FileProvider()

/** LayoutItem ↔ BackupItem. */
object BackupMapper {
    fun toBackup(i: LayoutItem) = BackupItem(
        id = i.id, type = i.type, container = i.container, screen = i.screen,
        cellX = i.cellX, cellY = i.cellY, spanX = i.spanX, spanY = i.spanY, subX = i.subX, subY = i.subY,
        component = i.appKey?.component?.flattenToString(), userSerial = i.appKey?.userSerial,
        title = i.title, intentUri = i.intentUri, appWidgetId = i.appWidgetId, customIcon = i.customIcon,
        swipeUp = i.swipeUpAction, swipeDown = i.swipeDownAction, swipeToOpen = i.swipeToOpen, extras = i.extras,
    )

    fun toLayout(b: BackupItem): LayoutItem {
        val cn = b.component?.let { ComponentName.unflattenFromString(it) }
        val key = if (cn != null && b.userSerial != null) AppKey(cn, b.userSerial) else null
        return LayoutItem(
            id = b.id, type = b.type, container = b.container, screen = b.screen,
            cellX = b.cellX, cellY = b.cellY, spanX = b.spanX, spanY = b.spanY, subX = b.subX, subY = b.subY,
            appKey = key, title = b.title, intentUri = b.intentUri, appWidgetId = b.appWidgetId, customIcon = b.customIcon,
            swipeUpAction = b.swipeUp, swipeDownAction = b.swipeDown, swipeToOpen = b.swipeToOpen, extras = b.extras,
        )
    }
}

/**
 * Android side of Backup & restore: reads and writes the settings file, layout, usage and custom
 * icons using the pure serializers. Layout writes must run on the main thread
 * (LayoutRepository contract); building/reading files can run anywhere.
 */
class BackupManager(context: Context) {
    private val ctx = context.applicationContext
    private val app = ctx.app
    private val usagePrefs: SharedPreferences get() = ctx.getSharedPreferences(UsageStore.FILE, Context.MODE_PRIVATE)
    private val iconsDir get() = File(ctx.filesDir, "icons")

    val shareAuthority get() = "${ctx.packageName}.settings.files"

    fun settingsMap(): Map<String, Any?> = app.prefs.all

    private fun extraPrefs(name: String): SharedPreferences = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** The other preference files that hold user customisation, by file name. */
    fun extraFilesMap(): Map<String, Map<String, Any?>> = EXTRA_PREFS_FILES.associateWith { name ->
        val skip = EXCLUDED_KEYS[name].orEmpty()
        extraPrefs(name).all.filterKeys { it !in skip }
    }

    /** Writes extra preference files; [clearFirst] also empties files missing from [files]. */
    fun applyExtraFiles(files: Map<String, Map<String, Any?>>, clearFirst: Boolean) {
        for (name in EXTRA_PREFS_FILES) {
            val entries = files[name]
            if (entries == null && !clearFirst) continue
            writeTyped(extraPrefs(name), entries.orEmpty(), clearFirst)
        }
        reloadExtraStores()
    }

    private fun reloadExtraStores() {
        DrawerGroupStore.get(ctx).load()
        app.icons.overrides.reloaded()
        app.icons.invalidate()
    }
    fun currentItems(): List<BackupItem> = app.layout.items.value.map(BackupMapper::toBackup)

    fun mainSerial(): Long = app.apps.serialFor(Process.myUserHandle())

    fun workSerial(): Long? {
        val me = Process.myUserHandle()
        val profile = runCatching { ctx.getSystemService(LauncherApps::class.java).profiles }.getOrNull()
            ?.firstOrNull { it != me } ?: return null
        return app.apps.serialFor(profile)
    }

    // ---- portable ----

    fun exportSettingsJson(): String = SettingsSerializer.toJson(settingsMap(), files = extraFilesMap())
    fun exportLayoutJson(): String = LayoutSerializer.toPortableJson(
        currentItems(), mainSerial(), app.prefs[Prefs.HOME_COLUMNS], app.prefs[Prefs.HOME_ROWS],
    )

    /**
     * Matches a portable layout to installed apps. Activities renamed between versions or devices
     * are replaced by the package's current launcher activity.
     */
    fun planPortableLayout(json: String): ImportPlan {
        val apps = app.apps.apps.value
        val portable = LayoutSerializer.fromPortableJson(json).map { p ->
            val comp = p.item.component ?: return@map p
            if (p.item.type != ItemType.APP || apps.any { it.key.component.flattenToString() == comp }) return@map p
            val pkg = ComponentName.unflattenFromString(comp)?.packageName ?: return@map p
            val replacement = apps.firstOrNull { it.packageName == pkg && it.isWorkProfile == p.work } ?: return@map p
            p.copy(item = p.item.copy(component = replacement.key.component.flattenToString()))
        }
        val keptIds = app.layout.items.value.filter { it.type == ItemType.WIDGET }.map { it.id }
        val firstId = (keptIds.maxOrNull() ?: 0L) + 1
        return LayoutSerializer.planImport(portable, firstId, mainSerial(), workSerial()) { comp, serial ->
            val pkg = ComponentName.unflattenFromString(comp)?.packageName
            apps.any { it.key.userSerial == serial && (it.key.component.flattenToString() == comp || it.packageName == pkg) }
        }
    }

    /** Replaces everything but app widgets with [plan]. Main thread. */
    fun applyPortableLayout(plan: ImportPlan) {
        val kept = app.layout.items.value.filter { it.type == ItemType.WIDGET }
        app.layout.clear()
        app.layout.restore(kept + plan.items.map(BackupMapper::toLayout))
    }

    /** Writes [entries] to the settings file; [clearFirst] for a full restore. */
    fun applySettings(entries: Map<String, Any?>, clearFirst: Boolean) {
        writeTyped(app.prefs, entries, clearFirst)
        // HiddenApps caches its set in memory; push the restored one through it.
        val hidden = app.prefs.getStringSet(Prefs.DRAWER_HIDDEN_APPS_KEY, emptySet()).orEmpty()
        app.hiddenApps.setAll(hidden.mapNotNull { AppKey.unflatten(it) }.toSet())
    }

    // ---- full backup ----

    fun buildArchive(): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        out[BackupArchive.MANIFEST] = BackupArchive.manifestJson(System.currentTimeMillis(), BuildConfig.VERSION_NAME).encodeToByteArray()
        out[BackupArchive.SETTINGS] = SettingsSerializer.toJson(settingsMap(), files = extraFilesMap()).encodeToByteArray()
        out[BackupArchive.LAYOUT] = LayoutSerializer.toFullJson(currentItems()).encodeToByteArray()
        out[BackupArchive.USAGE] = SettingsSerializer.toJson(usagePrefs.all, BackupArchive.USAGE_FORMAT).encodeToByteArray()
        val root = iconsDir
        if (root.isDirectory) {
            root.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(root).invariantSeparatorsPath
                if (BackupArchive.isSafeName(rel)) out[BackupArchive.ICONS_DIR + rel] = f.readBytes()
            }
        }
        return out
    }

    fun backupsDir(): File = (ctx.getExternalFilesDir("backups") ?: File(ctx.filesDir, "backups")).apply { mkdirs() }

    fun writeLocalBackup(): File = writeArchiveTo(backupsDir())

    /** For Share backup: a cache file, so nothing is added to the local backup list. */
    fun writeShareBackup(): File {
        val dir = File(ctx.cacheDir, "settings_share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return writeArchiveTo(dir)
    }

    private fun writeArchiveTo(dir: File): File {
        val file = File(dir, BackupArchive.fileName(System.currentTimeMillis()))
        val entries = buildArchive()
        file.outputStream().use { BackupArchive.write(it, entries) }
        return file
    }

    fun listBackups(): List<File> =
        backupsDir().listFiles { f -> f.isFile && f.name.startsWith(BackupArchive.PREFIX) && f.name.endsWith(".zip") }
            ?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Parsed full backup, validated before anything is changed. */
    class Restorable(
        val created: Long,
        val settings: Map<String, Any?>?,
        val files: Map<String, Map<String, Any?>>,
        val items: List<BackupItem>?,
        val usage: Map<String, Any?>?,
        val icons: Map<String, ByteArray>,
    )

    fun parseArchive(entries: Map<String, ByteArray>): Restorable = Restorable(
        created = BackupArchive.checkManifest(entries),
        settings = entries[BackupArchive.SETTINGS]?.let { SettingsSerializer.fromJson(it.decodeToString()) },
        files = entries[BackupArchive.SETTINGS]?.let { SettingsSerializer.filesFromJson(it.decodeToString()) }.orEmpty(),
        items = entries[BackupArchive.LAYOUT]?.let { LayoutSerializer.fromFullJson(it.decodeToString()) },
        usage = entries[BackupArchive.USAGE]?.let { SettingsSerializer.fromJson(it.decodeToString(), BackupArchive.USAGE_FORMAT) },
        icons = BackupArchive.iconEntries(entries),
    )

    /**
     * Rolls back to [r]. Widget ids are re-validated for this device and re-bound where needed
     * ([WidgetRestore.rebindRestored]). Returns how many widgets need to be set up again by
     * tapping their placeholder. Main thread.
     */
    fun restore(r: Restorable): Int {
        var widgetsNeedSetup = 0
        r.settings?.let {
            applySettings(it, clearFirst = true)
            applyExtraFiles(r.files, clearFirst = true)
        }
        r.items?.let {
            val rebound = WidgetRestore.rebindRestored(ctx, it.map(BackupMapper::toLayout), app.layout.items.value)
            widgetsNeedSetup = rebound.needSetup
            app.layout.clear()
            app.layout.restore(rebound.items)
        }
        if (app.layout.isEmpty) app.prefs.edit().putBoolean(Prefs.HOME_NEEDS_DEFAULT_LAYOUT.key, true).commit()
        r.usage?.let { writeTyped(usagePrefs, it, clearFirst = true) }
        iconsDir.deleteRecursively()
        for ((rel, bytes) in r.icons) {
            val f = File(iconsDir, rel)
            if (!f.canonicalPath.startsWith(iconsDir.canonicalPath + File.separator)) continue
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
        }
        app.icons.invalidate()
        return widgetsNeedSetup
    }

    /** Clears all customisation: settings, layout and custom icons. Usage history is kept. Main thread. */
    fun resetToDefault() {
        app.prefs.edit().clear().commit()
        for (name in EXTRA_PREFS_FILES) extraPrefs(name).edit().clear().commit()
        reloadExtraStores()
        app.hiddenApps.setAll(emptySet())
        // Release the widgets' ids; a later restore shows "Widget unavailable — tap to set up" for them.
        val host = org.openlauncher.widgets.LauncherWidgetHost(ctx)
        app.layout.items.value.filter { it.type == ItemType.WIDGET && it.appWidgetId >= 0 }
            .forEach { runCatching { host.deleteAppWidgetId(it.appWidgetId) } }
        app.layout.clear()
        iconsDir.deleteRecursively()
        app.icons.invalidate()
        app.prefs.edit().putBoolean(Prefs.HOME_NEEDS_DEFAULT_LAYOUT.key, true).commit()
    }

    companion object {
        /** Preference files besides the main settings file that backups and exports carry. */
        // openlauncher_quickstart (first-run state) is deliberately not backed up. Backups from
        // before 1.1 also carry "openlauncher_cards" (the removed feed cards); restore ignores it.
        val EXTRA_PREFS_FILES = listOf(
            DrawerGroupStore.FILE, IconOverrides.FILE, ActionLabels.LABEL_FILE, IntegrationStore.FILE,
        )

        /** Device-derived caches left out of backups (the calendar index holds event data and is rebuilt on Refresh). */
        val EXCLUDED_KEYS: Map<String, Set<String>> = mapOf(
            IntegrationStore.FILE to setOf(IntegrationStore.KEY_CALENDAR_INDEX, IntegrationStore.KEY_CALENDAR_REFRESHED),
        )
    }

    private fun writeTyped(sp: SharedPreferences, entries: Map<String, Any?>, clearFirst: Boolean) {
        val ed = sp.edit()
        if (clearFirst) ed.clear()
        for ((k, v) in entries) {
            when (v) {
                is Boolean -> ed.putBoolean(k, v)
                is Int -> ed.putInt(k, v)
                is Long -> ed.putLong(k, v)
                is Float -> ed.putFloat(k, v)
                is String -> ed.putString(k, v)
                is Set<*> -> ed.putStringSet(k, v.map { it.toString() }.toSet())
            }
        }
        ed.commit()
    }
}
