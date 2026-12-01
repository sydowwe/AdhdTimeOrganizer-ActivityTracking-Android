package com.timeorganizer.usagetracker.receipt

import com.google.gson.JsonParser
import com.timeorganizer.usagetracker.data.api.dto.EkasaLookup
import java.math.BigDecimal

/** What eKasa said. */
sealed interface EkasaReply {
    /** Whatever eKasa answered, a `702` included: its body as text, never parsed and re-serialized. */
    data class Answer(val status: Int, val text: String) : EkasaReply {
        override fun toString(): String = "Answer($status, …)"
    }

    /** No answer at all (no signal, blocked, timed out): there is nothing to post to the server. */
    data object Unreachable : EkasaReply
}

/** What our server said: a status and, for a 2xx, the body; `null` status when nothing was learned (offline, a timeout). */
data class ServerReply<out T>(val status: Int?, val body: T? = null, val errorCode: String? = null)

/** The stored receipt the line describes. Any field may be missing on the wire and is then left out of the line, never guessed. */
data class StoredReceipt(
    val id: Long,
    /** It was stored before this scan (`known`, or `scan`'s `alreadyScanned`). */
    val alreadyStored: Boolean,
    val storeName: String?,
    val chain: String?,
    val total: BigDecimal?,
    val currency: String?,
    /** The card payment it was linked to. */
    val transactionId: Long?,
)

/** eKasa's "not registered yet" wait (RC0 §1), read from its own answer: the server says only `NotRegisteredYet`. */
data class NotRegisteredWindow(val notification: String, val days: Int, val upTo: Boolean)

/** Why a scan ended. Every one is worded by the app; the server's message is never shown. */
sealed interface ScanOutcome {
    data class Stored(val receipt: StoredReceipt) : ScanOutcome

    /** Not a receipt code: refused before any request, or the server's `InvalidCode`. */
    data object InvalidCode : ScanOutcome

    /** Our server didn't answer `known` (no signal): nothing was sent to eKasa, nothing kept (decision 05-2). */
    data object Offline : ScanOutcome

    /** eKasa didn't answer: nothing to post. */
    data object EkasaUnreachable : ScanOutcome

    /** A `scan` refusal by its `errorCode`. [window] is eKasa's own wait, for `NotRegisteredYet`. */
    data class Refused(val errorCode: String, val offlineCode: Boolean, val window: NotRegisteredWindow?) : ScanOutcome

    /** 401 after the refresh: the phone is signed out. */
    data object SignedOut : ScanOutcome

    /** 404 / 403: a server from before RI05 (deploy the server first). */
    data object NotOnServer : ScanOutcome

    /** Anything else (a 5xx, an unknown body, eKasa answered but the post was lost). */
    data object ServerFailed : ScanOutcome
}

/** What a scan calls; the screen passes the real calls, the tests fakes. */
interface ScanCalls {
    suspend fun known(code: String): ServerReply<StoredReceipt>
    suspend fun askEkasa(body: EkasaLookup): EkasaReply
    suspend fun scan(code: String, answer: String): ServerReply<StoredReceipt>
}

object ScanFlow {

    /** eKasa's "not registered yet" notifications and how long each says to wait (RC0 §1, the web's `ekasaCode.ts`). */
    private val NOT_REGISTERED = mapOf(
        "IN_RANGE" to (2 to false),
        "IN_RANGE_V2" to (4 to false),
        "EXEMPTION_IN_RANGE" to (30 to true),
    )

    /**
     * One scan, in the web's order (`scanFlow.ts`): refuse a malformed code **before any call** → ask our server whether
     * it's stored (then stop: **eKasa isn't called**) → call eKasa once → post its answer verbatim, whatever it said. Never
     * retries anything.
     */
    suspend fun run(text: String?, calls: ScanCalls): ScanOutcome {
        val code = ReceiptCodes.parse(text) ?: return ScanOutcome.InvalidCode
        val offline = code is OfflineReceiptCode

        val known = calls.known(code.code)
        if (known.status == null) return ScanOutcome.Offline
        if (!isSuccess(known.status)) return failure(known, offline, null)
        // A 2xx with no stored receipt (`id` null) is the one way on to eKasa.
        known.body?.let { return ScanOutcome.Stored(it) }

        val reply = calls.askEkasa(ReceiptCodes.lookupBody(code))
        if (reply !is EkasaReply.Answer) return ScanOutcome.EkasaUnreachable

        val scanned = calls.scan(code.code, reply.text)
        if (isSuccess(scanned.status)) return scanned.body?.let { ScanOutcome.Stored(it) } ?: ScanOutcome.ServerFailed
        return failure(scanned, offline, reply.text)
    }

    private fun isSuccess(status: Int?): Boolean = status != null && status in 200..299

    private fun failure(reply: ServerReply<*>, offline: Boolean, answer: String?): ScanOutcome = when (reply.status) {
        null -> ScanOutcome.ServerFailed
        401 -> ScanOutcome.SignedOut
        403, 404 -> ScanOutcome.NotOnServer
        422 -> when (val code = reply.errorCode) {
            null -> ScanOutcome.ServerFailed
            "InvalidCode" -> ScanOutcome.InvalidCode
            else -> ScanOutcome.Refused(code, offline, if (code == "NotRegisteredYet" && answer != null) notRegisteredWindow(answer) else null)
        }
        else -> ScanOutcome.ServerFailed
    }

    /** How long eKasa says to wait, from its own answer's `notification`; `null` for any other answer, or one that isn't JSON. */
    fun notRegisteredWindow(answer: String): NotRegisteredWindow? {
        val notification = try {
            val json = JsonParser.parseString(answer)
            if (!json.isJsonObject) return null
            json.asJsonObject.get("notification")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        } catch (_: Exception) {
            return null
        } ?: return null
        val (days, upTo) = NOT_REGISTERED[notification] ?: return null
        return NotRegisteredWindow(notification, days, upTo)
    }
}
