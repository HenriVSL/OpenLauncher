package org.openlauncher.quickstart.importer

/** Which launcher a picked file came from. */
enum class SourceKind { NOVA, LAWNCHAIR, LAUNCHER3, OPENLAUNCHER_LAYOUT, OPENLAUNCHER_BACKUP, UNKNOWN }

/** Container format of a picked file, from its first bytes. */
enum class FileFormat { ZIP, SQLITE, JSON, OTHER }

/**
 * Recognises launcher backup files without trusting the file name alone (file managers often
 * hand over "document:1234"): the magic bytes decide the container, entry names and the file
 * name decide the launcher.
 */
object BackupSniffer {

    fun format(head: ByteArray): FileFormat = when {
        head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() &&
            head[2].toInt() == 3 && head[3].toInt() == 4 -> FileFormat.ZIP
        head.size >= 15 && String(head, 0, 15, Charsets.US_ASCII) == "SQLite format 3" -> FileFormat.SQLITE
        // Skip whitespace and a UTF-8 byte order mark before the opening brace.
        head.map { it.toInt() and 0xFF }.dropWhile { it.toChar().isWhitespace() || it == 0xEF || it == 0xBB || it == 0xBF }
            .firstOrNull() == '{'.code -> FileFormat.JSON
        else -> FileFormat.OTHER
    }

    /** Launcher for a zip, from its entry names and the picked file's display name. */
    fun kindOfZip(entries: Collection<String>, displayName: String?): SourceKind {
        val name = displayName.orEmpty().lowercase()
        val lower = entries.map { it.lowercase() }
        return when {
            lower.any { it == "manifest.json" } && lower.any { it == "layout.json" } -> SourceKind.OPENLAUNCHER_BACKUP
            name.endsWith(".novabackup") || lower.any { "teslacoilsw" in it || "nova" in it } -> SourceKind.NOVA
            name.endsWith(".lawnchairbackup") || lower.any { "lawnchair" in it } -> SourceKind.LAWNCHAIR
            pickDatabase(entries) != null -> SourceKind.LAUNCHER3
            else -> SourceKind.UNKNOWN
        }
    }

    /**
     * The launcher database inside a backup zip. Launcher3 names grid-specific databases
     * `launcher_<cols>_by_<rows>.db`; plain `launcher.db` wins, then the largest grid.
     */
    fun pickDatabase(entries: Collection<String>): String? {
        val dbs = entries.filter { e ->
            val base = e.substringAfterLast('/').lowercase()
            base.endsWith(".db") && !e.endsWith("/")
        }
        if (dbs.isEmpty()) return null
        dbs.firstOrNull { it.substringAfterLast('/').equals("launcher.db", ignoreCase = true) }?.let { return it }
        val launcherDbs = dbs.filter { "launcher" in it.substringAfterLast('/').lowercase() }
        val pool = launcherDbs.ifEmpty { dbs }
        return pool.maxByOrNull { gridFromDbName(it)?.let { g -> g.columns * g.rows } ?: 0 }
    }

    private val DB_GRID = Regex("""launcher_(\d+)_by_(\d+)\.db$""", RegexOption.IGNORE_CASE)

    /** `launcher_5_by_6.db` → 5 columns × 6 rows. */
    fun gridFromDbName(name: String): GridSize? {
        val m = DB_GRID.find(name.substringAfterLast('/')) ?: return null
        val c = m.groupValues[1].toIntOrNull() ?: return null
        val r = m.groupValues[2].toIntOrNull() ?: return null
        return if (c in 1..20 && r in 1..20) GridSize(c, r) else null
    }

    private val NOVA_GRID = Regex("""<string\s+name="desktop_grid">\s*(\d+)\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)

    private val PREF_INT = Regex("""<(?:int|string|long)\s+name="([^"]+)"\s+value="(\d+)"\s*/?>|<string\s+name="([^"]+)">(\d+)</string>""")

    /**
     * Desktop grid from a SharedPreferences XML in the backup (Nova and older Lawnchair keep it
     * there). Looks for keys that mention the desktop/workspace grid and columns or rows; an
     * unrecognised file yields null and the grid is inferred from item positions instead.
     */
    fun gridFromPrefsXml(xml: String): GridSize? {
        // Nova 8+ keeps one string, rows × columns: <string name="desktop_grid">6x5 subgrid</string>.
        NOVA_GRID.find(xml)?.let { m ->
            val rows = m.groupValues[1].toInt()
            val cols = m.groupValues[2].toInt()
            if (rows in 2..20 && cols in 2..20) return GridSize(cols, rows)
        }
        var cols: Int? = null
        var rows: Int? = null
        for (m in PREF_INT.findAll(xml)) {
            val key = (m.groupValues[1].ifEmpty { m.groupValues[3] }).lowercase()
            val value = (m.groupValues[2].ifEmpty { m.groupValues[4] }).toIntOrNull() ?: continue
            if (value !in 2..20) continue
            val aboutDesktop = ("desktop" in key || "workspace" in key || "home" in key) &&
                "dock" !in key && "drawer" !in key && "folder" !in key && "hotseat" !in key
            if (!aboutDesktop) continue
            if (cols == null && ("col" in key)) cols = value
            if (rows == null && ("row" in key)) rows = value
        }
        return if (cols != null && rows != null) GridSize(cols, rows) else null
    }
}
