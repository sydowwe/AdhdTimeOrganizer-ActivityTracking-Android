package com.timeorganizer.usagetracker.data.api.dto

import java.math.BigDecimal

/**
 * The receipt scanner's wire (RI05). The server's routes are `POST tracker/android/receipt/known` and `/scan`, the web's two
 * for the phone's token; eKasa's own lookup is [EkasaLookup]. Every `code` is a key that fetches the real receipt: these
 * objects live only for one request, and none of them is ever logged.
 */
data class ReceiptKnownRequest(val code: String) {
    override fun toString(): String = "ReceiptKnownRequest(…)"
}

/** [answer] is eKasa's response body, verbatim, as the phone got it: text, never parsed and re-serialized. */
data class ReceiptScanRequest(val code: String, val answer: String) {
    override fun toString(): String = "ReceiptScanRequest(…)"
}

/**
 * Whether the user already stored the receipt a code names. [id] null: call eKasa. Otherwise the stored receipt's store and
 * total, all null when [id] is. [chain] is the server's member name (`Tesco`, `Lidl`, `Kaufland`, `Billa`, `Other`).
 */
data class ReceiptKnownResponse(
    val id: Long?,
    val storeName: String?,
    val chain: String?,
    val transactionId: Long?,
    val total: BigDecimal?,
    val currency: String?,
)

/** A stored receipt: `201` new, `200` with [alreadyScanned] when it was stored before. [transactionId]: the card payment it was linked to. */
data class ReceiptScannedResponse(
    val id: Long?,
    val alreadyScanned: Boolean?,
    val transactionId: Long?,
    val storeName: String?,
    val chain: String?,
    val total: BigDecimal?,
    val currency: String?,
)

/** A refusal's body: the framework's problem shape, of which the scanner reads only `errorCode` (`ReceiptErrorCode`'s member name). */
data class ReceiptProblemResponse(val errorCode: String?)

/** What eKasa's `receipt/find` takes (RC0 §1): one of the two. Built by `ReceiptCodes.lookupBody`. */
sealed interface EkasaLookup

data class EkasaOnlineLookup(val receiptId: String) : EkasaLookup {
    override fun toString(): String = "EkasaOnlineLookup(…)"
}

/** [issueDateFormatted] is `dd.MM.yyyy HH:mm:ss`; [totalAmount] goes out as a JSON number in euros (`90.19`). */
data class EkasaOfflineLookup(
    val okp: String,
    val cashRegisterCode: String,
    val issueDateFormatted: String,
    val receiptNumber: Int,
    val totalAmount: BigDecimal,
) : EkasaLookup {
    override fun toString(): String = "EkasaOfflineLookup(…)"
}
