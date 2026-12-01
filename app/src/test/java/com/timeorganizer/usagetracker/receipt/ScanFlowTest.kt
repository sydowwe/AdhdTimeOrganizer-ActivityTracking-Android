package com.timeorganizer.usagetracker.receipt

import com.timeorganizer.usagetracker.data.api.dto.EkasaLookup
import com.timeorganizer.usagetracker.data.api.dto.EkasaOnlineLookup
import com.timeorganizer.usagetracker.data.api.dto.ReceiptKnownResponse
import com.timeorganizer.usagetracker.data.api.dto.ReceiptScannedResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

/** The web's `scanFlow.test.ts`, ported (RI05), plus the phone's own outcomes: no signal, signed out, an old server. */
class ScanFlowTest {

    private val onlineId = "O-9F2A7803068E72159CCB0A08178C90FC"
    private val offlineCode = "71579F13-7F44D1EE-E5F68282-0A9AA875-11DC2CFD:69596854669251843:260919190848:3178:90.19"
    private val found = """{"returnValue":0,"receipt":{"receiptId":"$onlineId"}}"""
    private val inRange = """{"returnValue":0,"receipt":null,"notification":"IN_RANGE"}"""

    private val tesco = StoredReceipt(42, false, "TESCO STORES SR, a.s.", "Tesco", BigDecimal("90.19"), "EUR", 9001)

    private class Fake(
        var known: ServerReply<StoredReceipt> = ServerReply(200),
        var ekasa: EkasaReply = EkasaReply.Answer(200, ""),
        var scan: ServerReply<StoredReceipt> = ServerReply(201),
    ) : ScanCalls {
        val knownCodes = mutableListOf<String>()
        val lookups = mutableListOf<EkasaLookup>()
        val scans = mutableListOf<Pair<String, String>>()

        override suspend fun known(code: String) = known.also { knownCodes += code }
        override suspend fun askEkasa(body: EkasaLookup) = ekasa.also { lookups += body }
        override suspend fun scan(code: String, answer: String) = scan.also { scans += code to answer }
    }

    private fun fake() = Fake(ekasa = EkasaReply.Answer(200, found), scan = ServerReply(201, tesco))

    private fun run(text: String?, calls: Fake) = runBlocking { ScanFlow.run(text, calls) }

    @Test
    fun refusesAMalformedCode_withoutAnyCall() {
        val calls = fake()
        assertEquals(ScanOutcome.InvalidCode, run("not-a-code", calls))
        assertEquals(0, calls.knownCodes.size + calls.lookups.size + calls.scans.size)
    }

    @Test
    fun opensAStoredReceipt_withoutCallingEkasa() {
        val stored = tesco.copy(id = 7, alreadyStored = true)
        val calls = fake().apply { known = ServerReply(200, stored) }
        assertEquals(ScanOutcome.Stored(stored), run(onlineId, calls))
        assertEquals(0, calls.lookups.size + calls.scans.size)
    }

    @Test
    fun asksEkasaOnce_andPostsItsAnswerVerbatimWithTheCode() {
        val calls = fake()
        assertEquals(ScanOutcome.Stored(tesco), run(" ${onlineId.lowercase()} ", calls))
        assertEquals(listOf(onlineId), calls.knownCodes)
        assertEquals(listOf<EkasaLookup>(EkasaOnlineLookup(onlineId)), calls.lookups)
        assertEquals(listOf(onlineId to found), calls.scans)
    }

    @Test
    fun postsEvenA702Answer_andMapsTheServersBadLookup() {
        val badInput = """{"returnValue":-1,"errorCode":"-2","errorDescription":"Zlé vstupné hodnoty."}"""
        val calls = fake().apply {
            ekasa = EkasaReply.Answer(702, badInput)
            scan = ServerReply(422, errorCode = "BadLookup")
        }
        assertEquals(ScanOutcome.Refused("BadLookup", offlineCode = false, window = null), run(onlineId, calls))
        assertEquals(listOf(onlineId to badInput), calls.scans)
    }

    @Test
    fun readsTheWaitFromEkasasAnswerForNotRegisteredYet_andMarksAnOfflineCode() {
        val calls = fake().apply {
            ekasa = EkasaReply.Answer(200, inRange)
            scan = ServerReply(422, errorCode = "NotRegisteredYet")
        }
        assertEquals(
            ScanOutcome.Refused("NotRegisteredYet", offlineCode = true, window = NotRegisteredWindow("IN_RANGE", 2, false)),
            run(offlineCode, calls),
        )
    }

