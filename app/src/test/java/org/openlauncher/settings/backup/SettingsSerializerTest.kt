package org.openlauncher.settings.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSerializerTest {
    private val sample: Map<String, Any?> = mapOf(
        "home_rows" to 6,
        "home_labels" to true,
        "big" to (1L shl 40),
        "ratio" to 0.25f,
        "search_providers" to "google,custom:My%2Csite|https://x/?q=%s",
        "drawer_hidden_apps" to setOf("b/b.B#0", "a/a.A#0"),
    )

    @Test fun roundTripKeepsTypes() {
        val back = SettingsSerializer.fromJson(SettingsSerializer.toJson(sample))
        assertEquals(sample, back)
        assertTrue(back["home_rows"] is Int)
        assertTrue(back["big"] is Long)
        assertTrue(back["ratio"] is Float)
        assertTrue(back["drawer_hidden_apps"] is Set<*>)
    }

    @Test fun skipsNullsAndUnknownTypes() {
        val json = """{"format":"openlauncher.settings","version":1,"entries":{
            "a":{"type":"int","value":1},"b":{"type":"blob","value":"x"},"c":{"type":"int","value":"bad"}}}"""
        assertEquals(mapOf<String, Any?>("a" to 1), SettingsSerializer.fromJson(json))
        assertFalse("n" in SettingsSerializer.encodeEntries(mapOf("n" to null)))
    }

    @Test(expected = BackupFormatException::class) fun rejectsOtherFormats() {
        SettingsSerializer.fromJson("""{"format":"openlauncher.layout","version":1,"items":[]}""")
    }

    @Test(expected = BackupFormatException::class) fun rejectsNewerVersion() {
        SettingsSerializer.fromJson("""{"format":"openlauncher.settings","version":99,"entries":{}}""")
    }

    @Test(expected = BackupFormatException::class) fun rejectsNonJson() {
        SettingsSerializer.fromJson("PK\u0003\u0004")
    }

    @Test fun customFormatForUsage() {
        val json = SettingsSerializer.toJson(mapOf("k" to "v"), format = BackupArchive.USAGE_FORMAT)
        assertEquals(mapOf<String, Any?>("k" to "v"), SettingsSerializer.fromJson(json, BackupArchive.USAGE_FORMAT))
    }
}
