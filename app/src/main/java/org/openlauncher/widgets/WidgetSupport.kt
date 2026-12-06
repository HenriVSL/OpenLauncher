package org.openlauncher.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.WindowManager
import org.json.JSONObject
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import java.io.File
import java.util.UUID

/** Kinds for [org.openlauncher.DragPayload.BuiltIn] produced by the widget sheet. */
object BuiltInKinds {
    const val SEARCH_BAR = "search_bar"
    const val LAUNCHER_ACTION = "launcher_action"
    const val ACTIVITY = "activity"
    const val APPS_OR_FOLDER = "apps_or_folder"
    /** "create_shortcut:<AppKey.flatten()>" — a legacy ACTION_CREATE_SHORTCUT activity of another app. */
    const val CREATE_SHORTCUT_PREFIX = "create_shortcut:"
}

/**
 * Keys this package stores in [org.openlauncher.model.LayoutItem.extras] for widgets:
 *  - "padding": false drops the widget's built-in padding (default true)
 *  - "managed": true when the widget follows the launcher colour theme (Custom color sheet)
 */
object WidgetExtras {
    const val PADDING = "padding"
    const val MANAGED = "managed"

    private fun obj(extras: String?): JSONObject =
        extras?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    fun paddingEnabled(extras: String?): Boolean = obj(extras).optBoolean(PADDING, true)
    fun withPadding(extras: String?, enabled: Boolean): String = obj(extras).put(PADDING, enabled).toString()
    fun isManaged(extras: String?): Boolean = obj(extras).optBoolean(MANAGED, false)
    fun withManaged(extras: String?, managed: Boolean): String = obj(extras).put(MANAGED, managed).toString()
}

/**
 * Desktop cell size estimate, used for widget spans and the size options sent to providers. The
 * home package owns the real grid; this mirrors its shape (screen minus status bar, nav bar, dock,
 * search bar and page indicator, split into Prefs rows × columns) closely enough for span rounding.
 */
object GridMetrics {
    data class Grid(val columns: Int, val rows: Int, val cellWidthPx: Int, val cellHeightPx: Int)

    fun estimate(context: Context): Grid {
        val prefs = context.app.prefs
        val columns = prefs[Prefs.HOME_COLUMNS].coerceAtLeast(1)
        val rows = prefs[Prefs.HOME_ROWS].coerceAtLeast(1)
        val dm = context.resources.displayMetrics
        var w = dm.widthPixels
        var h = dm.heightPixels
        if (Build.VERSION.SDK_INT >= 30) {
            context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds?.let {
                w = it.width(); h = it.height()
            }
        }
        val d = dm.density
        val reserved = (24 + 48 + 96 + 64 + 16) * d // status, nav, dock, search bar, indicator
        val cellW = w / columns
        val cellH = ((h - reserved) / rows).toInt().coerceAtLeast((48 * d).toInt())
        return Grid(columns, rows, cellW, cellH)
    }

    fun calculator(context: Context): WidgetSpanCalculator {
        val g = estimate(context)
        return WidgetSpanCalculator(g.cellWidthPx, g.cellHeightPx, g.columns, g.rows)
    }

    fun spansFor(context: Context, info: AppWidgetProviderInfo): WidgetSpanCalculator.Spans {
        val tw = if (Build.VERSION.SDK_INT >= 31) info.targetCellWidth else 0
        val th = if (Build.VERSION.SDK_INT >= 31) info.targetCellHeight else 0
        return calculator(context).spansFor(info.minWidth, info.minHeight, tw, th)
    }

    /** AppWidget size options for a widget of [spanX]×[spanY] cells. */
    fun sizeOptions(context: Context, spanX: Int, spanY: Int): Bundle {
        val g = estimate(context)
        val d = context.resources.displayMetrics.density
        val wDp = (g.cellWidthPx * spanX / d).toInt()
        val hDp = (g.cellHeightPx * spanY / d).toInt()
        return Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp)
            if (Build.VERSION.SDK_INT >= 31) {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(wDp.toFloat(), hDp.toFloat())))
            }
        }
    }
}

/** Saves shortcut icons under filesDir/icons; items reference them as customIcon "file:<name>". */
object IconFileStore {
    const val DIR = "icons"

    fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    /** Returns the customIcon reference ("file:<name>"), or null when saving failed. */
    fun save(context: Context, bitmap: Bitmap): String? = runCatching {
        val name = "shortcut_${UUID.randomUUID()}.png"
        File(dir(context), name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        "file:$name"
    }.getOrNull()

    fun save(context: Context, drawable: Drawable?, sizePx: Int): String? = drawable?.let { save(context, toBitmap(it, sizePx)) }

    fun toBitmap(d: Drawable, sizePx: Int): Bitmap {
        if (d is BitmapDrawable && d.bitmap != null) return d.bitmap
        val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else sizePx
        val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else sizePx
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val old = d.copyBounds()
        d.setBounds(0, 0, w, h)
        d.draw(c)
        d.bounds = old
        return b
    }
}
