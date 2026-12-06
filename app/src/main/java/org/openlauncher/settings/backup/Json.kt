package org.openlauncher.settings.backup

/**
 * Minimal JSON reader/writer for backup files. Kept dependency-free (android.jar's org.json is a
 * stub in local unit tests) so serialization is fully unit-tested.
 *
 * Values map to: object → LinkedHashMap<String, Any?>, array → List<Any?>, string → String,
 * integer → Long, other numbers → Double, true/false → Boolean, null → null.
 */
object Json {

    class ParseException(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value()
        p.ws()
        if (!p.atEnd()) throw ParseException("Trailing data at ${p.pos}")
        return v
    }

    fun stringify(value: Any?, pretty: Boolean = true): String =
        StringBuilder().also { write(it, value, if (pretty) 0 else -1) }.toString()

    private fun write(sb: StringBuilder, v: Any?, indent: Int) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Int, is Long, is Short, is Byte -> sb.append(v.toString())
            is Float -> num(sb, v.toDouble())
            is Double -> num(sb, v)
            is String -> str(sb, v)
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append('{')
                var first = true
                for ((k, value) in v) {
                    if (!first) sb.append(',')
                    first = false
                    newline(sb, indent + 1)
                    str(sb, k.toString())
                    sb.append(if (indent >= 0) ": " else ":")
                    write(sb, value, if (indent >= 0) indent + 1 else -1)
                }
                newline(sb, indent)
                sb.append('}')
            }
            is Iterable<*> -> {
                val list = v.toList()
                if (list.isEmpty()) { sb.append("[]"); return }
                sb.append('[')
                list.forEachIndexed { i, value ->
                    if (i > 0) sb.append(',')
                    newline(sb, indent + 1)
                    write(sb, value, if (indent >= 0) indent + 1 else -1)
                }
                newline(sb, indent)
                sb.append(']')
            }
            is Array<*> -> write(sb, v.toList(), indent)
            else -> str(sb, v.toString())
        }
    }

    private fun newline(sb: StringBuilder, indent: Int) {
        if (indent < 0) return
        sb.append('\n')
        repeat(indent) { sb.append("  ") }
    }

    private fun num(sb: StringBuilder, d: Double) {
        if (d.isNaN() || d.isInfinite()) sb.append("null") else sb.append(d.toString())
    }

    private fun str(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var pos = 0

        fun atEnd() = pos >= s.length

        fun ws() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun value(): Any? {
            if (atEnd()) throw ParseException("Unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw ParseException("Unexpected '$c' at $pos")
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) throw ParseException("Bad literal at $pos")
            pos += word.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            pos++
            ws()
            if (peek() == '}') { pos++; return m }
            while (true) {
                ws()
                if (peek() != '"') throw ParseException("Expected key at $pos")
                val k = string()
                ws()
                expect(':')
                ws()
                m[k] = value()
                ws()
                when (next()) {
                    ',' -> continue
                    '}' -> return m
                    else -> throw ParseException("Expected , or } at ${pos - 1}")
                }
            }
        }

        private fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            pos++
            ws()
            if (peek() == ']') { pos++; return l }
            while (true) {
                ws()
                l += value()
                ws()
                when (next()) {
                    ',' -> continue
                    ']' -> return l
                    else -> throw ParseException("Expected , or ] at ${pos - 1}")
                }
            }
        }

        private fun string(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw ParseException("Unterminated string")
                when (val c = s[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) throw ParseException("Bad escape")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw ParseException("Bad unicode escape")
                                val code = s.substring(pos, pos + 4).toIntOrNull(16) ?: throw ParseException("Bad unicode escape")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw ParseException("Bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun number(): Any {
            val start = pos
            if (peek() == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            var fractional = false
            if (peek() == '.') { fractional = true; pos++; while (pos < s.length && s[pos].isDigit()) pos++ }
            if (peek() == 'e' || peek() == 'E') {
                fractional = true
                pos++
                if (peek() == '+' || peek() == '-') pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            val t = s.substring(start, pos)
            return (if (fractional) t.toDoubleOrNull() else t.toLongOrNull() ?: t.toDoubleOrNull())
                ?: throw ParseException("Bad number '$t'")
        }

        private fun peek(): Char = if (pos < s.length) s[pos] else '\u0000'
        private fun next(): Char = if (pos < s.length) s[pos++] else throw ParseException("Unexpected end")
        private fun expect(c: Char) {
            if (next() != c) throw ParseException("Expected '$c' at ${pos - 1}")
        }
    }
}

/** Thrown when a file is not a backup/export this version understands. */
class BackupFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun Any?.asMap(what: String): Map<String, Any?> {
    @Suppress("UNCHECKED_CAST")
    return this as? Map<String, Any?> ?: throw BackupFormatException("$what is not an object")
}

internal fun Map<String, Any?>.long(key: String, default: Long = 0): Long = (this[key] as? Number)?.toLong() ?: default
internal fun Map<String, Any?>.int(key: String, default: Int = 0): Int = (this[key] as? Number)?.toInt() ?: default
internal fun Map<String, Any?>.str(key: String): String? = this[key] as? String
internal fun Map<String, Any?>.bool(key: String): Boolean = this[key] as? Boolean ?: false
