package org.openlauncher.drawer

import java.text.Normalizer
import java.util.Locale

/**
 * Alphabetical sections over a run of adapter positions, for the fast scrollbar. Consecutive
 * items with the same bucket label form one section. Pure Kotlin; the locale-aware bucket
 * function is supplied by the caller (see [DrawerBuckets]).
 */
class SectionIndex(val sections: List<Section>) {

    /** [start] inclusive, [end] exclusive, both adapter positions. */
    data class Section(val label: String, val start: Int, val end: Int)

    val isEmpty: Boolean get() = sections.isEmpty()
    private val first: Int get() = sections.first().start
    private val last: Int get() = sections.last().end - 1

    /** Section containing adapter [position], clamped to the first/last section. */
    fun sectionAt(position: Int): Section? {
        if (sections.isEmpty()) return null
        if (position <= first) return sections.first()
        if (position >= last) return sections.last()
        var lo = 0
        var hi = sections.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (sections[mid].start <= position) lo = mid else hi = mid - 1
        }
        return sections[lo]
    }

    /** Section a thumb at [fraction] (0 = top, 1 = bottom) of the track points to. */
    fun sectionForFraction(fraction: Float): Section? {
        if (sections.isEmpty()) return null
        val f = fraction.coerceIn(0f, 1f)
        val pos = first + Math.round(f * (last - first))
        return sectionAt(pos)
    }

    companion object {
        val EMPTY = SectionIndex(emptyList())

        /** Builds sections for [labels] occupying adapter positions starting at [startPosition]. */
        fun build(labels: List<String>, startPosition: Int, bucket: (String) -> String): SectionIndex {
            val out = ArrayList<Section>()
            var curLabel: String? = null
            var curStart = startPosition
            labels.forEachIndexed { i, label ->
                val b = bucket(label)
                if (b != curLabel) {
                    curLabel?.let { out += Section(it, curStart, startPosition + i) }
                    curLabel = b
                    curStart = startPosition + i
                }
            }
            curLabel?.let { out += Section(it, curStart, startPosition + labels.size) }
            return SectionIndex(out)
        }
    }
}

object DrawerBuckets {
    private val MARKS = Regex("\\p{Mn}+")

    /** Fallback bucket: first letter without diacritics, upper-cased; digits and symbols → "#". */
    fun simple(label: String): String {
        val c = label.firstOrNull { !it.isWhitespace() } ?: return "#"
        if (!c.isLetter()) return "#"
        val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).replace(MARKS, "")
        return base.uppercase(Locale.getDefault()).ifEmpty { "#" }
    }

    /**
     * Locale-aware buckets from ICU's AlphabeticIndex (keeps e.g. Å/Ä/Ö as their own letters in
     * Swedish/Finnish and handles non-Latin scripts). Falls back to [simple] off-device.
     */
    fun forLocale(locale: Locale = Locale.getDefault()): (String) -> String = try {
        val index = android.icu.text.AlphabeticIndex<Any>(locale)
            .addLabels(Locale.ENGLISH)
            .buildImmutableIndex()
        val fn: (String) -> String = { label ->
            val bucket = index.getBucket(index.getBucketIndex(label))
            val l = bucket?.label.orEmpty()
            // Underflow/overflow/inflow buckets have symbolic labels like "…"; group them as "#".
            if (l.isEmpty() || bucket?.labelType != android.icu.text.AlphabeticIndex.Bucket.LabelType.NORMAL) "#" else l
        }
        check(fn("a").isNotEmpty()) // fail fast off-device so the fallback is used
        fn
    } catch (t: Throwable) {
        { label: String -> simple(label) }
    }
}
