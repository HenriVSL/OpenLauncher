package org.openlauncher.search.logic

import java.math.BigDecimal
import java.math.MathContext

/**
 * Unit conversion microresult: "5 km to mi", "70 f in c", "3.5 cups = ml", or just "10 lb"
 * (converted to the natural metric/imperial counterpart).
 */
object UnitConverter {

    enum class Dimension { LENGTH, MASS, TEMPERATURE, VOLUME, SPEED }

    /**
     * A unit with a linear factor to the dimension's base unit (m, kg, L, m/s). Temperature is
     * converted through Kelvin in [toBase]/[fromBase] instead.
     */
    data class Unit(val symbol: String, val dimension: Dimension, val factor: Double, val aliases: List<String>, val defaultTarget: String)

    private fun u(symbol: String, dim: Dimension, factor: Double, target: String, vararg aliases: String) =
        Unit(symbol, dim, factor, listOf(symbol.lowercase()) + aliases, target)

    val UNITS: List<Unit> = listOf(
        // Length (base: metre)
        u("mm", Dimension.LENGTH, 0.001, "in", "millimeter", "millimeters", "millimetre", "millimetres"),
        u("cm", Dimension.LENGTH, 0.01, "in", "centimeter", "centimeters", "centimetre", "centimetres"),
        u("m", Dimension.LENGTH, 1.0, "ft", "meter", "meters", "metre", "metres"),
        u("km", Dimension.LENGTH, 1000.0, "mi", "kilometer", "kilometers", "kilometre", "kilometres", "kms"),
        u("in", Dimension.LENGTH, 0.0254, "cm", "inch", "inches", "\""),
        u("ft", Dimension.LENGTH, 0.3048, "m", "foot", "feet", "'"),
        u("yd", Dimension.LENGTH, 0.9144, "m", "yard", "yards", "yds"),
        u("mi", Dimension.LENGTH, 1609.344, "km", "mile", "miles"),
        u("nmi", Dimension.LENGTH, 1852.0, "km", "nautical mile", "nautical miles"),
        // Mass (base: kilogram)
        u("mg", Dimension.MASS, 1e-6, "g", "milligram", "milligrams"),
        u("g", Dimension.MASS, 0.001, "oz", "gram", "grams", "gr"),
        u("kg", Dimension.MASS, 1.0, "lb", "kilogram", "kilograms", "kilo", "kilos", "kgs"),
        u("t", Dimension.MASS, 1000.0, "lb", "tonne", "tonnes", "ton", "tons", "metric ton"),
        u("oz", Dimension.MASS, 0.028349523125, "g", "ounce", "ounces"),
        u("lb", Dimension.MASS, 0.45359237, "kg", "lbs", "pound", "pounds"),
        u("st", Dimension.MASS, 6.35029318, "kg", "stone", "stones"),
        // Temperature (handled specially)
        u("°C", Dimension.TEMPERATURE, 1.0, "°F", "c", "celsius", "degc", "deg c", "degrees c", "degrees celsius"),
        u("°F", Dimension.TEMPERATURE, 1.0, "°C", "f", "fahrenheit", "degf", "deg f", "degrees f", "degrees fahrenheit"),
        u("K", Dimension.TEMPERATURE, 1.0, "°C", "k", "kelvin", "kelvins"),
        // Volume (base: litre); US customary units
        u("ml", Dimension.VOLUME, 0.001, "fl oz", "milliliter", "milliliters", "millilitre", "millilitres"),
        u("cl", Dimension.VOLUME, 0.01, "fl oz", "centiliter", "centiliters", "centilitre", "centilitres"),
        u("dl", Dimension.VOLUME, 0.1, "cup", "deciliter", "deciliters", "decilitre", "decilitres"),
        u("l", Dimension.VOLUME, 1.0, "gal", "liter", "liters", "litre", "litres", "ltr"),
        u("m³", Dimension.VOLUME, 1000.0, "gal", "m3", "cubic meter", "cubic meters", "cubic metre", "cubic metres"),
        u("tsp", Dimension.VOLUME, 0.00492892159375, "ml", "teaspoon", "teaspoons"),
        u("tbsp", Dimension.VOLUME, 0.01478676478125, "ml", "tablespoon", "tablespoons", "tbs"),
        u("fl oz", Dimension.VOLUME, 0.0295735295625, "ml", "floz", "fluid ounce", "fluid ounces"),
        u("cup", Dimension.VOLUME, 0.2365882365, "ml", "cups"),
        u("pt", Dimension.VOLUME, 0.473176473, "l", "pint", "pints"),
        u("qt", Dimension.VOLUME, 0.946352946, "l", "quart", "quarts"),
        u("gal", Dimension.VOLUME, 3.785411784, "l", "gallon", "gallons"),
        // Speed (base: m/s)
        u("m/s", Dimension.SPEED, 1.0, "km/h", "mps", "meters per second", "metres per second"),
        u("km/h", Dimension.SPEED, 1.0 / 3.6, "mph", "kmh", "kph", "kmph", "km/hr", "kilometers per hour", "kilometres per hour"),
        u("mph", Dimension.SPEED, 0.44704, "km/h", "mi/h", "miles per hour"),
        u("kn", Dimension.SPEED, 1852.0 / 3600.0, "km/h", "kt", "kts", "knot", "knots"),
        u("ft/s", Dimension.SPEED, 0.3048, "m/s", "fps", "feet per second"),
    )

