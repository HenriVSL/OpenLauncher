package org.openlauncher.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserHandle
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.model.AppKey
import java.text.Collator

/** One previewable entry in the widget sheet. */
sealed class SheetEntry {
    abstract val label: String
    abstract val spanX: Int
    abstract val spanY: Int

    data class Provider(val info: AppWidgetProviderInfo, override val label: String, override val spanX: Int, override val spanY: Int) : SheetEntry()

    /** A legacy ACTION_CREATE_SHORTCUT activity; [kind] is a BuiltInKinds.CREATE_SHORTCUT_PREFIX kind. */
    data class CreateShortcut(val activity: LauncherActivityInfo, val kind: String, override val label: String) : SheetEntry() {
        override val spanX get() = 1
        override val spanY get() = 1
    }

    data class BuiltIn(val kind: String, override val label: String, val iconRes: Int, override val spanX: Int, override val spanY: Int, val isWidget: Boolean) : SheetEntry()
}

/** One app row of the sheet. */
class SheetGroup(
    val key: String,
    val label: String,
    val icon: Drawable?,
    val entries: List<SheetEntry>,
) {
    val widgetCount get() = entries.count { it is SheetEntry.Provider || (it is SheetEntry.BuiltIn && it.isWidget) }
    val shortcutCount get() = entries.size - widgetCount
}

/** Collects widget providers and shortcut-config activities for every profile, grouped per app. */
class WidgetCatalog(private val context: Context) {

    private val pm = context.packageManager
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val awm = AppWidgetManager.getInstance(context)
    private val density = context.resources.displayMetrics.densityDpi

    /** Heavy (IPC + label loading); call off the main thread. */
    fun load(): List<SheetGroup> {
        val calc = GridMetrics.calculator(context)
        val grid = GridMetrics.estimate(context)
        val own = context.packageName
        data class Bucket(val pkg: String, val user: UserHandle, val entries: MutableList<SheetEntry> = ArrayList())
        val buckets = LinkedHashMap<String, Bucket>()
        fun bucket(pkg: String, user: UserHandle) =
            buckets.getOrPut("$pkg#${context.app.apps.serialFor(user)}") { Bucket(pkg, user) }

        for (user in launcherApps.profiles) {
            val providers = runCatching { awm.getInstalledProvidersForProfile(user) }.getOrDefault(emptyList())
            for (info in providers) {
                val pkg = info.provider.packageName
                if (pkg == own) continue
                if (Build.VERSION.SDK_INT >= 28 && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER != 0) continue
                val spans = calc.spansFor(
                    info.minWidth, info.minHeight,
                    if (Build.VERSION.SDK_INT >= 31) info.targetCellWidth else 0,
                    if (Build.VERSION.SDK_INT >= 31) info.targetCellHeight else 0,
                )
                val label = runCatching { info.loadLabel(pm) }.getOrNull()?.trim().orEmpty().ifEmpty { info.provider.shortClassName }
                bucket(pkg, user).entries += SheetEntry.Provider(info, label, spans.spanX, spans.spanY)
            }
            val configs = runCatching { launcherApps.getShortcutConfigActivityList(null, user) }.getOrDefault(emptyList())
            for (lai in configs) {
                val pkg = lai.componentName.packageName
                if (pkg == own) continue
                val kind = BuiltInKinds.CREATE_SHORTCUT_PREFIX + AppKey(lai.componentName, context.app.apps.serialFor(user)).flatten()
                val label = lai.label?.toString()?.trim().orEmpty().ifEmpty { pkg }
                bucket(pkg, user).entries += SheetEntry.CreateShortcut(lai, kind, label)
            }
        }

        val collator = Collator.getInstance()
        val groups = buckets.map { (key, b) ->
            val sorted = b.entries.sortedWith(compareBy<SheetEntry> { if (it is SheetEntry.Provider) 0 else 1 }.thenComparator { a, c -> collator.compare(a.label, c.label) })
            SheetGroup(key, appLabel(b.pkg, b.user), appIcon(b.pkg, b.user), sorted)
        }.sortedWith { a, b -> collator.compare(a.label, b.label) }

        return listOf(builtInGroup(grid.columns)) + groups
    }

    private fun builtInGroup(columns: Int): SheetGroup {
        val entries = listOf(
            SheetEntry.BuiltIn(BuiltInKinds.SEARCH_BAR, context.getString(R.string.widgets_builtin_search_bar), R.drawable.widgets_ic_search, minOf(4, columns), 1, isWidget = true),
            SheetEntry.BuiltIn(BuiltInKinds.LAUNCHER_ACTION, context.getString(R.string.widgets_builtin_launcher_action), R.drawable.widgets_ic_action, 1, 1, isWidget = false),
            SheetEntry.BuiltIn(BuiltInKinds.ACTIVITY, context.getString(R.string.widgets_builtin_activity), R.drawable.widgets_ic_activity, 1, 1, isWidget = false),
            SheetEntry.BuiltIn(BuiltInKinds.APPS_OR_FOLDER, context.getString(R.string.widgets_builtin_apps_or_folder), R.drawable.widgets_ic_apps, 1, 1, isWidget = false),
        )
        return SheetGroup(BUILT_IN_KEY, context.getString(R.string.app_name), pm.getApplicationIcon(context.applicationInfo), entries)
    }

    private fun appLabel(pkg: String, user: UserHandle): String {
        val serial = context.app.apps.serialFor(user)
        context.app.apps.findByPackage(pkg).firstOrNull { it.key.userSerial == serial }?.let { return it.label }
        val ai = runCatching { launcherApps.getApplicationInfo(pkg, 0, user) }.getOrNull()
        return ai?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: pkg
    }

    private fun appIcon(pkg: String, user: UserHandle): Drawable? {
        val serial = context.app.apps.serialFor(user)
        context.app.apps.findByPackage(pkg).firstOrNull { it.key.userSerial == serial }?.let { return context.app.icons.get(it.key) }
        val ai = runCatching { launcherApps.getApplicationInfo(pkg, 0, user) }.getOrNull() ?: return null
        val icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull() ?: return null
        return if (user == Process.myUserHandle()) icon else pm.getUserBadgedIcon(icon, user)
    }

    fun shortcutIcon(entry: SheetEntry.CreateShortcut): Drawable? = runCatching { entry.activity.getIcon(density) }.getOrNull()

    companion object {
        const val BUILT_IN_KEY = "openlauncher#builtin"

        /** A round accent-coloured icon with a white glyph, used for built-in shortcut items. */
        fun builtInIcon(context: Context, iconRes: Int, sizePx: Int): Drawable {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val bg = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0xFF3F6FD8.toInt())
            c.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
            ContextCompat.getDrawable(context, iconRes)?.mutate()?.let { glyph ->
                val inset = sizePx / 4
                glyph.setBounds(inset, inset, sizePx - inset, sizePx - inset)
                glyph.setTint(MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimary, 0xFFFFFFFF.toInt()))
                glyph.draw(c)
            }
            return BitmapDrawable(context.resources, bmp)
        }
    }
}
