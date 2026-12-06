package org.openlauncher.settings.backup

/**
 * Typed export of a SharedPreferences dump (`sp.all`). Types are kept explicitly because JSON
 * cannot tell an Int from a Long or a Float from a Double, and SharedPreferences getters throw on
 * a type mismatch.
 *
 * ```json
 * {"format":"openlauncher.settings","version":1,
 *  "entries":{"home_rows":{"type":"int","value":6}, "drawer_hidden_apps":{"type":"string_set","value":[...]}}}
 * ```
 */
object SettingsSerializer {
    const val FORMAT = "openlauncher.settings"
    const val VERSION = 1

    /**
     * [files]: other SharedPreferences files of the launcher (drawer groups, icon overrides...),
     * by file name, written under "files" so older readers simply ignore them.
     */
    fun toJson(entries: Map<String, Any?>, format: String = FORMAT, files: Map<String, Map<String, Any?>> = emptyMap()): String {
        val root = linkedMapOf<String, Any?>("format" to format, "version" to VERSION, "entries" to encodeEntries(entries))
        if (files.isNotEmpty()) root["files"] = files.keys.sorted().associateWithTo(LinkedHashMap()) { encodeEntries(files.getValue(it)) }
        return Json.stringify(root)
    }

    /** The extra preference files of a settings export (empty for files written without them). */
    fun filesFromJson(json: String, format: String = FORMAT): Map<String, Map<String, Any?>> {
        val root = try { Json.parse(json) } catch (e: Json.ParseException) { throw BackupFormatException("Not JSON", e) }
            .asMap("Settings file")
        if (root["format"] != format) throw BackupFormatException("Not a settings file")
        val files = root["files"] as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Map<String, Any?>>()
        for ((name, entries) in files) {
            if (name !is String || entries !is Map<*, *>) continue
            @Suppress("UNCHECKED_CAST")
            out[name] = decodeEntries(entries as Map<String, Any?>)
        }
        return out
    }

    /** Parses a settings export; throws [BackupFormatException] on anything else. */
    fun fromJson(json: String, format: String = FORMAT): Map<String, Any?> {
        val root = try { Json.parse(json) } catch (e: Json.ParseException) { throw BackupFormatException("Not JSON", e) }
            .asMap("Settings file")
        if (root["format"] != format) throw BackupFormatException("Not a settings file")
        if (root.int("version") > VERSION) throw BackupFormatException("Settings file is from a newer version")
        return decodeEntries(root["entries"].asMap("entries"))
    }

    fun encodeEntries(entries: Map<String, Any?>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (key in entries.keys.sorted()) {
            val v = entries[key] ?: continue
            val (type, value) = when (v) {
                is Boolean -> "bool" to v
                is Int -> "int" to v
                is Long -> "long" to v
                is Float -> "float" to v.toDouble()
                is String -> "string" to v
                is Set<*> -> "string_set" to v.map { it.toString() }.sorted()
                else -> continue
            }
            out[key] = linkedMapOf("type" to type, "value" to value)
        }
        return out
    }

    fun decodeEntries(obj: Map<String, Any?>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((key, raw) in obj) {
            val e = raw as? Map<*, *> ?: continue
            val v = e["value"]
            out[key] = when (e["type"]) {
                "bool" -> v as? Boolean
                "int" -> (v as? Number)?.toInt()
                "long" -> (v as? Number)?.toLong()
                "float" -> (v as? Number)?.toFloat()
                "string" -> v as? String
                "string_set" -> (v as? List<*>)?.mapNotNull { it as? String }?.toSet()
                else -> null // unknown type from a future version: skip
            } ?: continue
        }
        return out
    }
}
