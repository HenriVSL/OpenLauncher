package org.openlauncher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/**
 * Single source of truth for the home layout. Holds every [LayoutItem] in memory and mirrors
 * every change to [LayoutDatabase]. The layout is small (hundreds of rows at most), so writes are
 * synchronous; call from the main thread.
 *
 * UI observes [items] and re-binds; never cache LayoutItem instances across changes since they are
 * immutable copies.
 */
class LayoutRepository(private val db: LayoutDatabase) {

    private val _items = MutableStateFlow<List<LayoutItem>>(emptyList())
    val items: StateFlow<List<LayoutItem>> = _items

    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val list = ArrayList<LayoutItem>()
        db.readableDatabase.query(LayoutDatabase.TABLE, null, null, null, null, null, "_id").use { c ->
            while (c.moveToNext()) list += LayoutDatabase.fromCursor(c)
        }
        _items.value = list
    }

    val isEmpty: Boolean get() = _items.value.isEmpty()

    fun get(id: Long): LayoutItem? = _items.value.firstOrNull { it.id == id }

    fun inContainer(container: Long): List<LayoutItem> = _items.value.filter { it.container == container }

    fun desktopPage(screen: Int): List<LayoutItem> =
        _items.value.filter { it.container == Container.DESKTOP && it.screen == screen }

    fun folderContents(folderId: Long): List<LayoutItem> =
        _items.value.filter { it.container == folderId }.sortedBy { it.cellX }

    /** Inserts [item] (its id is ignored) and returns the stored copy with its new id. */
    fun add(item: LayoutItem): LayoutItem {
        val id = db.writableDatabase.insertOrThrow(LayoutDatabase.TABLE, null, LayoutDatabase.toValues(item))
        val stored = item.copy(id = id)
        _items.value = _items.value + stored
        return stored
    }

    fun update(item: LayoutItem) {
        db.writableDatabase.update(LayoutDatabase.TABLE, LayoutDatabase.toValues(item), "_id=?", arrayOf(item.id.toString()))
        _items.value = _items.value.map { if (it.id == item.id) item else it }
    }

    /** Applies several updates as one transaction and one emission. */
    fun updateAll(changed: Collection<LayoutItem>) {
        if (changed.isEmpty()) return
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            for (item in changed) w.update(LayoutDatabase.TABLE, LayoutDatabase.toValues(item), "_id=?", arrayOf(item.id.toString()))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        val byId = changed.associateBy { it.id }
        _items.value = _items.value.map { byId[it.id] ?: it }
    }

    /** Removes the item; removing a folder also removes its contents. */
    fun remove(id: Long) {
        val ids = HashSet<Long>()
        ids += id
        if (get(id)?.type == ItemType.FOLDER) ids += _items.value.filter { it.container == id }.map { it.id }
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            for (x in ids) w.delete(LayoutDatabase.TABLE, "_id=?", arrayOf(x.toString()))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        _items.value = _items.value.filter { it.id !in ids }
    }

    /** Re-inserts previously removed items with their old ids (for Undo). */
    fun restore(removed: Collection<LayoutItem>) {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            for (item in removed) {
                val v = LayoutDatabase.toValues(item).apply { put("_id", item.id) }
                w.insertOrThrow(LayoutDatabase.TABLE, null, v)
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        _items.value = _items.value + removed
    }

    /** Deletes everything (Reset to default / before restoring a backup). */
    fun clear() {
        db.writableDatabase.delete(LayoutDatabase.TABLE, null, null)
        _items.value = emptyList()
    }
}
