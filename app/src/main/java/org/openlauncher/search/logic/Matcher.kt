package org.openlauncher.search.logic

import java.text.Normalizer

/**
 * Keyword matching for search results. Pure Kotlin so ranking is unit-tested and deterministic.
 *
 * A match has a [Quality] tier (how the query was found in the label) and the label indices that
 * matched, used to render matched letters in bold. Matching ignores case and diacritics
 * ("cafe" finds "Café") while indices always refer to the original label.
 */
object Matcher {

    /** Higher is better. Gaps between tiers leave room for future tiers without reordering. */
    enum class Quality(val score: Int) {
        /** All query characters in order, starting at a word start ("gmal" → "Gmail"). */
        SUBSEQUENCE(20),
        /** Query found inside a word ("lend" → "Calendar"). */
        SUBSTRING(40),
        /** Query matches word initials ("gm" → "Google Maps"). */
        INITIALS(60),
        /** Query matches the start of a later word ("maps" → "Google Maps"). */
        WORD_PREFIX(70),
        /** Label starts with the query ("cal" → "Calculator"). */
        PREFIX(90),
        /** Label equals the query. */
        EXACT(100),
    }

    data class Match(val quality: Quality, val indices: List<Int>)

    /** Folds one char for comparison: lowercase, diacritics removed. Keeps a 1:1 index mapping. */
    fun fold(c: Char): Char {
        val lower = c.lowercaseChar()
        if (lower.code < 0x80) return lower
        val decomposed = Normalizer.normalize(lower.toString(), Normalizer.Form.NFD)
        for (d in decomposed) {
            if (Character.getType(d) != Character.NON_SPACING_MARK.toInt()) return d
        }
        return lower
    }

    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(fold(c))
        return sb.toString()
    }

    /** Word starts: index 0, after a non-letter/digit, and camelCase humps ("WhatsApp" → W, A). */
    fun wordStarts(label: String): List<Int> {
        val out = ArrayList<Int>()
        for (i in label.indices) {
            val c = label[i]
            if (!c.isLetterOrDigit()) continue
            if (i == 0) { out += i; continue }
            val p = label[i - 1]
            if (!p.isLetterOrDigit() || (c.isUpperCase() && p.isLowerCase()) || (c.isDigit() != p.isDigit())) out += i
        }
        return out
    }

    fun match(rawQuery: String, label: String): Match? {
        val q = fold(rawQuery.trim()).replace(Regex("\\s+"), " ")
        if (q.isEmpty() || label.isEmpty()) return null
        val l = fold(label)

        if (l == q) return Match(Quality.EXACT, label.indices.toList())
        if (l.startsWith(q)) return Match(Quality.PREFIX, (q.indices).toList())

        val starts = wordStarts(label)
        for (s in starts) {
            if (s > 0 && l.startsWith(q, s)) return Match(Quality.WORD_PREFIX, (s until s + q.length).toList())
        }

        // Multi-word queries: every query word must prefix a label word, in order ("goo ma").
        val qWords = q.split(' ').filter { it.isNotEmpty() }
        if (qWords.size > 1) {
            val idx = ArrayList<Int>()
            var wi = 0
            for (w in qWords) {
                var found = false
                while (wi < starts.size) {
                    val s = starts[wi++]
                    if (l.startsWith(w, s)) { idx += (s until s + w.length); found = true; break }
                }
                if (!found) { idx.clear(); break }
            }
            if (idx.isNotEmpty()) return Match(Quality.WORD_PREFIX, idx)
        }

        if (q.length >= 2 && !q.contains(' ') && starts.size >= q.length) {
            // Initials: each query char is the first letter of consecutive-or-later words.
            val idx = ArrayList<Int>()
            var si = 0
            for (ch in q) {
                while (si < starts.size && l[starts[si]] != ch) si++
                if (si == starts.size) break
                idx += starts[si++]
            }
            if (idx.size == q.length && idx[0] == 0) return Match(Quality.INITIALS, idx)
        }

        val sub = l.indexOf(q)
        if (sub >= 0) return Match(Quality.SUBSTRING, (sub until sub + q.length).toList())

        if (q.length >= 2 && !q.contains(' ')) {
            val first = starts.firstOrNull { l[it] == q[0] } ?: return null
            val idx = arrayListOf(first)
            var li = first + 1
            for (k in 1 until q.length) {
                while (li < l.length && l[li] != q[k]) li++
                if (li == l.length) return null
                idx += li++
            }
            return Match(Quality.SUBSEQUENCE, idx)
        }
        return null
    }

    data class Ranked<T>(val item: T, val match: Match)

    /**
     * Matches every item and orders by match quality, then [usage] score (launch frequency with
     * recency decay), then shorter labels (closer to the query), then alphabetically.
     */
    fun <T> rank(query: String, items: List<T>, label: (T) -> String, usage: (T) -> Double = { 0.0 }): List<Ranked<T>> {
        if (query.isBlank()) return emptyList()
        val matched = ArrayList<Triple<T, Match, Double>>()
        for (it in items) {
            val m = match(query, label(it)) ?: continue
            matched += Triple(it, m, usage(it))
        }
        matched.sortWith(
            compareByDescending<Triple<T, Match, Double>> { it.second.quality.score }
                .thenByDescending { it.third }
                .thenBy { label(it.first).length }
                .thenBy { label(it.first).lowercase() }
        )
        return matched.map { Ranked(it.first, it.second) }
    }

    /**
     * Inline autocompletion: the rest of [label] when it starts with [typed] (ignoring case and
     * diacritics), else null. Typing "cal" with top hit "Calculator" gives "culator".
     */
    fun completion(typed: String, label: String): String? {
        if (typed.isEmpty() || typed.length >= label.length) return null
        if (typed.first().isWhitespace()) return null
        val l = fold(label)
        val t = fold(typed)
        return if (l.startsWith(t)) label.substring(typed.length) else null
    }
}
