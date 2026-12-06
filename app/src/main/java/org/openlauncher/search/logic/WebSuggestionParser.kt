package org.openlauncher.search.logic

/**
 * Parses web suggestion responses. Pure Kotlin (with a minimal JSON reader) because org.json is
 * stubbed in local unit tests.
 *
 * - Google (client=firefox): `["query", ["s1", "s2", ...], ...]`
 * - DuckDuckGo (/ac/):        `[{"phrase": "s1"}, {"phrase": "s2"}, ...]`
 */
object WebSuggestionParser {

    const val GOOGLE_URL = "https://suggestqueries.google.com/complete/search?client=firefox&q="
    const val DUCKDUCKGO_URL = "https://duckduckgo.com/ac/?q="

    fun parseGoogle(body: String, limit: Int = 5): List<String> {
        val root = MiniJson.parse(body) as? List<*> ?: return emptyList()
        val list = root.getOrNull(1) as? List<*> ?: return emptyList()
        return clean(list.filterIsInstance<String>(), limit)
    }

    fun parseDuckDuckGo(body: String, limit: Int = 5): List<String> {
        val root = MiniJson.parse(body) as? List<*> ?: return emptyList()
        return clean(root.mapNotNull { (it as? Map<*, *>)?.get("phrase") as? String }, limit)
    }

    private fun clean(list: List<String>, limit: Int) =
        list.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(limit)
}

/** Just enough JSON: objects → Map, arrays → List, strings, numbers (Double), booleans, null. */
object MiniJson {
    class JsonException(msg: String) : Exception(msg)

    /** Parses [s], returning null on malformed input. */
    fun parse(s: String): Any? = try {
        val r = Reader(s)
        r.ws()
        val v = r.value()
        r.ws()
        if (r.i != s.length) throw JsonException("trailing data")
        v
    } catch (e: JsonException) {
        null
    } catch (e: IndexOutOfBoundsException) {
        null
    }

    private class Reader(val s: String) {
        var i = 0

        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            if (i >= s.length) throw JsonException("eof")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw JsonException("unexpected $c")
            }
        }

        fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) throw JsonException("bad literal")
            i += word.length
            return v
        }

        fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw JsonException("bad number")
        }

        fun str(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(i, i + 4)
                                sb.append(hex.toIntOrNull(16)?.toChar() ?: throw JsonException("bad escape"))
                                i += 4
                            }
                            else -> throw JsonException("bad escape")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun arr(): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            ws()
            if (s[i] == ']') { i++; return out }
            while (true) {
                ws(); out += value(); ws()
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return out
                    else -> throw JsonException("expected , or ]")
                }
            }
        }

        fun obj(): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (s[i] == '}') { i++; return out }
            while (true) {
                ws()
                if (s[i] != '"') throw JsonException("expected key")
                val k = str()
                ws()
                if (s[i++] != ':') throw JsonException("expected :")
                ws()
                out[k] = value()
                ws()
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return out
                    else -> throw JsonException("expected , or }")
                }
            }
        }
    }
}
