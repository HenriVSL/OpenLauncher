package org.openlauncher.quickstart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openlauncher.quickstart.importer.BackupSniffer
import org.openlauncher.quickstart.importer.FileFormat
import org.openlauncher.quickstart.importer.GridSize
import org.openlauncher.quickstart.importer.IntentUri
import org.openlauncher.quickstart.importer.SourceKind

class ImportSniffingTest {

    @Test fun parsesLauncherIntent() {
        val i = IntentUri.parse("#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;launchFlags=0x10200000;component=com.android.chrome/com.google.android.apps.chrome.Main;end")!!
        assertEquals("android.intent.action.MAIN", i.action)
        assertEquals("com.android.chrome/com.google.android.apps.chrome.Main", i.component)
        assertEquals("com.android.chrome", i.targetPackage)
    }

    @Test fun expandsShortClassNames() {
        assertEquals("com.foo/com.foo.Main", IntentUri.parse("#Intent;component=com.foo/.Main;end")!!.component)
        assertNull(IntentUri.expandComponent("nonsense"))
    }

    @Test fun readsDeepShortcutIdAndPackage() {
        val i = IntentUri.parse("#Intent;action=android.intent.action.MAIN;category=com.android.launcher3.DEEP_SHORTCUT;package=com.whatsapp;S.shortcut_id=jid%3A123%40s.whatsapp.net;end")!!
        assertEquals("com.whatsapp", i.targetPackage)
        assertEquals("jid:123@s.whatsapp.net", i.shortcutId)
    }

    @Test fun decodesUtf8AndKeepsPlus() {
        assertEquals("Café+1", IntentUri.decode("Caf%C3%A9+1"))
        assertEquals("100%", IntentUri.decode("100%"))
    }

    @Test fun rejectsNonIntents() {
        assertNull(IntentUri.parse(null))
        assertNull(IntentUri.parse("https://example.com"))
    }

    @Test fun normalizesIntentScheme() {
        assertEquals("#Intent;action=x;end", IntentUri.normalize("intent:#Intent;action=x;end"))
        assertEquals("tel:1#Intent;end", IntentUri.normalize("tel:1#Intent;end"))
    }

    @Test fun detectsFileFormats() {
        assertEquals(FileFormat.ZIP, BackupSniffer.format(byteArrayOf(0x50, 0x4B, 3, 4, 0)))
        assertEquals(FileFormat.SQLITE, BackupSniffer.format("SQLite format 3\u0000rest".toByteArray()))
        assertEquals(FileFormat.JSON, BackupSniffer.format("  \n{\"format\":1}".toByteArray()))
        assertEquals(FileFormat.JSON, BackupSniffer.format(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), '{'.code.toByte())))
        assertEquals(FileFormat.OTHER, BackupSniffer.format("hello".toByteArray()))
    }

    @Test fun detectsLaunchers() {
        assertEquals(SourceKind.NOVA, BackupSniffer.kindOfZip(listOf("launcher.db", "com.teslacoilsw.launcher_preferences.xml"), "document:42"))
        assertEquals(SourceKind.NOVA, BackupSniffer.kindOfZip(listOf("launcher.db"), "2024-01-01.novabackup"))
        assertEquals(SourceKind.LAWNCHAIR, BackupSniffer.kindOfZip(listOf("launcher.db", "info.pb"), "Lawnchair.lawnchairbackup"))
        assertEquals(SourceKind.LAUNCHER3, BackupSniffer.kindOfZip(listOf("databases/launcher_4_by_5.db"), "backup.zip"))
        assertEquals(SourceKind.OPENLAUNCHER_BACKUP, BackupSniffer.kindOfZip(listOf("manifest.json", "layout.json", "settings.json"), "x.zip"))
        assertEquals(SourceKind.UNKNOWN, BackupSniffer.kindOfZip(listOf("photo.jpg"), "photos.zip"))
    }

    @Test fun picksLauncherDatabase() {
        assertEquals("a/launcher.db", BackupSniffer.pickDatabase(listOf("a/launcher_4_by_4.db", "a/launcher.db", "a/other.db")))
        assertEquals("launcher_5_by_6.db", BackupSniffer.pickDatabase(listOf("launcher_4_by_4.db", "launcher_5_by_6.db", "widgetpreviews.db")))
        assertNull(BackupSniffer.pickDatabase(listOf("prefs.xml")))
        assertEquals(GridSize(5, 6), BackupSniffer.gridFromDbName("x/launcher_5_by_6.db"))
        assertNull(BackupSniffer.gridFromDbName("launcher.db"))
    }

    @Test fun readsGridFromPreferences() {
        val xml = """
            <map>
                <int name="dock_grid_cols" value="7" />
                <int name="desktop_grid_cols" value="6" />
                <int name="desktop_grid_rows" value="7" />
                <string name="drawer_grid_rows">9</string>
            </map>
        """.trimIndent()
        assertEquals(GridSize(6, 7), BackupSniffer.gridFromPrefsXml(xml))
        assertNull(BackupSniffer.gridFromPrefsXml("<map><boolean name=\"x\" value=\"true\"/></map>"))
    }

    @Test fun readsNovaGridString() {
        // Real Nova 9.0.5 backup: rows × columns, with a subgrid suffix.
        val xml = """
            <map>
                <int name="dock_grid_cols" value="5" />
                <string name="desktop_grid">6x5 subgrid</string>
                <string name="drawer_grid">6x5</string>
                <string name="drawer_grid_land">5x6</string>
            </map>
        """.trimIndent()
        assertEquals(GridSize(5, 6), BackupSniffer.gridFromPrefsXml(xml))
        assertEquals(GridSize(4, 7), BackupSniffer.gridFromPrefsXml("<map><string name=\"desktop_grid\">7x4</string></map>"))
    }
}
