package com.timeorganizer.usagetracker.data.api.dto

/** `POST tracker/android/instead` (prompt 34): the away timer the user just started, in minutes. */
data class InsteadRequest(val minutes: Int)

/**
 * One thing from the user's own leisure list that fits the away time, or [card] `null` when nothing fits. Read through
 * `loops/InsteadText.card`; every field may be missing on the wire and is then absent, never guessed.
 */
data class InsteadResponse(val card: InsteadCardDto?)

data class InsteadCardDto(
    /** The server's candidate key (`backlog:42`), already recorded as shown there. Safe to log. */
    val key: String?,
    /** The activity's name. User-authored: never log it. */
    val name: String?,
    /** The duration the backlog row states; `null` when the user never filled one in. */
    val minutes: Int?
)
