package org.openlauncher.settings.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @Test fun fileNameHasTimestamp() {
        assertEquals("openlauncher-backup-20261207-133005.zip", BackupArchive.fileName(1796650205000L, TimeZone.getTimeZone("UTC")))
    }

    @Test fun zipRoundTrip() {
        val entries = linkedMapOf(
            BackupArchive.MANIFEST to BackupArchive.manifestJson(123L, "0.1.0").encodeToByteArray(),
            BackupArchive.SETTINGS to SettingsSerializer.toJson(mapOf("home_rows" to 7)).encodeToByteArray(),
            BackupArchive.LAYOUT to LayoutSerializer.toFullJson(listOf(BackupItem(1, ItemType.APP, Container.DOCK, component = "a/.A", userSerial = 0))).encodeToByteArray(),
            "icons/sub/x.png" to byteArrayOf(1, 2, 3),
        )
        val bos = ByteArrayOutputStream()
        BackupArchive.write(bos, entries)
        val back = BackupArchive.read(ByteArrayInputStream(bos.toByteArray()))
        assertEquals(entries.keys, back.keys)
        for (k in entries.keys) assertArrayEquals(entries[k], back[k])
        assertEquals(123L, BackupArchive.checkManifest(back))
        assertEquals(mapOf<String, Any?>("home_rows" to 7), SettingsSerializer.fromJson(back.getValue(BackupArchive.SETTINGS).decodeToString()))
        assertEquals(setOf("sub/x.png"), BackupArchive.iconEntries(back).keys)
    }

    @Test fun rejectsTraversal() {
        assertFalse(BackupArchive.isSafeName("../evil"))
        assertFalse(BackupArchive.isSafeName("icons/../../x"))
        assertFalse(BackupArchive.isSafeName("/abs"))
        assertFalse(BackupArchive.isSafeName("a\\b"))
        assertTrue(BackupArchive.isSafeName("icons/a.png"))
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { it.putNextEntry(ZipEntry("../x")); it.write(1); it.closeEntry() }
        try {
            BackupArchive.read(ByteArrayInputStream(bos.toByteArray()))
            throw AssertionError("expected failure")
        } catch (e: BackupFormatException) { /* expected */ }
    }

    @Test(expected = BackupFormatException::class) fun missingManifest() {
        BackupArchive.checkManifest(mapOf("settings.json" to ByteArray(0)))
    }
}
