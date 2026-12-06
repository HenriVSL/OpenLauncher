package org.openlauncher.settings.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsonTest {
    @Test fun roundTripsNestedValues() {
        val v = linkedMapOf(
            "s" to "a\"b\\c\n\u0001é",
            "i" to 42L,
            "neg" to -7L,
            "d" to 1.5,
            "t" to true,
            "f" to false,
            "n" to null,
            "list" to listOf(1L, "x", listOf<Any?>(), mapOf<String, Any?>()),
            "obj" to linkedMapOf("k" to "v"),
        )
        assertEquals(v, Json.parse(Json.stringify(v)))
        assertEquals(v, Json.parse(Json.stringify(v, pretty = false)))
    }

    @Test fun parsesNumbersAndEscapes() {
        assertEquals(3L, Json.parse("3"))
        assertEquals(2.5e3, Json.parse("2.5e3"))
        assertEquals("é/", Json.parse("\"\\u00e9\\/\""))
        assertNull(Json.parse(" null "))
    }

    @Test(expected = Json.ParseException::class) fun rejectsTrailingGarbage() { Json.parse("{} x") }

    @Test(expected = Json.ParseException::class) fun rejectsUnterminated() { Json.parse("{\"a\": [1, 2") }

    @Test fun nanBecomesNull() { assertEquals("null", Json.stringify(Double.NaN)) }
}
