package org.openlauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.search.logic.MiniJson
import org.openlauncher.search.logic.WebSuggestionParser

class WebSuggestionParserTest {
    @Test fun google() {
        val body = """["cal",["calculator","calendar","Calendar","cal \"poly\"","café"],[],{"google:suggesttype":[]}]"""
        assertEquals(listOf("calculator", "calendar", "cal \"poly\"", "café"), WebSuggestionParser.parseGoogle(body))
    }

    @Test fun duckDuckGo() {
        val body = """[{"phrase":"cal poly"},{"phrase":"calculator"},{"other":1}]"""
        assertEquals(listOf("cal poly", "calculator"), WebSuggestionParser.parseDuckDuckGo(body))
    }

    @Test fun limitAndGarbage() {
        val body = """["q",["a","b","c","d","e","f","g"]]"""
        assertEquals(3, WebSuggestionParser.parseGoogle(body, 3).size)
        assertTrue(WebSuggestionParser.parseGoogle("<html>").isEmpty())
        assertTrue(WebSuggestionParser.parseDuckDuckGo("").isEmpty())
        assertTrue(WebSuggestionParser.parseGoogle("""{"a":1}""").isEmpty())
    }

    @Test fun miniJson() {
        assertEquals(listOf(1.0, true, null, "x", mapOf("k" to listOf<Any?>())), MiniJson.parse(""" [1, true, null, "x", {"k": []}] """))
        assertEquals("ä\n", MiniJson.parse("\"\\u00e4\\n\""))
        assertNull(MiniJson.parse("[1,"))
        assertNull(MiniJson.parse("[1] x"))
        assertNull(MiniJson.parse("\"unterminated"))
    }
}
