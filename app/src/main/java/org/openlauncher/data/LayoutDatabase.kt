package org.openlauncher.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ComponentName
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/** SQLite store for the home layout (desktop, dock, folders, widgets). See [LayoutRepository]. */
class LayoutDatabase(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE $TABLE (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                type INTEGER NOT NULL,
                container INTEGER NOT NULL,
                screen INTEGER NOT NULL DEFAULT 0,
                cellX INTEGER NOT NULL DEFAULT 0,
                cellY INTEGER NOT NULL DEFAULT 0,
                spanX INTEGER NOT NULL DEFAULT 1,
                spanY INTEGER NOT NULL DEFAULT 1,
                subX INTEGER NOT NULL DEFAULT 0,
                subY INTEGER NOT NULL DEFAULT 0,
                component TEXT,
                userSerial INTEGER,
                title TEXT,
                intentUri TEXT,
                appWidgetId INTEGER NOT NULL DEFAULT -1,
                customIcon TEXT,
                swipeUp TEXT,
                swipeDown TEXT,
                swipeToOpen INTEGER NOT NULL DEFAULT 0,
                extras TEXT
            )"""
        )
        db.execSQL("CREATE INDEX idx_container ON $TABLE(container)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Add migrations here as the schema evolves; never drop user layouts.
    }

    companion object {
        const val NAME = "layout.db"
        const val VERSION = 1
        const val TABLE = "items"

        fun toValues(item: LayoutItem) = ContentValues().apply {
            put("type", item.type.id)
            put("container", item.container)
            put("screen", item.screen)
            put("cellX", item.cellX)
            put("cellY", item.cellY)
            put("spanX", item.spanX)
            put("spanY", item.spanY)
            put("subX", item.subX)
            put("subY", item.subY)
            put("component", item.appKey?.component?.flattenToString())
            put("userSerial", item.appKey?.userSerial)
            put("title", item.title)
            put("intentUri", item.intentUri)
            put("appWidgetId", item.appWidgetId)
            put("customIcon", item.customIcon)
            put("swipeUp", item.swipeUpAction)
            put("swipeDown", item.swipeDownAction)
            put("swipeToOpen", if (item.swipeToOpen) 1 else 0)
            put("extras", item.extras)
        }

        fun fromCursor(c: Cursor): LayoutItem {
            fun str(col: String) = c.getColumnIndexOrThrow(col).let { if (c.isNull(it)) null else c.getString(it) }
            fun int(col: String) = c.getInt(c.getColumnIndexOrThrow(col))
            val component = str("component")?.let { ComponentName.unflattenFromString(it) }
            val serialIdx = c.getColumnIndexOrThrow("userSerial")
            val key = if (component != null && !c.isNull(serialIdx)) AppKey(component, c.getLong(serialIdx)) else null
            return LayoutItem(
                id = c.getLong(c.getColumnIndexOrThrow("_id")),
                type = ItemType.of(int("type")),
                container = c.getLong(c.getColumnIndexOrThrow("container")),
                screen = int("screen"),
                cellX = int("cellX"),
                cellY = int("cellY"),
                spanX = int("spanX"),
                spanY = int("spanY"),
                subX = int("subX"),
                subY = int("subY"),
                appKey = key,
                title = str("title"),
                intentUri = str("intentUri"),
                appWidgetId = int("appWidgetId"),
                customIcon = str("customIcon"),
                swipeUpAction = str("swipeUp"),
                swipeDownAction = str("swipeDown"),
                swipeToOpen = int("swipeToOpen") != 0,
                extras = str("extras"),
            )
        }
    }
}
