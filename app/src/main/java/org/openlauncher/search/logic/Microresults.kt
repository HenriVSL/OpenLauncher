package org.openlauncher.search.logic

/** Instant on-device results: calculations, unit conversions and tracking numbers. */
sealed class Microresult {
    /** "12*7" → "= 84" */
    data class Calculation(val expression: String, val value: Double) : Microresult() {
        val text: String get() = "= ${Calculator.format(value)}"
        val plain: String get() = Calculator.format(value)
    }
    data class Conversion(val conversion: UnitConverter.Conversion) : Microresult()
    data class Tracking(val tracking: TrackingNumbers.Tracking) : Microresult()
}

object Microresults {
    fun compute(query: String): List<Microresult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<Microresult>(1)
        TrackingNumbers.detect(q)?.let { out += Microresult.Tracking(it) }
        UnitConverter.parse(q)?.let { out += Microresult.Conversion(it) }
        if (out.isEmpty()) Calculator.resultFor(q)?.let { out += Microresult.Calculation(q, it) }
        return out
    }

    /** Ghost text shown after the typed query in the field, e.g. " = 84". */
    fun ghost(results: List<Microresult>): String? = when (val r = results.firstOrNull()) {
        is Microresult.Calculation -> " ${r.text}"
        is Microresult.Conversion -> " = ${r.conversion.resultText()}"
        else -> null
    }
}
