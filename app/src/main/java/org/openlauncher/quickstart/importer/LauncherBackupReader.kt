package org.openlauncher.quickstart.importer

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import org.openlauncher.R
import org.openlauncher.settings.backup.LayoutSerializer
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream

/** What a picked file turned out to be. */
sealed class ParsedSource {
    data class Favorites(val kind: SourceKind, val rows: List<FavoriteRow>, val info: SourceInfo) : ParsedSource()
    data class OpenLauncherLayout(val json: String) : ParsedSource()
    data class Failure(val message: Int) : ParsedSource()
}

/**
 * Reads a layout backup picked with ACTION_OPEN_DOCUMENT: Nova (.novabackup) and Lawnchair
 * (.lawnchairbackup) zips, any zip or bare SQLite file holding a Launcher3-style `favorites` table,
 * and OpenLauncher's portable layout JSON. Blocking; call off the main thread.
 *
 * Only database and preference entries are extracted, to fixed names in a private cache folder
 * (entry names never become paths), with size caps so a hostile zip can't fill storage.
 */
class LauncherBackupReader(private val ctx: Context) {

    private val workDir = File(ctx.cacheDir, "quickstart_import")

    fun read(uri: Uri): ParsedSource {
        workDir.deleteRecursively()
        workDir.mkdirs()
        return try {
            val name = displayName(uri)
            val input = ctx.contentResolver.openInputStream(uri) ?: return ParsedSource.Failure(R.string.quickstart_import_unreadable)
            BufferedInputStream(input).use { readStream(it, name) }
        } catch (e: SecurityException) {
            ParsedSource.Failure(R.string.quickstart_import_unreadable)
        } catch (e: java.io.IOException) {
            ParsedSource.Failure(R.string.quickstart_import_unreadable)
        } catch (e: android.database.sqlite.SQLiteException) {
            ParsedSource.Failure(R.string.quickstart_import_bad_database)
        } catch (e: TooLargeException) {
            ParsedSource.Failure(R.string.quickstart_import_too_large)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun readStream(input: BufferedInputStream, name: String?): ParsedSource {
        input.mark(64)
        val head = ByteArray(32)
        val n = input.read(head).coerceAtLeast(0)
        input.reset()
        return when (BackupSniffer.format(head.copyOf(n))) {
            FileFormat.ZIP -> readZip(input, name)
            FileFormat.SQLITE -> {
                val db = File(workDir, "import.db")
                db.outputStream().use { copyCapped(input, it, MAX_ENTRY) }
                readDatabase(db, SourceKind.LAUNCHER3, BackupSniffer.gridFromDbName(name.orEmpty()))
            }
            FileFormat.JSON -> {
                val text = input.readCapped(MAX_JSON).decodeToString()
                when (LayoutSerializer.formatOf(text)) {
                    LayoutSerializer.PORTABLE_FORMAT -> ParsedSource.OpenLauncherLayout(text)
                    LayoutSerializer.FULL_FORMAT, "openlauncher.backup" -> ParsedSource.Failure(R.string.quickstart_import_use_restore)
                    else -> ParsedSource.Failure(R.string.quickstart_import_unsupported)
                }
            }
            FileFormat.OTHER -> ParsedSource.Failure(R.string.quickstart_import_unsupported)
        }
    }

    private fun readZip(input: InputStream, name: String?): ParsedSource {
        val names = ArrayList<String>()
        val files = HashMap<String, File>()
        val prefsXml = ArrayList<String>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                names += e.name
                if (names.size > MAX_ENTRIES) throw TooLargeException()
                val lower = e.name.lowercase()
                when {
                    lower.endsWith(".db") || lower.endsWith(".db-wal") || lower.endsWith(".db-journal") -> {
                        val f = File(workDir, "entry_${files.size}")
                        total += f.outputStream().use { copyCapped(zip, it, MAX_ENTRY) }
                        files[e.name] = f
                    }
                    lower.endsWith(".xml") && prefsXml.size < 8 -> {
                        val bytes = zip.readCapped(MAX_XML)
                        total += bytes.size
                        prefsXml += bytes.decodeToString()
                    }
                }
                if (total > MAX_TOTAL) throw TooLargeException()
            }
        }
        val kind = BackupSniffer.kindOfZip(names, name)
        if (kind == SourceKind.OPENLAUNCHER_BACKUP) return ParsedSource.Failure(R.string.quickstart_import_use_restore)
        val dbName = BackupSniffer.pickDatabase(names) ?: return ParsedSource.Failure(R.string.quickstart_import_no_layout)
        val db = File(workDir, "import.db")
        files.getValue(dbName).renameTo(db)
        files["$dbName-wal"]?.renameTo(File(workDir, "import.db-wal"))
        files["$dbName-journal"]?.renameTo(File(workDir, "import.db-journal"))
        val grid = BackupSniffer.gridFromDbName(dbName) ?: prefsXml.firstNotNullOfOrNull { BackupSniffer.gridFromPrefsXml(it) }
        return readDatabase(db, if (kind == SourceKind.UNKNOWN) SourceKind.LAUNCHER3 else kind, grid)
    }

