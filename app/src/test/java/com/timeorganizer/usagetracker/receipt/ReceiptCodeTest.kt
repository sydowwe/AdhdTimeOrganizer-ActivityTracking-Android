package com.timeorganizer.usagetracker.receipt

import com.google.gson.Gson
import com.timeorganizer.usagetracker.data.api.dto.EkasaOfflineLookup
import com.timeorganizer.usagetracker.data.api.dto.EkasaOnlineLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/**
 * The web's `ekasaCode.test.ts`, ported case for case (RI05): the phone must refuse what the web refuses, before any call,
 * and build the same eKasa body. The codes are the server's fixture codes (`ReceiptFixtures.cs`): keyed fakes, never a
 * real receipt's.
 */
class ReceiptCodeTest {

    private val onlineId = "O-9F2A7803068E72159CCB0A08178C90FC"
    private val okp = "71579F13-7F44D1EE-E5F68282-0A9AA875-11DC2CFD"
    private val register = "69596854669251843"
    private val offlineCode = "$okp:$register:260919190848:3178:90.19"

    // The spec's example (RC0 §2).
    private val specOffline = "C44B3977-0E415CC6-EE663AA1-776C973A-A143B660:99920045678900001:180213093414:23:237.23"

    @Test
    fun readsAnOnlineReceiptId() {
        assertEquals(OnlineReceiptCode(onlineId, onlineId), ReceiptCodes.parse(onlineId))
    }

    @Test
    fun trimsAndUpperCasesATypedOnlineId() {
        assertEquals(OnlineReceiptCode(onlineId, onlineId), ReceiptCodes.parse("  ${onlineId.lowercase()}\n"))
    }

    @Test
    fun readsTheFixtureOfflineCode_changingNothingButTheTrim() {
        assertEquals(
            OfflineReceiptCode(offlineCode, okp, register, ReceiptCodeTime(2026, 9, 19, 19, 8, 48), 3178, "90.19"),
            ReceiptCodes.parse(" $offlineCode "),
        )
    }

    @Test
    fun readsTheSpecExample_withA17DigitRegister() {
        assertTrue(ReceiptCodes.parse(specOffline) is OfflineReceiptCode)
    }

    @Test
    fun takesA16DigitRegister_aOneDigitNumber_aWholeAndANegativeTotal() {
        assertTrue(ReceiptCodes.parse("$okp:6959685466925184:260919190848:1:90") is OfflineReceiptCode)
        assertTrue(ReceiptCodes.parse("$okp:$register:260919190848:999999:-4.5") is OfflineReceiptCode)
    }

    @Test
    fun refusesEverythingElse() {
        val refused = mapOf(
            "null" to null,
            "empty" to "",
            "spaces" to "   ",
            "a word" to "not-a-code",
            "an online ID one short" to onlineId.substring(0, 33),
            "an online ID one long" to "${onlineId}0",
            "an online ID with a non-hex" to "O-${"G".repeat(32)}",
            "an online ID without its prefix" to onlineId.substring(2),
            "a URL" to "https://example.com/$onlineId",
            "four fields" to "$okp:$register:260919190848:3178",
            "six fields" to "$offlineCode:1",
            "a lower-case OKP" to offlineCode.lowercase(),
            "an OKP with a short group" to "71579F1-7F44D1EE-E5F68282-0A9AA875-11DC2CFD:$register:260919190848:3178:90.19",
            "a 15-digit register" to "$okp:695968546692518:260919190848:3178:90.19",
            "an 18-digit register" to "$okp:695968546692518430:260919190848:3178:90.19",
            "a short time" to "$okp:$register:2609191908:3178:90.19",
            "the 30th of February" to "$okp:$register:260230190848:3178:90.19",
            "month 13" to "$okp:$register:261319190848:3178:90.19",
            "hour 24" to "$okp:$register:260919240848:3178:90.19",
            "a seven-digit number" to "$okp:$register:260919190848:1234567:90.19",
            "a decimal comma" to "$okp:$register:260919190848:3178:90,19",
            "three decimals" to "$okp:$register:260919190848:3178:90.191",
            "a total with a currency" to "$okp:$register:260919190848:3178:90.19EUR",
        )
        for ((label, text) in refused) assertNull(label, ReceiptCodes.parse(text))
    }

    @Test
    fun takesThe29thOfFebruaryInALeapYearOnly() {
        assertEquals(ReceiptCodeTime(2028, 2, 29, 12, 0, 0), ReceiptCodes.parseTime("280229120000"))
        assertNull(ReceiptCodes.parseTime("270229120000"))
    }

    @Test
    fun sendsOnlyTheReceiptIdForAnOnlineCode() {
        val body = ReceiptCodes.lookupBody(ReceiptCodes.parse(onlineId)!!)
        assertEquals(EkasaOnlineLookup(onlineId), body)
        assertEquals("""{"receiptId":"$onlineId"}""", Gson().toJson(body))
    }

    @Test
    fun buildsTheOfflineLookup_theDateRearranged_theNumberAnInteger_theTotalANumberInEuros() {
        val body = ReceiptCodes.lookupBody(ReceiptCodes.parse(offlineCode)!!)
        assertEquals(EkasaOfflineLookup(okp, register, "19.09.2026 19:08:48", 3178, BigDecimal("90.19")), body)
        // On the wire: numbers, not strings, and euros, never cents.
        assertTrue(Gson().toJson(body).endsWith(""""receiptNumber":3178,"totalAmount":90.19}"""))
    }

    @Test
    fun keepsLeadingZerosInTheDate_andDropsThemFromTheNumber() {
        val body = ReceiptCodes.lookupBody(ReceiptCodes.parse("$okp:$register:260102030405:0042:5.00")!!) as EkasaOfflineLookup
        assertEquals("02.01.2026 03:04:05", body.issueDateFormatted)
        assertEquals(42, body.receiptNumber)
        assertEquals(0, BigDecimal("5").compareTo(body.totalAmount))
    }

    @Test
    fun formatsTheSpecExamplesTime() {
        assertEquals("13.02.2018 09:34:14", ReceiptCodes.issueDate(ReceiptCodeTime(2018, 2, 13, 9, 34, 14)))
    }

    /** A code is a key: a stray log line of a parsed code must not carry it. */
    @Test
    fun aCodesToString_neverCarriesTheCode() {
        for (code in listOf(ReceiptCodes.parse(onlineId)!!, ReceiptCodes.parse(offlineCode)!!, ReceiptCodes.lookupBody(ReceiptCodes.parse(offlineCode)!!))) {
            val text = code.toString()
            assertTrue(text, !text.contains(onlineId) && !text.contains(okp) && !text.contains(register))
        }
    }
}
