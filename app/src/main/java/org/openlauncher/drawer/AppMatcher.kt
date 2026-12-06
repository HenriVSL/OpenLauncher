package org.openlauncher.drawer

import java.text.Normalizer
import java.util.Locale

/**
 * Live filter for the drawer's own search field. Case- and diacritic-insensitive; results are
 * ranked prefix match first, then word-start match, then substring match, keeping the incoming
 * (alphabetical) order inside each tier. Pure Kotlin so it is unit-tested.
 */
class AppMatcher {

    /** A label pre-processed once; labels repeat across keystrokes so these are cached. */
    class Prepared(val normalized: String, val compact: String, val words: List<String>)

    private val cache = HashMap<String, Prepared>()

    fun prepare(label: String): Prepared = cache.getOrPut(label) {
        val n = normalize(label)
        Prepared(n, compact(n), splitWords(label).map { normalize(it) }.filter { it.isNotEmpty() })
    }

    /** Match tier of [label] for [query] ([TIER_PREFIX] best), or null when it does not match. */
    fun tier(label: String, query: String): Int? = tierPrepared(prepare(label), prepareQuery(query))

    /** Filters and ranks [items]; a blank query returns them unchanged. */
    fun <T> filter(items: List<T>, query: String, labelOf: (T) -> String): List<T> {
        val q = prepareQuery(query)
        if (q.normalized.isEmpty()) return items
        val matched = ArrayList<Triple<Int, Int, T>>()
        items.forEachIndexed { i, item ->
            tierPrepared(prepare(labelOf(item)), q)?.let { matched += Triple(it, i, item) }
        }
        matched.sortWith(compareBy<Triple<Int, Int, T>> { it.first }.thenBy { it.second })
        return matched.map { it.third }
    }

    fun clearCache() = cache.clear()

    private class Query(val normalized: String, val compact: String, val tokens: List<String>)

    private fun prepareQuery(query: String): Query {
        val n = normalize(query).trim()
        return Query(n, compact(n), n.split(NON_ALNUM).filter { it.isNotEmpty() })
    }

    private fun tierPrepared(p: Prepared, q: Query): Int? {
        if (q.normalized.isEmpty()) return TIER_PREFIX
        if (p.normalized.startsWith(q.normalized)) return TIER_PREFIX
        // "playstore" should still find "Play Store" as a prefix match.
        if (q.compact.isNotEmpty() && p.compact.startsWith(q.compact)) return TIER_PREFIX
        if (q.tokens.isNotEmpty() && tokensMatchWordStarts(p.words, q.tokens)) return TIER_WORD
        if (p.normalized.contains(q.normalized)) return TIER_SUBSTRING
        if (q.compact.isNotEmpty() && p.compact.contains(q.compact)) return TIER_SUBSTRING
        return null
    }

    companion object {
        const val TIER_PREFIX = 0
        const val TIER_WORD = 1
        const val TIER_SUBSTRING = 2

        private val MARKS = Regex("\\p{Mn}+")
        private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

        /** Letters that do not decompose under NFD but users type without the mark. */
        private val FOLDS = mapOf(
            'ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ł' to "l", 'đ' to "d",
            'ð' to "d", 'þ' to "th", 'ı' to "i", 'ħ' to "h",
        )

        fun normalize(s: String): String {
            val lower = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
            if (lower.none { it in FOLDS }) return lower
            val sb = StringBuilder(lower.length + 4)
            for (c in lower) sb.append(FOLDS[c] ?: c)
            return sb.toString()
        }

        private fun compact(normalized: String) = normalized.replace(NON_ALNUM, "")

        /**
         * Splits at non-alphanumeric characters and at lower→upper case changes, so
         * "WhatsApp" yields [Whats, App] and "my-files" yields [my, files].
         */
        fun splitWords(label: String): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var prev: Char? = null
            for (c in label) {
                if (!c.isLetterOrDigit()) {
                    if (cur.isNotEmpty()) { out += cur.toString(); cur.clear() }
                } else {
                    val p = prev
                    if (cur.isNotEmpty() && p != null && p.isLowerCase() && c.isUpperCase()) {
                        out += cur.toString(); cur.clear()
                    }
                    cur.append(c)
                }
                prev = c
            }
            if (cur.isNotEmpty()) out += cur.toString()
            return out
        }

        /** Every query token must be a prefix of a distinct word, in order. */
        private fun tokensMatchWordStarts(words: List<String>, tokens: List<String>): Boolean {
            var w = 0
            for (t in tokens) {
                while (w < words.size && !words[w].startsWith(t)) w++
                if (w == words.size) return false
                w++
            }
            return true
        }
    }
}
