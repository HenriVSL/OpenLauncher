package org.openlauncher.settings.backup

import org.openlauncher.model.Container
import org.openlauncher.model.ItemType

/**
 * Plain mirror of a LayoutItem row with the component as a string, so serialization does not touch
 * android.content.ComponentName (a stub in unit tests). Converted in [BackupMapper].
 */
data class BackupItem(
    val id: Long,
    val type: ItemType,
    val container: Long,
    val screen: Int = 0,
    val cellX: Int = 0,
    val cellY: Int = 0,
    val spanX: Int = 1,
    val spanY: Int = 1,
    val subX: Int = 0,
    val subY: Int = 0,
    /** Flattened ComponentName. */
    val component: String? = null,
    val userSerial: Long? = null,
    val title: String? = null,
    val intentUri: String? = null,
    val appWidgetId: Int = -1,
    val customIcon: String? = null,
    val swipeUp: String? = null,
    val swipeDown: String? = null,
    val swipeToOpen: Boolean = false,
    val extras: String? = null,
)

/** An item from a portable layout file: no user serial, only whether it belonged to a work profile. */
data class PortableItem(val item: BackupItem, val work: Boolean)

/** Result of matching a portable layout to this device. */
data class ImportPlan(val items: List<BackupItem>, val skipped: Int)

/**
 * Two layout encodings:
 *  - **full** (inside a backup zip): every row and column, ids preserved, restored as-is on the
 *    same device.
 *  - **portable** (Export home layout): apps, folders and shortcuts keyed by component, no user
 *    serials, widget ids or custom icon files; matched to installed apps on import.
 */
object LayoutSerializer {
    const val PORTABLE_FORMAT = "openlauncher.layout"
    const val FULL_FORMAT = "openlauncher.layout.full"
    const val VERSION = 1

    /** Types a portable export carries. App widgets are bound to this device and stay behind. */
    val PORTABLE_TYPES = setOf(ItemType.APP, ItemType.FOLDER, ItemType.DEEP_SHORTCUT, ItemType.INTENT_SHORTCUT, ItemType.SEARCH_WIDGET)

    // ---- full ----

    fun toFullJson(items: List<BackupItem>): String =
        Json.stringify(linkedMapOf("format" to FULL_FORMAT, "version" to VERSION, "items" to items.map { encode(it, full = true) }))

    fun fromFullJson(json: String): List<BackupItem> {
        val root = parseRoot(json, FULL_FORMAT)
        return (root["items"] as? List<*>).orEmpty().map { decode(it.asMap("item")) }
    }

    // ---- portable ----

    /**
     * [columns]/[rows] record the desktop grid the layout was made on, so an import can offer it
     * instead of guessing it from where the items happen to sit (0 = not recorded).
     */
    fun toPortableJson(items: List<BackupItem>, mainSerial: Long, columns: Int = 0, rows: Int = 0): String {
        val kept = portableSubset(items)
        val encoded = kept.map { item ->
            encode(item, full = false).apply {
                if (item.userSerial != null && item.userSerial != mainSerial) put("profile", "work")
            }
        }
        val root = linkedMapOf<String, Any?>("format" to PORTABLE_FORMAT, "version" to VERSION)
        if (columns > 0 && rows > 0) root["grid"] = linkedMapOf("columns" to columns, "rows" to rows)
        root["items"] = encoded
        return Json.stringify(root)
    }

    /** Desktop grid (columns to rows) recorded in a portable layout, or null for older files. */
    fun portableGrid(json: String): Pair<Int, Int>? = runCatching {
        val grid = (Json.parse(json) as? Map<*, *>)?.get("grid") as? Map<*, *> ?: return null
        val c = (grid["columns"] as? Number)?.toInt() ?: return null
        val r = (grid["rows"] as? Number)?.toInt() ?: return null
        if (c > 0 && r > 0) c to r else null
    }.getOrNull()

    fun fromPortableJson(json: String): List<PortableItem> {
        val root = parseRoot(json, PORTABLE_FORMAT)
        return (root["items"] as? List<*>).orEmpty().map {
            val m = it.asMap("item")
            PortableItem(decode(m).copy(userSerial = null), m.str("profile") == "work")
        }
    }

    /** Items worth exporting: portable types, and folder contents only when their folder is exported. */
    fun portableSubset(items: List<BackupItem>): List<BackupItem> {
        val typed = items.filter { it.type in PORTABLE_TYPES }
        val folderIds = typed.filter { it.type == ItemType.FOLDER }.map { it.id }.toSet()
        return typed.filter { it.container < 0 || it.container in folderIds }
    }

