package org.openlauncher.settings.backup

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Full backup zip:
 *  - manifest.json  {"format":"openlauncher.backup","version":1,"created":<millis>,"appVersion":"..."}
 *  - settings.json  SettingsSerializer export of the settings file
 *  - layout.json    LayoutSerializer full export (widgets included, ids preserved)
 *  - usage.json     SettingsSerializer export of the usage file (format openlauncher.usage)
 *  - icons/...      files from filesDir/icons (custom per-item icons)
 */
object BackupArchive {
    const val FORMAT = "openlauncher.backup"
    const val VERSION = 1
    const val MANIFEST = "manifest.json"
    const val SETTINGS = "settings.json"
    const val LAYOUT = "layout.json"
    const val USAGE = "usage.json"
    const val USAGE_FORMAT = "openlauncher.usage"
    const val ICONS_DIR = "icons/"
    const val PREFIX = "openlauncher-backup-"

    /** Upper bound per entry and in total, so a hostile zip cannot exhaust memory. */
    private const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 128L * 1024 * 1024

    fun fileName(timeMillis: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val f = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply { timeZone = zone }
        return PREFIX + f.format(Date(timeMillis)) + ".zip"
    }

    fun manifestJson(created: Long, appVersion: String): String =
        Json.stringify(linkedMapOf("format" to FORMAT, "version" to VERSION, "created" to created, "appVersion" to appVersion))

    /** Validates the manifest and returns its creation time. */
    fun checkManifest(entries: Map<String, ByteArray>): Long {
        val bytes = entries[MANIFEST] ?: throw BackupFormatException("Not an OpenLauncher backup")
        val m = try { Json.parse(bytes.decodeToString()) } catch (e: Json.ParseException) { throw BackupFormatException("Bad manifest", e) }
            .asMap("manifest")
        if (m["format"] != FORMAT) throw BackupFormatException("Not an OpenLauncher backup")
        if (m.int("version") > VERSION) throw BackupFormatException("Backup is from a newer version")
        return m.long("created")
    }

    fun write(out: OutputStream, entries: Map<String, ByteArray>) {
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                require(isSafeName(name)) { "Unsafe entry name $name" }
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    fun read(input: InputStream): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                if (!isSafeName(e.name)) throw BackupFormatException("Unsafe entry ${e.name}")
                val bos = ByteArrayOutputStream()
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    bos.write(buf, 0, n)
                    total += n
                    if (bos.size() > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw BackupFormatException("Backup too large")
                }
                out[e.name] = bos.toByteArray()
            }
        }
        return out
    }

    /** Relative, no traversal, no backslashes: entries can be written under a target dir safely. */
    fun isSafeName(name: String): Boolean =
        name.isNotEmpty() && !name.startsWith("/") && '\\' !in name && name.split('/').none { it == ".." || it == "." } &&
            !name.contains('\u0000')

    /** Icon entries as (relative path inside the icons dir → bytes). */
    fun iconEntries(entries: Map<String, ByteArray>): Map<String, ByteArray> =
        entries.filterKeys { it.startsWith(ICONS_DIR) && it.length > ICONS_DIR.length }
            .mapKeys { it.key.substring(ICONS_DIR.length) }
}
