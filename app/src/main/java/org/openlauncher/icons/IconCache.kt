package org.openlauncher.icons

import org.openlauncher.icons.builtin.BuiltInIcons
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.LauncherApps
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.LruCache
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.openlauncher.data.AppRepository
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.AppInfo
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import java.io.File

/**
 * Loads and caches app icons. This is the single place icon theming (icon packs, shapes, legacy
 * reshaping, shadows, custom per-item icons) plugs in; callers only ask for a key's icon.
 *
 * Rendered bitmaps are cached; every call returns a fresh BitmapDrawable around the shared bitmap,
 * so callers may set bounds freely (never mutate the bitmap). Safe to call from any thread.
 * The cache notices icon-style setting changes by itself (each lookup compares the current style),
 * so it doesn't matter in which order preference listeners run.
 */
class IconCache(context: Context, private val apps: AppRepository) {
    private val ctx = context.applicationContext
    private val launcherApps = ctx.getSystemService(LauncherApps::class.java)
    private val densityDpi = ctx.resources.displayMetrics.densityDpi
    private val prefs: SharedPreferences = Prefs.sp(ctx)
    private val lock = Any()

    /** Side of the rendered icon bitmaps: big enough for 150% icons, small enough to cache all apps. */
    val bitmapSize: Int = (ctx.resources.displayMetrics.density * 64).toInt().coerceIn(96, 216)
    private val renderer = IconRenderer(bitmapSize)

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    /** Per-app overrides from the drawer's Edit dialog. */
    val overrides = IconOverrides(ctx)

    private val _version = MutableStateFlow(0)
    /** Bumps whenever cached icons were dropped (style change, package update); rebind on change. */
    val version: StateFlow<Int> = _version

    private var style: IconStyle? = null
    private var pack: IconPack? = null
    private val extraPacks = HashMap<String, IconPack?>()