    /**
     * Matches a portable layout to this device: assigns user serials, drops apps/shortcuts whose
     * component is not installed, drops orphans and empty folders, and renumbers ids from [firstId]
     * (remapping folder containers) so the result can go straight into LayoutRepository.restore.
     */
    fun planImport(
        portable: List<PortableItem>,
        firstId: Long,
        mainSerial: Long,
        workSerial: Long?,
        isInstalled: (component: String, serial: Long) -> Boolean,
    ): ImportPlan {
        var skipped = 0
        val resolved = ArrayList<BackupItem>()
        for (p in portable) {
            val serial = if (p.work) workSerial else mainSerial
            if (serial == null) { skipped++; continue }
            val needsApp = p.item.type == ItemType.APP || p.item.type == ItemType.DEEP_SHORTCUT
            val comp = p.item.component
            if (needsApp && (comp == null || !isInstalled(comp, serial))) { skipped++; continue }
            if (p.item.type !in PORTABLE_TYPES) { skipped++; continue }
            val hasUser = comp != null && p.item.type != ItemType.FOLDER && p.item.type != ItemType.SEARCH_WIDGET
            resolved += p.item.copy(userSerial = if (hasUser) serial else null)
        }
        // Drop items inside folders that are not in the file, then folders left empty.
        val folderIds = resolved.filter { it.type == ItemType.FOLDER }.map { it.id }.toSet()
        val placed = resolved.filter { it.container < 0 || it.container in folderIds }
        skipped += resolved.size - placed.size
        val nonEmpty = placed.filter { it.container > 0 }.map { it.container }.toSet()
        val final = placed.filter { it.type != ItemType.FOLDER || it.id in nonEmpty }

        val idMap = HashMap<Long, Long>()
        var next = firstId
        for (item in final) idMap[item.id] = next++
        val renumbered = final.map { item ->
            item.copy(id = idMap.getValue(item.id), container = if (item.container > 0) idMap.getValue(item.container) else item.container)
        }
        return ImportPlan(renumbered, skipped)
    }

    /** Custom icon references that mean the same on another device: icon-pack and built-in icons. */
    fun isPortableIconRef(ref: String): Boolean = ref.startsWith("pack:") || ref.startsWith("builtin:")

    /** Reads the "format" field of any OpenLauncher JSON file, or null when it is not one. */
    fun formatOf(json: String): String? =
        runCatching { (Json.parse(json) as? Map<*, *>)?.get("format") as? String }.getOrNull()

    private fun parseRoot(json: String, format: String): Map<String, Any?> {
        val root = try { Json.parse(json) } catch (e: Json.ParseException) { throw BackupFormatException("Not JSON", e) }
            .asMap("Layout file")
        if (root["format"] != format) throw BackupFormatException("Not a layout file")
        if (root.int("version") > VERSION) throw BackupFormatException("Layout file is from a newer version")
        return root
    }

    private fun encode(i: BackupItem, full: Boolean): LinkedHashMap<String, Any?> {
        val m = linkedMapOf<String, Any?>(
            "id" to i.id,
            "type" to i.type.name,
            "container" to containerName(i.container),
            "screen" to i.screen,
            "cellX" to i.cellX,
            "cellY" to i.cellY,
            "spanX" to i.spanX,
            "spanY" to i.spanY,
        )
        if (i.subX != 0) m["subX"] = i.subX
        if (i.subY != 0) m["subY"] = i.subY
        i.component?.let { m["component"] = it }
        i.title?.let { m["title"] = it }
        i.intentUri?.let { m["intentUri"] = it }
        i.swipeUp?.let { m["swipeUp"] = it }
        i.swipeDown?.let { m["swipeDown"] = it }
        if (i.swipeToOpen) m["swipeToOpen"] = true
        i.extras?.let { m["extras"] = it }
        if (full) {
            i.userSerial?.let { m["userSerial"] = it }
            if (i.appWidgetId != -1) m["appWidgetId"] = i.appWidgetId
            i.customIcon?.let { m["customIcon"] = it }
        } else {
            // Icon-pack and built-in references are portable; app-keyed and file icons are not.
            i.customIcon?.takeIf { isPortableIconRef(it) }?.let { m["customIcon"] = it }
        }
        return m
    }

    private fun decode(m: Map<String, Any?>): BackupItem {
        val type = ItemType.entries.firstOrNull { it.name == m.str("type") }
            ?: throw BackupFormatException("Unknown item type ${m["type"]}")
        return BackupItem(
            id = m.long("id"),
            type = type,
            container = parseContainer(m["container"]),
            screen = m.int("screen"),
            cellX = m.int("cellX"),
            cellY = m.int("cellY"),
            spanX = m.int("spanX", 1),
            spanY = m.int("spanY", 1),
            subX = m.int("subX"),
            subY = m.int("subY"),
            component = m.str("component"),
            userSerial = (m["userSerial"] as? Number)?.toLong(),
            title = m.str("title"),
            intentUri = m.str("intentUri"),
            appWidgetId = m.int("appWidgetId", -1),
            customIcon = m.str("customIcon"),
            swipeUp = m.str("swipeUp"),
            swipeDown = m.str("swipeDown"),
            swipeToOpen = m.bool("swipeToOpen"),
            extras = m.str("extras"),
        )
    }

    private fun containerName(c: Long): Any = when (c) {
        Container.DESKTOP -> "desktop"
        Container.DOCK -> "dock"
        Container.DRAWER_FOLDER_ROOT -> "drawer"
        Container.FEED -> "feed"
        else -> c
    }

    private fun parseContainer(v: Any?): Long = when (v) {
        "desktop" -> Container.DESKTOP
        "dock" -> Container.DOCK
        "drawer" -> Container.DRAWER_FOLDER_ROOT
        "feed" -> Container.FEED
        is Number -> v.toLong()
        else -> throw BackupFormatException("Bad container $v")
    }
}
