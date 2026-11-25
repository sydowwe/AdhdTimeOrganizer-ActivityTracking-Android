package com.timeorganizer.usagetracker.diag

/**
 * **Pure.** The decision log's codes (prompt 24), so every monitor says the same thing the same way. Each is built from
 * constants only; see [DiagRing] for why that matters.
 *
 * - `off:switch` / `off:signed-out` / `off:no-channel` — why a feature isn't running (the channel muted, the app's
 *   notifications off, or no permission all read the same to the app).
 * - `no-answer` — `/now` (or the figures) couldn't be read, so nothing started.
 * - `posted` / `withdrawn` — a nudge went up or came down.
 * - `held:<reasons>` — a nudge was due and waits: `server` (quiet hours, an away day), `call-or-dnd`, `car`, `gap` (another
 *   kind of nudge in the last 10 minutes), `away` (the loop check's "Phone away" timer), `desk` (the desk is in use),
 *   `timer` (a timer runs).
 * - `skipped:<reasons>` — the chime's and the loop check's: due, but not said and not saved for later.
 */
object Decisions {

    const val NO_ANSWER = "no-answer"
    const val POSTED = "posted"
    const val WITHDRAWN = "withdrawn"

    /** Why a feature is off, or `null` while it runs. */
    fun off(switchOn: Boolean, signedIn: Boolean, canPost: Boolean): String? = when {
        !switchOn -> "off:switch"
        !signedIn -> "off:signed-out"
        !canPost -> "off:no-channel"
        else -> null
    }

    fun held(
        server: Boolean = false,
        callOrDnd: Boolean = false,
        car: Boolean = false,
        gap: Boolean = false,
        away: Boolean = false,
        desk: Boolean = false,
        timer: Boolean = false
    ): String = "held:" + reasons(server, callOrDnd, car, gap, away, desk, timer)

    fun skipped(callOrDnd: Boolean, gap: Boolean): String = "skipped:" + reasons(callOrDnd = callOrDnd, gap = gap)

    /** How late an alarm came: `alarm:on-time` within a minute, then seconds up to 2 min, then minutes. */
    fun alarm(lateByMs: Long): String = when {
        lateByMs < 60_000L -> "alarm:on-time"
        lateByMs < 120_000L -> "alarm:late-${lateByMs / 1000}s"
        else -> "alarm:late-${lateByMs / 60_000L}m"
    }

    private fun reasons(
        server: Boolean = false,
        callOrDnd: Boolean = false,
        car: Boolean = false,
        gap: Boolean = false,
        away: Boolean = false,
        desk: Boolean = false,
        timer: Boolean = false
    ): String = listOfNotNull(
        "server".takeIf { server },
        "call-or-dnd".takeIf { callOrDnd },
        "car".takeIf { car },
        "gap".takeIf { gap },
        "away".takeIf { away },
        "desk".takeIf { desk },
        "timer".takeIf { timer }
    ).joinToString("+").ifEmpty { "other" }
}