    // Held strongly: SharedPreferences keeps listeners in a weak map.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && (key.startsWith("icon_") || key.startsWith("icons_"))) currentStyle()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            apps.changes.collect { change ->
                val pkg = when (change) {
                    is AppRepository.Change.Added -> change.packageName
                    is AppRepository.Change.Removed -> change.packageName
                    is AppRepository.Change.Updated -> change.packageName
                }
                val isPack = synchronized(lock) {
                    extraPacks.remove(pkg)
                    (pack?.packageName == pkg || style?.pack == pkg).also { if (it) pack = null }
                }
                if (isPack) invalidate() else invalidate(pkg)
            }
        }
    }

    fun get(key: AppKey): Drawable {
        val ref = overrides.icon(key)
        if (ref != null) resolveRef(ref)?.let { return it }
        return wrap(appBitmap(key))
    }

    /**
     * The app's own unthemed launcher icon as the system hands it out (an [AdaptiveIconDrawable]
     * for adaptive apps), not cached. For callers that need the layers, e.g. drag animations.
     */
    fun rawIcon(key: AppKey, density: Int = densityDpi): Drawable? {
        val user = apps.userFor(key.userSerial) ?: return null
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(key.component)
        val lai = runCatching { launcherApps.resolveActivity(intent, user) }.getOrNull() ?: return null
        return runCatching { lai.getIcon(density) }.getOrNull()
    }

    /** Label for an app honouring the drawer Edit dialog override ("" = hidden). */
    fun labelFor(app: AppInfo): String = overrides.label(app.key) ?: app.label

    /**
     * Icon for a layout item: honours [LayoutItem.customIcon] when set, else the app (or pinned
     * shortcut) icon. Desktop/dock/folder code should always use this rather than [get].
     * Drawer overrides ([overrides]) intentionally don't apply to layout items.
     */
    fun getForItem(item: LayoutItem): Drawable {
        item.customIcon?.let { ref -> resolveRef(ref)?.let { return it } }
        return when (item.type) {
            ItemType.DEEP_SHORTCUT -> shortcutIcon(item) ?: item.appKey?.let { wrap(appBitmap(it)) } ?: default()
            ItemType.INTENT_SHORTCUT -> intentIcon(item) ?: default()
            else -> item.appKey?.let { wrap(appBitmap(it)) } ?: default()
        }
    }

    /**
     * Resolves a custom icon reference ("app:<AppKey>", "file:<name>", "pack:<pkg>/<drawable>").
     * Returns null when the reference no longer resolves (pack uninstalled, file deleted).
     */
    fun resolveRef(ref: String): Drawable? {
        val s = currentStyle()
        val cacheKey = "r:$ref"
        cache.get(cacheKey)?.let { return wrap(it) }
        val bmp: Bitmap = when {
            ref.startsWith(APP) -> AppKey.unflatten(ref.removePrefix(APP))?.let { appBitmap(it) }
            ref.startsWith(FILE) -> {
                val f = File(iconDir(ctx), ref.removePrefix(FILE))
                BitmapFactory.decodeFile(f.path)?.let { renderer.render(BitmapDrawable(ctx.resources, it), IconRenderer.Kind.IMAGE, s) }
            }
            ref.startsWith(PACK) -> {
                val rest = ref.removePrefix(PACK)
                val i = rest.indexOf('/')
                if (i <= 0) null else packDrawable(rest.substring(0, i), rest.substring(i + 1))
                    ?.let { renderer.render(it, IconRenderer.Kind.AS_IS, s) }
            }
            ref.startsWith(BuiltInIcons.SCHEME) -> BuiltInIcons.resolve(ctx, ref)?.let { renderer.render(it, IconRenderer.Kind.AS_IS, s) }
            else -> null
        } ?: return null
        cache.put(cacheKey, bmp)
        return wrap(bmp)
    }

    /** A drawable from any installed icon pack by name (for the icon picker), unrendered. */
    fun packDrawable(packPackage: String, name: String): Drawable? {
        val p = synchronized(lock) {
            if (pack?.packageName == packPackage) pack
            else extraPacks.getOrPut(packPackage) { IconPacks.load(ctx, packPackage) }
        }
        return p?.drawable(name, densityDpi)
    }

    /** Loaded pack (cached) for the picker, or null when it can't be loaded. */
    fun loadPack(packPackage: String): IconPack? = synchronized(lock) {
        if (pack?.packageName == packPackage) pack else extraPacks.getOrPut(packPackage) { IconPacks.load(ctx, packPackage) }
    }

    /** Drops cached icons for a package (after update/uninstall) or everything (theme change). */
    fun invalidate(packageName: String? = null) {
        if (packageName == null) {
            cache.evictAll()
        } else {
            cache.snapshot().keys.filter { it.contains("$packageName/") }.forEach { cache.remove(it) }
        }
        _version.value++
    }

    // ---- internals ----

    private fun currentStyle(): IconStyle {
        val now = IconStyle(
            shape = prefs[Prefs.ICON_SHAPE],
            customRadiusPct = prefs[IconsExtraPrefs.CUSTOM_RADIUS],
            reshapeLegacy = prefs[Prefs.ICON_RESHAPE_LEGACY],
            shadow = prefs[Prefs.ICON_SHADOW],
            legacy71 = prefs[Prefs.ICON_LEGACY_71],
            pack = prefs[Prefs.ICON_PACK],
        )
        var changed = false
        synchronized(lock) {
            if (now != style) {
                if (now.pack != style?.pack) pack = null
                changed = style != null
                style = now
            }
        }
        if (changed) invalidate()
        return now
    }

    private fun currentPack(s: IconStyle): IconPack? {
        if (s.pack.isEmpty()) return null
        return synchronized(lock) {
            pack ?: IconPacks.load(ctx, s.pack).also { pack = it }
        }
    }

    private fun appBitmap(key: AppKey): Bitmap {
        val s = currentStyle()
        val cacheKey = "a:${key.flatten()}"
        cache.get(cacheKey)?.let { return it }
        val user = apps.userFor(key.userSerial)
        val raw = rawIcon(key)
        val p = currentPack(s)
        val packIcon = p?.iconFor(key.component.packageName, key.component.className, densityDpi)
        var bmp = when {
            packIcon != null -> renderer.render(packIcon, IconRenderer.Kind.AS_IS, s)
            raw != null && p != null && p.filter.iconBacks.isNotEmpty() -> renderer.render(packFallback(p, raw), IconRenderer.Kind.AS_IS, s)
            raw != null -> renderer.render(raw, IconRenderer.Kind.APP, s)
            else -> renderer.render(ctx.packageManager.defaultActivityIcon, IconRenderer.Kind.APP, s)
        }
        if (user != null && user != Process.myUserHandle()) {
            val badged = ctx.packageManager.getUserBadgedIcon(BitmapDrawable(ctx.resources, bmp), user)
            bmp = renderer.flatten(badged)
        }
        cache.put(cacheKey, bmp)
        return bmp
    }

    /** Unthemed app on an icon pack's iconback, scaled by the pack's factor. */
    private fun packFallback(p: IconPack, raw: Drawable): Drawable {
        val size = bitmapSize
        val out = createBitmap(size, size)
        val c = Canvas(out)
        val back = p.filter.iconBacks.firstNotNullOfOrNull { p.drawable(it, densityDpi) }
        back?.let { it.setBounds(0, 0, size, size); it.draw(c) }
        val inner = (size * p.filter.scale.coerceIn(0.3f, 1f)).toInt()
        val o = (size - inner) / 2
        raw.setBounds(o, o, o + inner, o + inner)
        raw.draw(c)
        p.filter.iconUpon?.let { p.drawable(it, densityDpi) }?.let { it.setBounds(0, 0, size, size); it.draw(c) }
        return BitmapDrawable(ctx.resources, out)
    }

    private fun shortcutIcon(item: LayoutItem): Drawable? {
        val key = item.appKey ?: return null
        val id = item.intentUri ?: return null
        val cacheKey = "s:${key.component.packageName}/$id#${key.userSerial}"
        cache.get(cacheKey)?.let { return wrap(it) }
        val user = apps.userFor(key.userSerial) ?: return null
        val info = try {
            launcherApps.getShortcuts(
                LauncherApps.ShortcutQuery().setPackage(key.component.packageName).setShortcutIds(listOf(id))
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST),
                user,
            )?.firstOrNull()
        } catch (e: SecurityException) { null } catch (e: IllegalStateException) { null } ?: return null
        val d = runCatching { launcherApps.getShortcutIconDrawable(info, densityDpi) }.getOrNull() ?: return null
        val bmp = renderer.render(d, IconRenderer.Kind.APP, currentStyle())
        cache.put(cacheKey, bmp)
        return wrap(bmp)
    }

    private fun intentIcon(item: LayoutItem): Drawable? {
        val uri = item.intentUri ?: return null
        val intent = runCatching { Intent.parseUri(uri, 0) }.getOrNull() ?: return null
        val d = runCatching { ctx.packageManager.getActivityIcon(intent) }.getOrNull() ?: return null
        return wrap(renderer.render(d, IconRenderer.Kind.APP, currentStyle()))
    }

    private fun default(): Drawable = wrap(renderer.render(ctx.packageManager.defaultActivityIcon, IconRenderer.Kind.APP, currentStyle()))

    private fun wrap(b: Bitmap): Drawable = BitmapDrawable(ctx.resources, b)

    companion object {
        const val APP = "app:"
        const val FILE = "file:"
        const val PACK = "pack:"

        /** Where user-picked icon images are stored ("file:<name>" references). */
        fun iconDir(context: Context): File = File(context.filesDir, "icons").apply { mkdirs() }
    }
}
