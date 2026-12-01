package com.timeorganizer.usagetracker.data.api.dto

/**
 * [pickups] and [loops] since prompt 14, [interruptions] and [derailments] since 15, [nudges] since 29, [charges] since 37. A
 * server from before ignores them; the phone sends them in requests of their own (empty [sessions]), after the sessions, so an older server's
 * refusal of either could never cost the other.
 */
data class AndroidSyncRequest(
    val sessions: List<AndroidSessionDto>,
    val syncedUpToUtc: String,
    val deviceId: String,
    val pickups: List<AndroidPickupDto> = emptyList(),
    val loops: List<AndroidPickupLoopDto> = emptyList(),
    val interruptions: List<AndroidInterruptionDto> = emptyList(),
    val derailments: List<AndroidDerailmentDto> = emptyList(),
    val nudges: List<AndroidNudgeDto> = emptyList(),
    val charges: List<AndroidChargeDto> = emptyList()
)

/** A charge that lasted its minimum (prompt 37): only when the phone was plugged in. */
data class AndroidChargeDto(
    val startUtc: String
)

/**
 * A nudge, once its answer and outcome are settled (prompt 29). [kind], [answer] and [outcome] are the server's member names
 * (`NudgeKind.wire` …); a `null` is left out by Gson and read there as none.
 */
data class AndroidNudgeDto(
    val kind: String,
    val postedUtc: String,
    val repeat: Boolean,
    val answer: String,
    val answeredUtc: String? = null,
    val outcome: String? = null,
    val outcomeValue: Int? = null,
    val packageName: String? = null,
    val plannerTaskId: Long? = null,
    val budgetId: Long? = null
)

/** A pickup that is over. Instants as a session's: UTC ISO-8601 with milliseconds. */
data class AndroidPickupDto(
    val startUtc: String,
    val endUtc: String,
    val unlocked: Boolean
)

/** A loop the check saw. [rule] and [answer] are the server's member names (`LoopRule.wire`, `LoopAnswer.wire`). */
data class AndroidPickupLoopDto(
    val startUtc: String,
    val endUtc: String,
    val rule: String,
    val pickups: Int,
    val apps: Int,
    val answer: String
)

/** A notification that interrupted (prompt 15): the package and the instant, nothing of its text. */
data class AndroidInterruptionDto(
    val atUtc: String,
    val packageName: String
)

/** A derailment. [endedBy] is the server's member name (`DerailmentEnd.wire`). */
data class AndroidDerailmentDto(
    val packageName: String,
    val notifiedUtc: String,
    val startUtc: String,
    val endUtc: String,
    val endedBy: String
)
