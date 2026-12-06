package org.openlauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openlauncher.search.logic.UnitConverter

class UnitConverterTest {
    private fun conv(q: String) = UnitConverter.parse(q) ?: throw AssertionError("no conversion for '$q'")

    @Test fun length() {
        val c = conv("5 km to mi")
        assertEquals(3.10686, c.result, 1e-5)
        assertEquals("mi", c.to.symbol)
        assertEquals("5 km = 3.10686 mi", c.display())
        assertEquals(12.7, conv("5 in in cm").result, 1e-9)
        assertEquals(1.0, conv("12 inches to feet").result, 1e-9)
        assertEquals(1609.344, conv("1 mile in meters").result, 1e-9)
        assertEquals(1.852, conv("1 nautical mile to km").result, 1e-9)
    }

    @Test fun mass() {
        assertEquals(2.20462, conv("1 kg to lb").result, 1e-5)
        assertEquals(453.59237, conv("1 lb in g").result, 1e-9)
        assertEquals(28.3495, conv("1oz to g").result, 1e-4)
    }

    @Test fun temperature() {
        assertEquals(21.1111, conv("70 f in c").result, 1e-4)
        assertEquals(212.0, conv("100 °C to °F").result, 1e-9)
        assertEquals(-40.0, conv("-40 c to f").result, 1e-9)
        assertEquals(273.15, conv("0 celsius to kelvin").result, 1e-9)
    }

    @Test fun volume() {
        assertEquals(3.78541, conv("1 gal to l").result, 1e-5)
        assertEquals(236.588, conv("1 cup = ml").result, 1e-3)
        assertEquals(33.814, conv("1 l to fl oz").result, 1e-3)
    }

    @Test fun speed() {
        assertEquals(62.1371, conv("100 km/h to mph").result, 1e-4)
        assertEquals(36.0, conv("10 m/s in kmh").result, 1e-9)
        assertEquals(1.852, conv("1 knot to km/h").result, 1e-9)
    }

    @Test fun defaultTargetWithoutKeyword() {
        val c = conv("10 lb")
        assertEquals("kg", c.to.symbol)
        assertEquals(4.53592, c.result, 1e-5)
        assertEquals("°F", conv("20c").to.symbol)
    }

    @Test fun decimalCommaAndNoSpace() {
        assertEquals(1.5, conv("1,5km to m").value, 1e-9)
        assertEquals(1500.0, conv("1,5km to m").result, 1e-9)
    }

    @Test fun rejectsNonConversions() {
        assertNull(UnitConverter.parse("5 km to kg"))
        assertNull(UnitConverter.parse("12*7"))
        assertNull(UnitConverter.parse("km to mi"))
        assertNull(UnitConverter.parse("5 apples to pears"))
        assertNull(UnitConverter.parse("calculator"))
    }

    @Test fun format() {
        assertEquals("3.10686", UnitConverter.format(3.106855961))
        assertEquals("1000", UnitConverter.format(1000.0))
        assertEquals("0", UnitConverter.format(0.0))
    }
}
