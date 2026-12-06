package org.openlauncher.icons

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.util.LruCache
import org.openlauncher.data.AppRepository
import org.openlauncher.model.AppKey
import org.openlauncher.model.LayoutItem

/**
 * Loads and caches app icons. This is the single place icon theming (icon packs, shapes, legacy
 * reshaping, custom per-item icons) plugs in; callers only ask for a key's icon.
 *
 * Returned drawables are shared; call `mutate()` before tinting or changing bounds-dependent state.
 */
class IconCache(context: Context, private val apps: AppRepository) {
    private val ctx = context.applicationContext
    private val launcherApps = ctx.getSystemService(LauncherApps::class.java)
    private val density = ctx.resources.displayMetrics.densityDpi
    private val cache = LruCache<AppKey, Drawable>(400)

    fun get(key: AppKey): Drawable {
        cache.get(key)?.let { return it }
        val d = load(key) ?: ctx.packageManager.defaultActivityIcon
        cache.put(key, d)
        return d
    }

    /**
     * Icon for a layout item: honours [LayoutItem.customIcon] when set, else the app icon.
     * Desktop/dock/folder code should always use this rather than [get].
     */
    fun getForItem(item: LayoutItem): Drawable {
        // TODO(popup/icons agent): resolve item.customIcon ("pack:", "app:", "file:").
        return item.appKey?.let { get(it) } ?: ctx.packageManager.defaultActivityIcon
    }

    private fun load(key: AppKey): Drawable? {
        val user = apps.userFor(key.userSerial) ?: return null
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(key.component)
        val lai = runCatching { launcherApps.resolveActivity(intent, user) }.getOrNull() ?: return null
        return runCatching { lai.getBadgedIcon(density) }.getOrNull()
    }

    /** Drops cached icons for a package (after update/uninstall) or everything (theme change). */
    fun invalidate(packageName: String? = null) {
        if (packageName == null) {
            cache.evictAll()
        } else {
            cache.snapshot().keys.filter { it.component.packageName == packageName }.forEach { cache.remove(it) }
        }
    }
}
