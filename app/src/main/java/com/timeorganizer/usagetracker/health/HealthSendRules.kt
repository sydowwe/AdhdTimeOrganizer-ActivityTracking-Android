package com.timeorganizer.usagetracker.health

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** What one answer means for its row in the queue. */
enum class HealthSendOutcome {
    /** On the server: the row goes, at the first answer. */
    SENT,

    /** The server won't ever take it: the row goes. */
    REFUSED,

    /** Not now, for a reason of this row's own: kept, and the next row is tried. */
    WAIT,

    /** Not now, and nothing else will get through either (offline, signed out, throttled, the server down): the pass ends. */
    STOP
}

/**
 * **Pure.** What each answer does to a waiting dose or check-in, and when a row is too old to send.
 *
 * **Any 2xx removes the row at once**: a write the user undid on the web meanwhile would be stored again by a later resend.
 */
object HealthSendRules {

    /**
     * A row this old is dropped unsent. By then the day it is about is over, and the user may have corrected it on the web by
     * hand: a dose arriving days late would change a log they already trust. A clock put right after running far ahead leaves a
     * row in the future, which is dropped by the same measure instead of waiting for that day to come.
     */
    const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

    /** The phone's clock is more than 5 minutes fast: passes once that time has come, unlike every other 422. */
    private val PASSES_LATER = setOf("DoseInFuture", "CheckInInFuture")

    fun classify(status: Int?, errorBody: String? = null): HealthSendOutcome = when (status) {
        null, 401, 408, 429, in 500..599 -> HealthSendOutcome.STOP
        in 200..299 -> HealthSendOutcome.SENT
        400 -> HealthSendOutcome.REFUSED
        // The server's own 404 has a JSON body when it has one at all. A bare one (or a proxy's page) may be a server from before
        // the routes, so it waits; a medication deleted meanwhile answers the same, and its row ends with MAX_AGE_MS.
        404 -> if (body(errorBody) != null) HealthSendOutcome.REFUSED else HealthSendOutcome.WAIT
        422 -> if (errorCodeOf(errorBody) in PASSES_LATER) HealthSendOutcome.WAIT else HealthSendOutcome.REFUSED
        else -> HealthSendOutcome.WAIT
    }

    fun tooOld(atMs: Long, nowMs: Long): Boolean = nowMs - atMs !in -MAX_AGE_MS until MAX_AGE_MS

    /** The refusal's `errorCode`; `null` when the body has none or isn't the server's. */
    private fun errorCodeOf(errorBody: String?): String? =
        body(errorBody)?.get("errorCode")?.takeIf { it.isJsonPrimitive }?.asString

    private fun body(errorBody: String?): JsonObject? = try {
        errorBody?.takeIf { it.isNotBlank() }?.let { JsonParser.parseString(it) }?.takeIf { it.isJsonObject }?.asJsonObject
    } catch (_: RuntimeException) {
        null
    }
}