    private val byAlias: Map<String, Unit> = buildMap {
        for (unit in UNITS) for (a in unit.aliases) put(a, unit)
        // "°c"/"°f" written with the degree sign, and "degrees" spellings
        put("°c", UNITS.first { it.symbol == "°C" })
        put("°f", UNITS.first { it.symbol == "°F" })
    }

    fun findUnit(text: String): Unit? = byAlias[text.trim().lowercase().replace(Regex("\\s+"), " ")]

    data class Conversion(val value: Double, val from: Unit, val result: Double, val to: Unit) {
        /** "5 km = 3.10686 mi" */
        fun display(): String = "${format(value)} ${from.symbol} = ${format(result)} ${to.symbol}"
        fun resultText(): String = "${format(result)} ${to.symbol}"
    }

    private const val NUM = "(-?\\d+(?:[.,]\\d+)?|-?[.,]\\d+)"
    private val WITH_TARGET = Regex("^\\s*$NUM\\s*(.+?)\\s+(?:to|in|into|as|=|->|→)\\s+(.+?)\\s*$", RegexOption.IGNORE_CASE)
    private val WITHOUT_TARGET = Regex("^\\s*$NUM\\s*(.+?)\\s*$", RegexOption.IGNORE_CASE)

    /** Parses and converts a query, or returns null when it isn't a conversion. */
    fun parse(query: String): Conversion? {
        WITH_TARGET.find(query)?.let { m ->
            val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let
            val from = findUnit(m.groupValues[2]) ?: return@let
            val to = findUnit(m.groupValues[3]) ?: return@let
            return convert(value, from, to)?.let { Conversion(value, from, it, to) }
        }
        WITHOUT_TARGET.find(query)?.let { m ->
            val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            val from = findUnit(m.groupValues[2]) ?: return null
            val to = findUnit(from.defaultTarget) ?: return null
            return convert(value, from, to)?.let { Conversion(value, from, it, to) }
        }
        return null
    }

    /** Converts between units of the same dimension; null for mismatched dimensions. */
    fun convert(value: Double, from: Unit, to: Unit): Double? {
        if (from.dimension != to.dimension) return null
        if (from.dimension == Dimension.TEMPERATURE) return kelvinTo(to, toKelvin(from, value))
        return value * from.factor / to.factor
    }

    private fun toKelvin(u: Unit, v: Double): Double = when (u.symbol) {
        "°C" -> v + 273.15
        "°F" -> (v - 32.0) * 5.0 / 9.0 + 273.15
        else -> v
    }

    private fun kelvinTo(u: Unit, k: Double): Double = when (u.symbol) {
        "°C" -> k - 273.15
        "°F" -> (k - 273.15) * 9.0 / 5.0 + 32.0
        else -> k
    }

    /** Six significant digits, no trailing zeros, plain notation for everyday magnitudes. */
    fun format(v: Double): String {
        if (v == 0.0 || kotlin.math.abs(v) < 1e-12) return "0"
        val bd = BigDecimal(v).round(MathContext(6)).stripTrailingZeros()
        return if (kotlin.math.abs(v) >= 1e12) bd.toString() else bd.toPlainString()
    }
}
