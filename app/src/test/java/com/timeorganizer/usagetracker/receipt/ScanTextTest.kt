package com.timeorganizer.usagetracker.receipt

import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

class ScanTextTest {

    private val tesco = StoredReceipt(42, false, "TESCO STORES SR, a.s.", "Tesco", BigDecimal("90.19"), "EUR", 9001)

    @Test
    fun namesTheChain_elseTheCompany_elseNothing() {
        assertEquals("Tesco", ScanText.shop(tesco))
        assertEquals("Fresh s.r.o.", ScanText.shop(tesco.copy(chain = "Other", storeName = " Fresh s.r.o. ")))
        assertEquals("Fresh s.r.o.", ScanText.shop(tesco.copy(chain = null, storeName = "Fresh s.r.o.")))
        assertNull(ScanText.shop(tesco.copy(chain = "Other", storeName = " ")))
    }

    @Test
    fun theLine_isTheShopAndTheTotal_inTheUsersWay() {
        val slovak = ScanText.line(tesco, Locale.forLanguageTag("sk-SK"))!!
        assertTrue(slovak, slovak.startsWith("Tesco · 90,19") && slovak.contains("€"))
        assertEquals("Tesco", ScanText.line(tesco.copy(total = null), Locale.UK))
        assertNull(ScanText.line(tesco.copy(chain = null, storeName = null, total = null), Locale.UK))
        assertEquals("3.50 XYZ", ScanText.money(BigDecimal("3.50"), "XYZ", Locale.UK))
    }

    @Test
    fun scanAgainFrom_isTodayPlusEkasasWait() {
        assertEquals(LocalDate.of(2026, 10, 2), ScanText.againFrom(LocalDate.of(2026, 9, 30), NotRegisteredWindow("IN_RANGE", 2, false)))
    }

    @Test
    fun theReceiptLink_isTheWebsReceiptPage() {
        assertEquals(
            "https://test.adhdtimeorganizer.com/finance/receipts/12",
            ScanReceiptActivity.receiptLink(12, "https://test.adhdtimeorganizer.com/"),
        )
    }

    /**
     * eKasa's request carries nothing of ours: only its JSON content type, no bearer token (that client is `RetrofitClient`'s,
     * never this one), and the body exactly as Gson writes the lookup.
     */
    @Test
    fun theEkasaRequest_carriesOnlyItsContentType() {
        val request = EkasaClient.request(ReceiptCodes.lookupBody(ReceiptCodes.parse("O-9F2A7803068E72159CCB0A08178C90FC")!!))
        assertEquals(EkasaClient.FIND_URL, request.url.toString())
        assertEquals("POST", request.method)
        assertEquals(0, request.headers.size)
        assertEquals("application/json", request.body!!.contentType().toString())
        val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
        assertEquals("""{"receiptId":"O-9F2A7803068E72159CCB0A08178C90FC"}""", body)
    }
}
