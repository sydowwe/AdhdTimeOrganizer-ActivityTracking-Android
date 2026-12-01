package com.timeorganizer.usagetracker.charge

/** Who looked at the battery: the charging-constrained job (at the plug-in) or a sync's or the app start's sample. */
enum class ChargeSeen { JOB, SAMPLE }

/** The charge going on now, as last seen: [startMs] exact when [ChargeSeen.JOB] saw it first. */
data class OpenCharge(val startMs: Long, val exact: Boolean, val lastSeenMs: Long, val queued: Boolean)

/** A charge that lasted [ChargeLog.MIN_MS], waiting to be sent ([sentAtMs] `null`) or kept a while after. */
data class ChargeEntry(val startMs: Long, val sentAtMs: Long? = null)

data class ChargeState(val open: OpenCharge? = null, val entries: List<ChargeEntry> = emptyList())

/**
 * What one look at the battery did: the new state, whether the plug-in job should be armed again (the phone is off the
 * charger, so the next plug-in is news), and a code for the decision log, `null` when nothing changed.
 */
data class ChargeStep(val state: ChargeState, val rearm: Boolean, val code: String?)

/**
 * **Pure.** When the phone was put on the charger (android prompt 37): "Parked 23:10" on the web's nights.
 *
 * - **Plugged in, not charging.** The caller reads the battery's `EXTRA_PLUGGED` (cable, wireless or dock), so a phone holding
 *   its battery at 80 % by a protection mode is still on the charger.
 * - **The start** is the first look that found it plugged in: the charging-constrained job's run (within moments of the
 *   plug-in, if Android runs it then: not yet measured) or else a sync's sample (every 15 min while plugged in, which keeps
 *   the phone out of Doze). A later look never moves it earlier or later.
 * - **A charge goes to the server once it has lasted [MIN_MS]**, seen by a later look still plugged in; a top-up shorter than
 *   that never leaves the phone. Only its start is sent; the server picks the night's (`AndroidNightParking`).
 * - **A silence longer than [MAX_GAP_MS]** between looks (the phone off, the app stopped) can hide an unplug, so the charge
 *   ends at its last look and a new one starts now, not exact.
 * - **A pause (prompt 17) records nothing new**: no charge starts while tracking is paused. One already going goes on.
 */
object ChargeLog {

    /** A charge shorter than this is a top-up, not the phone put down. */
    const val MIN_MS = 30 * 60 * 1000L

    /** Twice the sync's 15-min period, plus slack: longer and the charge might have ended unseen. */
    const val MAX_GAP_MS = 60 * 60 * 1000L

    const val KEEP_SENT_MS = 7 * 24 * 60 * 60 * 1000L
    const val KEEP_UNSENT_MS = 30 * 24 * 60 * 60 * 1000L

    fun observe(state: ChargeState, nowMs: Long, plugged: Boolean, seen: ChargeSeen, paused: Boolean): ChargeStep {
        val open = state.open
        if (!plugged) {
            return if (open == null) ChargeStep(state, rearm = true, code = null)
            else ChargeStep(state.copy(open = null), rearm = true, code = "end")
        }

        if (open != null && nowMs - open.lastSeenMs <= MAX_GAP_MS) {
            val seenNow = open.copy(lastSeenMs = maxOf(open.lastSeenMs, nowMs))
            if (seenNow.queued || seenNow.lastSeenMs - seenNow.startMs < MIN_MS) {
                return ChargeStep(state.copy(open = seenNow), rearm = false, code = null)
            }
            return ChargeStep(
                ChargeState(seenNow.copy(queued = true), state.entries + ChargeEntry(seenNow.startMs)),
                rearm = false,
                code = "lasted"
            )
        }

        // No charge going on, or one whose end a silence may have hidden: it stays what its last look made it.
        if (paused) return ChargeStep(state.copy(open = null), rearm = false, code = if (open != null) "gap" else null)
        val started = OpenCharge(startMs = nowMs, exact = seen == ChargeSeen.JOB, lastSeenMs = nowMs, queued = false)
        val code = (if (open != null) "gap+" else "") + if (seen == ChargeSeen.JOB) "start:job" else "start:sample"
        return ChargeStep(state.copy(open = started), rearm = false, code = code)
    }

    /** The charges the server hasn't acknowledged, oldest first. */
    fun unsent(state: ChargeState): List<ChargeEntry> = state.entries.filter { it.sentAtMs == null }.sortedBy { it.startMs }

    fun markSent(state: ChargeState, startsMs: Set<Long>, nowMs: Long): ChargeState = state.copy(
        entries = state.entries.map { if (it.sentAtMs == null && it.startMs in startsMs) it.copy(sentAtMs = nowMs) else it }
    )

    /** Sent charges are kept [KEEP_SENT_MS], unsent ones [KEEP_UNSENT_MS] (an old server never acknowledges them). */
    fun prune(state: ChargeState, nowMs: Long): ChargeState = state.copy(
        entries = state.entries.filter {
            nowMs - it.startMs < if (it.sentAtMs != null) KEEP_SENT_MS else KEEP_UNSENT_MS
        }
    )
}