    @Test
    fun saysEkasaCouldntBeReached_andPostsNothing() {
        val calls = fake().apply { ekasa = EkasaReply.Unreachable }
        assertEquals(ScanOutcome.EkasaUnreachable, run(onlineId, calls))
        assertEquals(0, calls.scans.size)
    }

    /** Decision 05-2: no signal in the shop is said at once, and nothing reaches eKasa (nothing is kept either). */
    @Test
    fun noAnswerFromOurServer_isOffline_andEkasaIsNotAsked() {
        val calls = fake().apply { known = ServerReply(null) }
        assertEquals(ScanOutcome.Offline, run(onlineId, calls))
        assertEquals(0, calls.lookups.size + calls.scans.size)
    }

    @Test
    fun mapsTheServersInvalidCodeOnKnown_aServerFailure_aSignOut_andAnOldServer() {
        assertEquals(ScanOutcome.InvalidCode, run(onlineId, fake().apply { known = ServerReply(422, errorCode = "InvalidCode") }))
        assertEquals(ScanOutcome.ServerFailed, run(onlineId, fake().apply { scan = ServerReply(500) }))
        assertEquals(ScanOutcome.ServerFailed, run(onlineId, fake().apply { scan = ServerReply(422) }))
        assertEquals(ScanOutcome.ServerFailed, run(onlineId, fake().apply { scan = ServerReply(null) }))
        assertEquals(ScanOutcome.ServerFailed, run(onlineId, fake().apply { scan = ServerReply(201) }))
        assertEquals(ScanOutcome.SignedOut, run(onlineId, fake().apply { known = ServerReply(401) }))
        assertEquals(ScanOutcome.NotOnServer, run(onlineId, fake().apply { known = ServerReply(404) }))
        assertEquals(ScanOutcome.NotOnServer, run(onlineId, fake().apply { known = ServerReply(403) }))
    }

    @Test
    fun readsEveryNotRegisteredWindow_andNothingElse() {
        assertEquals(NotRegisteredWindow("IN_RANGE", 2, false), ScanFlow.notRegisteredWindow(inRange))
        assertEquals(NotRegisteredWindow("IN_RANGE_V2", 4, false), ScanFlow.notRegisteredWindow("""{"notification":"IN_RANGE_V2"}"""))
        assertEquals(NotRegisteredWindow("EXEMPTION_IN_RANGE", 30, true), ScanFlow.notRegisteredWindow("""{"notification":"EXEMPTION_IN_RANGE"}"""))
        for (text in listOf(
            """{"returnValue":0,"receipt":null}""",
            """{"notification":"OUT_OF_RANGE"}""",
            """{"notification":"toString"}""",
            """{"notification":2}""",
            """{"returnValue":-1,"errorCode":"-2","errorDescription":"Zlé vstupné hodnoty."}""",
            "<html>Odstávka</html>",
            "null",
            "",
        )) assertNull(text, ScanFlow.notRegisteredWindow(text))
    }

    @Test
    fun theServersAnswers_readAsTheStoredReceipt() {
        assertNull(ReceiptWire.stored(ReceiptKnownResponse(null, null, null, null, null, null)))
        assertEquals(
            StoredReceipt(12, true, "Shop", "Other", BigDecimal("3.50"), "EUR", null),
            ReceiptWire.stored(ReceiptKnownResponse(12, "Shop", "Other", null, BigDecimal("3.50"), "EUR")),
        )
        assertEquals(
            StoredReceipt(12, false, "Shop", "Other", BigDecimal("3.50"), "EUR", 4),
            ReceiptWire.stored(ReceiptScannedResponse(12, false, 4, "Shop", "Other", BigDecimal("3.50"), "EUR")),
        )
        assertEquals("NotFound", ReceiptWire.errorCodeOf("""{"statusCode":422,"errorCode":"NotFound","errors":{}}"""))
        assertNull(ReceiptWire.errorCodeOf("<html>Bad gateway</html>"))
        assertNull(ReceiptWire.errorCodeOf(null))
    }
}
