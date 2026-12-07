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
 *  - "color_seed", "color_accent1" … "color_neutral2": Custom color overrides when not managed
 *    (ARGB, 0 or absent = unset); see [WidgetColorSpec]
 *  - "h": height in dp of a feed widget (container FEED); its width is always the page width
 */
object WidgetExtras {
    const val PADDING = "padding"
    const val FEED_HEIGHT = "h"
    const val MANAGED = "managed"
    const val COLOR_SEED = "color_seed"
    private fun slotKey(slot: WidgetColorSlot) = "color_" + slot.key

    private fun obj(extras: String?): JSONObject =
        extras?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    fun paddingEnabled(extras: String?): Boolean = obj(extras).optBoolean(PADDING, true)
    fun withPadding(extras: String?, enabled: Boolean): String = obj(extras).put(PADDING, enabled).toString()
    /** Feed widget height in dp, or 0 when unset. */
    fun feedHeightDp(extras: String?): Int = obj(extras).optInt(FEED_HEIGHT, 0)
    fun withFeedHeight(extras: String?, dp: Int): String = obj(extras).put(FEED_HEIGHT, dp).toString()
    /** [extras] without the feed height, to tell a resize apart from changes that need a new view. */
    fun withoutFeedHeight(extras: String?): String = obj(extras).apply { remove(FEED_HEIGHT) }.toString()

    fun isManaged(extras: String?): Boolean = obj(extras).optBoolean(MANAGED, false)
    fun withManaged(extras: String?, managed: Boolean): String = obj(extras).put(MANAGED, managed).toString()

    fun colorSpec(extras: String?): WidgetColorSpec {
        val o = obj(extras)
        return WidgetColorSpec(
            managed = o.optBoolean(MANAGED, false),
            seed = o.optInt(COLOR_SEED, 0),
            slots = WidgetColorSlot.entries.associateWith { o.optInt(slotKey(it), 0) }.filterValues { it != 0 },
        )
    }

    fun withColorSpec(extras: String?, spec: WidgetColorSpec): String {
        val o = obj(extras).put(MANAGED, spec.managed)
        if (spec.seed != 0) o.put(COLOR_SEED, spec.seed) else o.remove(COLOR_SEED)
        for (slot in WidgetColorSlot.entries) {
            val c = spec.slots[slot] ?: 0
            if (c != 0) o.put(slotKey(slot), c) else o.remove(slotKey(slot))
        }
        return o.toString()
    }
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
        return sizeOptionsDp((g.cellWidthPx * spanX / d).toInt(), (g.cellHeightPx * spanY / d).toInt())
    }

    /** Width of a feed widget in dp: the window width minus the feed's side padding. */
    fun feedWidthDp(context: Context): Int {
        val dm = context.resources.displayMetrics
        var w = dm.widthPixels
        if (Build.VERSION.SDK_INT >= 30) context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds?.let { w = it.width() }
        return (w / dm.density).toInt() - 2 * FEED_SIDE_PADDING_DP
    }

    /** Side padding of the feed page (dp); widgets span the rest of the width. */
    const val FEED_SIDE_PADDING_DP = 16

    /** Size options for [item]: feed widgets use the page width and their stored height, others their cells. */
    fun optionsFor(context: Context, item: org.openlauncher.model.LayoutItem): Bundle =
        if (item.container == org.openlauncher.model.Container.FEED) {
            sizeOptionsDp(feedWidthDp(context), WidgetExtras.feedHeightDp(item.extras).takeIf { it > 0 } ?: 160)
        } else sizeOptions(context, item.spanX, item.spanY)

    fun sizeOptionsDp(wDp: Int, hDp: Int): Bundle {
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
