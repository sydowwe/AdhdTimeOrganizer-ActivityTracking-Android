package com.timeorganizer.usagetracker.receipt

import com.timeorganizer.usagetracker.data.api.dto.EkasaLookup
import com.timeorganizer.usagetracker.data.api.dto.EkasaOfflineLookup
import com.timeorganizer.usagetracker.data.api.dto.EkasaOnlineLookup
import java.math.BigDecimal
import java.util.Locale

/**
 * A receipt's QR code, read and checked before anything is sent anywhere (RI05): the web's `ekasaCode.ts` and the server's
 * `EkasaCode`, ported. **Pure.**
 *
 * **A code is a key.** The online receipt ID, the OKP and the register code each fetch the real receipt from eKasa, for
 * anyone. Keep it in the scan screen's memory and the request bodies only: never in an intent extra, prefs, Room, the
 * decision log, logcat or a crash report.
 */
sealed interface ReceiptCode {
    /** What `known` and `scan` get: the trimmed text (an online ID upper-cased, a typed one may be lower-case). */
    val code: String
}

data class OnlineReceiptCode(override val code: String, val receiptId: String) : ReceiptCode {
    // A code is a key: never let it reach a log through a stray toString().
    override fun toString(): String = "OnlineReceiptCode(…)"
}

data class OfflineReceiptCode(
    override val code: String,
    val okp: String,
    val cashRegisterCode: String,
    val createdAt: ReceiptCodeTime,
    val receiptNumber: Int,
    /** As printed, a dot decimal (`90.19`). */
    val total: String,
) : ReceiptCode {
    // A code is a key: never let it reach a log through a stray toString().
    override fun toString(): String = "OfflineReceiptCode(…)"
}

/** The time an offline receipt was made, Slovak local time, taken literally (never through a clock or a zone). */
data class ReceiptCodeTime(val year: Int, val month: Int, val day: Int, val hours: Int, val minutes: Int, val seconds: Int)

object ReceiptCodes {

    private val ONLINE = Regex("^O-[0-9A-F]{32}$")
    private val OKP = Regex("^[0-9A-F]{8}(-[0-9A-F]{8}){4}$")
    private val REGISTER = Regex("^[0-9]{16,17}$")
    private val TIME = Regex("^([0-9]{2})([0-9]{2})([0-9]{2})([0-9]{2})([0-9]{2})([0-9]{2})$")
    private val NUMBER = Regex("^[0-9]{1,6}$")

    // The server's own: a return receipt's total is negative.
    private val TOTAL = Regex("^-?[0-9]{1,9}(\\.[0-9]{1,2})?$")

    /**
     * What a scanned text is: an online receipt ID (`O-` + 32 hex) or an offline QR (`OKP:register:YYMMDDHHMISS:number:total`).
     * Anything else is `null` and **must not reach eKasa**, which answers "not found" for malformed input: that would tell the
     * user the receipt doesn't exist.
     */
    fun parse(text: String?): ReceiptCode? {
        val trimmed = text?.trim() ?: return null
        if (trimmed.length == 34 && trimmed.substring(0, 2).uppercase() == "O-") {
            val receiptId = trimmed.uppercase()
            return if (ONLINE.matches(receiptId)) OnlineReceiptCode(receiptId, receiptId) else null
        }

        val parts = trimmed.split(':')
        if (parts.size != 5) return null
        val (okp, register, time, number, total) = parts
        if (!OKP.matches(okp) || !REGISTER.matches(register)) return null
        if (!NUMBER.matches(number) || !TOTAL.matches(total)) return null
        val createdAt = parseTime(time) ?: return null
        return OfflineReceiptCode(trimmed, okp, register, createdAt, number.toInt(), total)
    }

    /** `YYMMDDHHMISS` → its parts, or `null` when it isn't a real moment. `YY` is this century's. */
    fun parseTime(text: String): ReceiptCodeTime? {
        val match = TIME.matchEntire(text) ?: return null
        val (yy, month, day, hours, minutes, seconds) = match.destructured.toList().map { it.toInt() }
        val year = 2000 + yy
        if (month !in 1..12 || day < 1 || day > daysInMonth(year, month)) return null
        if (hours > 23 || minutes > 59 || seconds > 59) return null
        return ReceiptCodeTime(year, month, day, hours, minutes, seconds)
    }

    /** `dd.MM.yyyy HH:mm:ss`, as eKasa's lookup wants it: the code's own digits, rearranged. */
    fun issueDate(time: ReceiptCodeTime): String =
        // Locale.ROOT: a phone set to Arabic or Hindi would otherwise write its own digits.
        String.format(Locale.ROOT, "%02d.%02d.%04d %02d:%02d:%02d", time.day, time.month, time.year, time.hours, time.minutes, time.seconds)

    /** The body eKasa's `receipt/find` takes for this code (RC0 §1). The total is **a JSON number in euros**: `9019` finds nothing. */
    fun lookupBody(code: ReceiptCode): EkasaLookup = when (code) {
        is OnlineReceiptCode -> EkasaOnlineLookup(code.receiptId)
        is OfflineReceiptCode -> EkasaOfflineLookup(
            okp = code.okp,
            cashRegisterCode = code.cashRegisterCode,
            issueDateFormatted = issueDate(code.createdAt),
            receiptNumber = code.receiptNumber,
            totalAmount = BigDecimal(code.total),
        )
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    private operator fun <T> List<T>.component6(): T = this[5]
}
