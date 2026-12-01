package com.timeorganizer.usagetracker.receipt

import com.google.gson.Gson
import com.timeorganizer.usagetracker.data.api.RetrofitClient
import com.timeorganizer.usagetracker.data.api.dto.EkasaLookup
import com.timeorganizer.usagetracker.data.api.dto.ReceiptKnownRequest
import com.timeorganizer.usagetracker.data.api.dto.ReceiptKnownResponse
import com.timeorganizer.usagetracker.data.api.dto.ReceiptProblemResponse
import com.timeorganizer.usagetracker.data.api.dto.ReceiptScanRequest
import com.timeorganizer.usagetracker.data.api.dto.ReceiptScannedResponse
import kotlinx.coroutines.CancellationException
import retrofit2.Response

/** **Pure.** The server's two answers → what the scan screen reads. */
object ReceiptWire {

    /** `known`'s answer: the stored receipt, or `null` when there is none (`id` null: call eKasa). */
    fun stored(known: ReceiptKnownResponse?): StoredReceipt? {
        val id = known?.id ?: return null
        return StoredReceipt(id, true, known.storeName, known.chain, known.total, known.currency, known.transactionId)
    }

    /** `scan`'s answer; `null` when it names no receipt (a body the server never sends). */
    fun stored(scanned: ReceiptScannedResponse?): StoredReceipt? {
        val id = scanned?.id ?: return null
        return StoredReceipt(
            id, scanned.alreadyScanned == true, scanned.storeName, scanned.chain, scanned.total, scanned.currency, scanned.transactionId,
        )
    }

    /** A refusal's `errorCode`; `null` when the body has none or isn't JSON (a proxy's page). */
    fun errorCodeOf(body: String?): String? = try {
        body?.let { Gson().fromJson(it, ReceiptProblemResponse::class.java)?.errorCode }
    } catch (_: Exception) {
        null
    }
}

/** The real calls: our server through `RetrofitClient` (the phone's token), eKasa through its own [EkasaClient]. */
object ReceiptCalls : ScanCalls {

    override suspend fun known(code: String): ServerReply<StoredReceipt> =
        call({ RetrofitClient.apiService.receiptKnown(ReceiptKnownRequest(code)) }, ReceiptWire::stored)

    override suspend fun askEkasa(body: EkasaLookup): EkasaReply = EkasaClient.find(body)

    override suspend fun scan(code: String, answer: String): ServerReply<StoredReceipt> =
        call({ RetrofitClient.apiService.receiptScan(ReceiptScanRequest(code, answer)) }, ReceiptWire::stored)

    private suspend fun <T> call(request: suspend () -> Response<T>, read: (T?) -> StoredReceipt?): ServerReply<StoredReceipt> = try {
        val response = request()
        if (response.isSuccessful) {
            ServerReply(response.code(), read(response.body()))
        } else {
            ServerReply(response.code(), errorCode = ReceiptWire.errorCodeOf(response.errorBody()?.string()))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Offline, a timeout. Never log it: the request carries the code.
        ServerReply(null)
    }
}