    private fun readDatabase(file: File, kind: SourceKind, grid: GridSize?): ParsedSource {
        // Read-write on our private copy: a WAL-mode file can't be opened read-only without its -shm.
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        db.use {
            val tables = HashSet<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) tables += c.getString(0).lowercase()
            }
            if ("favorites" !in tables) return ParsedSource.Failure(R.string.quickstart_import_no_layout)
            val ranks = if ("workspacescreens" in tables) readScreenRanks(db) else null
            val rows = ArrayList<FavoriteRow>()
            var metaGrid: GridSize? = null
            db.rawQuery("SELECT * FROM favorites", null).use { c ->
                val col = Columns(c)
                while (c.moveToNext() && rows.size < MAX_ROWS) {
                    val type = col.int("itemType") ?: continue
                    // Nova 9 stores a metadata row (_id -1, itemType -1) whose spans are the desktop
                    // grid. It is not an item: don't count it as skipped.
                    if (type < 0 || (col.long("_id") ?: 0) < 0) {
                        val cols = col.int("spanX")
                        val rowCount = col.int("spanY")
                        if (cols != null && rowCount != null && cols in 2..20 && rowCount in 2..20) metaGrid = GridSize(cols, rowCount)
                        continue
                    }
                    rows += FavoriteRow(
                        id = col.long("_id") ?: continue,
                        itemType = type,
                        container = col.long("container") ?: FavoriteContainers.DESKTOP,
                        screen = col.long("screen") ?: 0,
                        cellX = col.int("cellX") ?: 0,
                        cellY = col.int("cellY") ?: 0,
                        spanX = col.int("spanX") ?: 1,
                        spanY = col.int("spanY") ?: 1,
                        title = col.string("title"),
                        intent = col.string("intent"),
                        rank = col.int("rank"),
                        profileId = col.long("profileId"),
                        icon = if (type == FavoriteTypes.SHORTCUT) col.blob("icon")?.takeIf { it.size <= MAX_ICON } else null,
                    )
                }
            }
            if (rows.isEmpty()) return ParsedSource.Failure(R.string.quickstart_import_empty)
            return ParsedSource.Favorites(kind, rows, SourceInfo(grid ?: metaGrid, ranks))
        }
    }

    private fun readScreenRanks(db: SQLiteDatabase): Map<Long, Int>? = runCatching {
        val out = HashMap<Long, Int>()
        db.rawQuery("SELECT _id, screenRank FROM workspaceScreens", null).use { c ->
            while (c.moveToNext()) out[c.getLong(0)] = c.getInt(1)
        }
        out.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** Column access by name; missing columns and NULLs read as null. */
    private class Columns(private val c: Cursor) {
        private val idx = HashMap<String, Int>()
        private fun i(name: String) = idx.getOrPut(name) { c.getColumnIndex(name) }
        fun long(name: String): Long? = i(name).takeIf { it >= 0 && !c.isNull(it) }?.let { runCatching { c.getLong(it) }.getOrNull() }
        fun int(name: String): Int? = i(name).takeIf { it >= 0 && !c.isNull(it) }?.let { runCatching { c.getInt(it) }.getOrNull() }
        fun string(name: String): String? = i(name).takeIf { it >= 0 && !c.isNull(it) }?.let { runCatching { c.getString(it) }.getOrNull() }
        fun blob(name: String): ByteArray? = i(name).takeIf { it >= 0 && !c.isNull(it) }?.let { runCatching { c.getBlob(it) }.getOrNull() }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    private class TooLargeException : RuntimeException()

    private fun copyCapped(input: InputStream, out: OutputStream, cap: Long): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            total += r
            if (total > cap) throw TooLargeException()
            out.write(buf, 0, r)
        }
        return total
    }

    private fun InputStream.readCapped(cap: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        copyCapped(this, out, cap)
        return out.toByteArray()
    }

    private companion object {
        const val MAX_ENTRY = 64L * 1024 * 1024
        const val MAX_TOTAL = 160L * 1024 * 1024
        const val MAX_JSON = 16L * 1024 * 1024
        const val MAX_XML = 2L * 1024 * 1024
        const val MAX_ENTRIES = 10_000
        const val MAX_ROWS = 5_000
        const val MAX_ICON = 512 * 1024
    }
}
