package org.openlauncher.search.logic

import java.net.URLEncoder

/**
 * Package tracking number detection. Formats with a check digit are validated so that phone
 * numbers and other digit strings don't turn into tracking links.
 */
object TrackingNumbers {

    enum class Carrier(val displayName: String, private val urlTemplate: String) {
        UPS("UPS", "https://www.ups.com/track?tracknum=%s"),
        USPS("USPS", "https://tools.usps.com/go/TrackConfirmAction?tLabels=%s"),
        FEDEX("FedEx", "https://www.fedex.com/fedextrack/?trknbr=%s"),
        DHL("DHL", "https://www.dhl.com/global-en/home/tracking/tracking-express.html?submit=1&tracking-id=%s"),
        POSTNORD("PostNord", "https://www.postnord.se/en/our-tools/track-and-trace?shipmentId=%s"),
        POSTI("Posti", "https://www.posti.fi/en/tracking#/lahetys/%s");

        fun url(number: String): String = urlTemplate.replace("%s", URLEncoder.encode(number, "UTF-8"))
    }

    data class Tracking(val carrier: Carrier, val number: String) {
        val url: String get() = carrier.url(number)
    }

    private val UPS = Regex("^1Z[0-9A-Z]{16}$")
    private val USPS_IMPB = Regex("^(9[1-5])\\d{18,20}$")
    private val S10 = Regex("^([A-Z]{2})(\\d{8})(\\d)([A-Z]{2})$")
    private val POSTI_JJFI = Regex("^JJFI\\d{12,22}$")
    private val DHL_PARCEL = Regex("^(JJD\\d{16,20}|JVGL\\d{10,20}|3S[A-Z0-9]{10,20}|GM\\d{16,22})$")
    private val DIGITS = Regex("^\\d+$")

    /** Detects a tracking number in [query] (spaces and dashes ignored), or null. */
    fun detect(query: String): Tracking? {
        val n = query.trim().replace(Regex("[\\s-]"), "").uppercase()
        if (n.length < 10 || n.length > 34) return null
        if (!n.all { it.isLetterOrDigit() }) return null
        // A plain-text query with several words is a search, not a number.
        if (query.trim().split(Regex("\\s+")).size > 6) return null

        if (UPS.matches(n)) return Tracking(Carrier.UPS, n)
        S10.matchEntire(n)?.let { m ->
            if (!s10CheckValid(m.groupValues[2], m.groupValues[3].toInt())) return null
            val carrier = when (m.groupValues[4]) {
                "US" -> Carrier.USPS
                "SE", "DK" -> Carrier.POSTNORD
                "FI" -> Carrier.POSTI
                "DE" -> Carrier.DHL
                else -> return null
            }
            return Tracking(carrier, n)
        }
        if (POSTI_JJFI.matches(n)) return Tracking(Carrier.POSTI, n)
        if (DHL_PARCEL.matches(n)) return Tracking(Carrier.DHL, n)
        if (DIGITS.matches(n)) {
            if (USPS_IMPB.matches(n) && mod10Valid(n)) return Tracking(Carrier.USPS, n)
            when (n.length) {
                10 -> if (dhlExpressValid(n)) return Tracking(Carrier.DHL, n)
                12 -> if (fedexExpressValid(n)) return Tracking(Carrier.FEDEX, n)
                15 -> if (mod10Valid(n)) return Tracking(Carrier.FEDEX, n)
                18 -> if (n.startsWith("00") && mod10Valid(n)) return Tracking(Carrier.POSTNORD, n)  // SSCC
                20 -> if (n.startsWith("00") && mod10Valid(n.substring(2))) return Tracking(Carrier.POSTNORD, n)  // AI 00 + SSCC
            }
        }
        return null
    }

    /** UPU S10 check digit: weights 8 6 4 2 3 5 9 7, check = 11 − sum mod 11 (10 → 0, 11 → 5). */
    fun s10CheckValid(serial: String, check: Int): Boolean {
        if (serial.length != 8) return false
        val w = intArrayOf(8, 6, 4, 2, 3, 5, 9, 7)
        val sum = serial.indices.sumOf { (serial[it] - '0') * w[it] }
        val c = when (val r = 11 - sum % 11) { 10 -> 0; 11 -> 5; else -> r }
        return c == check
    }

    /** GS1 mod-10 (weights 3,1 alternating from the digit left of the check digit). */
    fun mod10Valid(n: String): Boolean {
        if (n.length < 2 || !n.all { it.isDigit() }) return false
        var sum = 0
        var weight = 3
        for (i in n.length - 2 downTo 0) {
            sum += (n[i] - '0') * weight
            weight = if (weight == 3) 1 else 3
        }
        return (10 - sum % 10) % 10 == n.last() - '0'
    }

    /** DHL Express 10-digit waybill: first nine digits mod 7 equals the last digit. */
    fun dhlExpressValid(n: String): Boolean {
        if (n.length != 10 || !n.all { it.isDigit() }) return false
        return n.substring(0, 9).toLong() % 7 == (n[9] - '0').toLong()
    }

    /** FedEx Express 12-digit: weights 1,3,7 repeating from the right over 11 digits, sum mod 11 mod 10. */
    fun fedexExpressValid(n: String): Boolean {
        if (n.length != 12 || !n.all { it.isDigit() }) return false
        val w = intArrayOf(1, 3, 7)
        var sum = 0
        for (k in 0 until 11) sum += (n[10 - k] - '0') * w[k % 3]
        return sum % 11 % 10 == n[11] - '0'
    }
}
