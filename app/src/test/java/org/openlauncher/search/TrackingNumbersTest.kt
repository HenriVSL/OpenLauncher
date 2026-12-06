package org.openlauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openlauncher.search.logic.TrackingNumbers
import org.openlauncher.search.logic.TrackingNumbers.Carrier

class TrackingNumbersTest {
    private fun carrier(s: String) = TrackingNumbers.detect(s)?.carrier

    @Test fun ups() {
        assertEquals(Carrier.UPS, carrier("1Z999AA10123456784"))
        assertEquals(Carrier.UPS, carrier("1z 999 aa1 0123 4567 84"))
        assertTrue(TrackingNumbers.detect("1Z999AA10123456784")!!.url.startsWith("https://www.ups.com/"))
    }

    @Test fun uspsImpbAndS10() {
        assertEquals(Carrier.USPS, carrier("9400 1118 9922 3197 4284 97"))
        assertEquals(Carrier.USPS, carrier("92055901649173127513"))
        assertEquals(Carrier.USPS, carrier("RA123456785US"))
        assertNull(carrier("9400111899223197428490"))
    }

    @Test fun postiAndPostNord() {
        assertEquals(Carrier.POSTI, carrier("RR123456785FI"))
        assertEquals(Carrier.POSTI, carrier("JJFI65432110000123456"))
        assertEquals(Carrier.POSTNORD, carrier("RR123456785SE"))
        assertEquals(Carrier.POSTNORD, carrier("RR123456785DK"))
        assertEquals(Carrier.POSTNORD, carrier("003764012345678907"))
        assertNull(carrier("RR123456784FI"))
        assertNull(carrier("RR123456785ZZ"))
    }

    @Test fun dhl() {
        assertEquals(Carrier.DHL, carrier("1234567891"))
        assertEquals(Carrier.DHL, carrier("JJD000390007012345678"))
        assertEquals(Carrier.DHL, carrier("RR123456785DE"))
        // Fails the mod-7 check: an ordinary 10-digit phone number.
        assertNull(carrier("1234567890"))
    }

    @Test fun fedex() {
        assertEquals(Carrier.FEDEX, carrier("123456789012"))
        assertEquals(Carrier.FEDEX, carrier("123456789012343"))
        assertNull(carrier("123456789013"))
    }

    @Test fun rejectsOrdinaryQueries() {
        assertNull(carrier("calculator"))
        assertNull(carrier("12*7"))
        assertNull(carrier("+358401234567"))
        assertNull(carrier("hello world how are you today friend"))
    }

    @Test fun checkDigitHelpers() {
        assertTrue(TrackingNumbers.s10CheckValid("12345678", 5))
        assertTrue(TrackingNumbers.mod10Valid("123456789012343"))
        assertTrue(TrackingNumbers.dhlExpressValid("1234567891"))
        assertTrue(TrackingNumbers.fedexExpressValid("123456789012"))
    }

    @Test fun url() {
        assertEquals("https://www.posti.fi/en/tracking#/lahetys/RR123456785FI", TrackingNumbers.detect("RR123456785FI")!!.url)
    }
}
