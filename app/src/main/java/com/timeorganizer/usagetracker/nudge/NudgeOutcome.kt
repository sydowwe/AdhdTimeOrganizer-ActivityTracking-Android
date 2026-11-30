package com.timeorganizer.usagetracker.nudge

import com.timeorganizer.usagetracker.chime.ChimeSchedule
import com.timeorganizer.usagetracker.drift.DriftPolicy
import java.time.Instant
import java.time.ZoneId

/**
 * Which nudge a row is (prompt 29). [wire] is the server's `NudgeKind` member name; the row stores [name], so neither may be
 * renamed.
 */
enum class NudgeKind(val wire: String) {
    DRIFT("Drift"),
    BREAK("Break"),
    RAMP("StartRamp"),
    CHIME("Chime"),
    LIMIT("DailyLimit"),
    LOOP("LoopCheck"),
    BLOCK_END("BlockEnd")
}

/** What became of a nudge on screen. [wire] is the server's `NudgeAnswer` member name. */
enum class NudgeAnswer(val wire: String) {
    BACK_TO_IT("BackToIt"),
    SWITCH_PLAN("SwitchPlan"),
    FIVE_MORE("FiveMore"),
    DONE_FOR_NOW("DoneForNow"),
    START_NOW("StartNow"),
    IN_TWO_MIN("InTwoMin"),
    NOT_THIS_ONE("NotThisOne"),
    PUT_AWAY("PutAway"),
    FINE("Fine"),
    NOT_TODAY("NotToday"),
    OK("Ok"),
    NOTE("Note"),

    /** The notification's delete intent: only the kinds that set one can say it. */
    SWIPED("Swiped"),

    /** Gone on its own timeout: the chime always; the ramp and the heads-up taken down at or after their block's end. */
    EXPIRED("Expired"),

    /** Taken down by the app before its time. */
    WITHDRAWN("Withdrawn"),

    /** Nothing can be known (the daily limit has no buttons and no delete intent), or nothing was heard for a day and a half. */
    NONE("None");

    /** A post after this answer is the same nudge asked again. */
    val asksAgain: Boolean get() = this == FIVE_MORE || this == IN_TWO_MIN
}

/** What followed, settled by [NudgeOutcome]. [wire] is the server's `NudgeOutcome` member name. */
enum class NudgeResult(val wire: String) {
    LEFT("Left"),
    STAYED("Stayed"),
    STARTED("Started"),
    SKIPPED("Skipped"),
    NEITHER("Neither"),

    /** The value is minutes. */
    MINUTES("Minutes"),

    /** The value is unlocks. */
    UNLOCKS("Unlocks")
}

/** An outcome, with the count for [NudgeResult.MINUTES] / [NudgeResult.UNLOCKS]. */
data class Settled(val result: NudgeResult, val value: Int? = null)

/** A stretch a counted app was in front, `[startMs, endMs)`. */
data class InFront(val startMs: Long, val endMs: Long)

/**
 * **Pure.** What followed each kind of nudge (prompt 29, decision 29-1), from the usage log's own definitions, so the same
 * window read twice — or read in pieces — settles the same way.
 *
 * - **Drift and the chime:** did the user leave the counted apps within [DRIFT_WINDOW_MS] / [CHIME_WINDOW_MS]? "Left" is each
 *   kind's own gap: out of them for longer than drift's minute ([DriftPolicy.RESET_GAP_MS]) or the chime's three
 *   ([ChimeSchedule.RESET_GAP_MS]), the gap starting inside the window. Screen off is out.
 * - **The start ramp:** started ("Start now", or the block seen in progress), skipped ("Not this one"), or neither by the
 *   block's end.
 * - **A daily limit:** the minutes in its apps from the nudge to the end of that day (split-screen once).
 * - **The loop check:** the unlocks in the [LOOP_WINDOW_MS] after the check-in.
 * - **A break and the block-end heads-up** settle nothing here: the break's is read on the server from the desk's own minutes
 *   (the phone sees only the desk's last minute), and the heads-up has only its answer.
 */
object NudgeOutcome {

    const val MINUTE_MS = 60_000L
    const val DRIFT_WINDOW_MS = 2 * MINUTE_MS
    const val CHIME_WINDOW_MS = 2 * MINUTE_MS
    const val LOOP_WINDOW_MS = 30 * MINUTE_MS

    /** How far before a post the log is read, so the sitting in front at the post is seen whole. */
    const val LOOKBACK_MS = 60 * MINUTE_MS

    fun windowMs(kind: NudgeKind): Long = when (kind) {
        NudgeKind.DRIFT -> DRIFT_WINDOW_MS
        NudgeKind.CHIME -> CHIME_WINDOW_MS
        NudgeKind.LOOP -> LOOP_WINDOW_MS
        else -> 0L
    }

    fun gapMs(kind: NudgeKind): Long = when (kind) {
        NudgeKind.DRIFT -> DriftPolicy.RESET_GAP_MS
        NudgeKind.CHIME -> ChimeSchedule.RESET_GAP_MS
        else -> 0L
    }

    /**
     * From when the outcome can be decided: the window and the gap after a drift or chime post, the window after a loop
     * check, the block's end for the ramp ([blockEndMs]), the end of the post's day for a limit, the post itself for the two
     * that settle nothing.
     */
    fun settlesAtMs(kind: NudgeKind, postedMs: Long, blockEndMs: Long?, zone: ZoneId): Long = when (kind) {
        NudgeKind.DRIFT, NudgeKind.CHIME -> postedMs + windowMs(kind) + gapMs(kind)
        NudgeKind.LOOP -> postedMs + LOOP_WINDOW_MS
        NudgeKind.RAMP -> maxOf(postedMs, blockEndMs ?: postedMs)
        NudgeKind.LIMIT -> dayEndMs(postedMs, zone)
        NudgeKind.BREAK, NudgeKind.BLOCK_END -> postedMs
    }

    /** The next local midnight after [atMs] on [zone]'s clock. */
    fun dayEndMs(atMs: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * Drift and chime: [NudgeResult.LEFT] as soon as an out-gap longer than [gapMs] starts inside `[postedMs, postedMs +
     * windowMs]`; [NudgeResult.STAYED] once the log is read past the last moment such a gap could still prove itself;
     * `null` before. [inFront] is the counted apps' sittings, in any order, overlapping or not; read up to [readUntilMs].
     */
    fun left(inFront: List<InFront>, postedMs: Long, windowMs: Long, gapMs: Long, readUntilMs: Long): NudgeResult? {
        val lastStartMs = postedMs + windowMs
        var outFromMs = postedMs
        for (span in merge(inFront, postedMs, readUntilMs)) {
            if (span.startMs > outFromMs) {
                if (outFromMs > lastStartMs) break
                if (span.startMs - outFromMs > gapMs) return NudgeResult.LEFT
            }
            outFromMs = maxOf(outFromMs, span.endMs)
        }
        if (outFromMs <= lastStartMs && readUntilMs - outFromMs > gapMs) return NudgeResult.LEFT
        return if (readUntilMs > lastStartMs + gapMs) NudgeResult.STAYED else null
    }

    /** The limit's apps' time in front from [postedMs] to [untilMs], in whole minutes (half up), split-screen once. */
    fun minutesIn(inFront: List<InFront>, postedMs: Long, untilMs: Long): Int {
        val ms = merge(inFront, postedMs, untilMs).sumOf { it.endMs - it.startMs }
        return ((ms + MINUTE_MS / 2) / MINUTE_MS).toInt()
    }

    /** The unlocks starting in `(postedMs, postedMs + LOOP_WINDOW_MS]`; [unlocksAtMs] are the pickups' starts that unlocked. */
    fun unlocksAfter(unlocksAtMs: List<Long>, postedMs: Long): Int =
        unlocksAtMs.count { it > postedMs && it <= postedMs + LOOP_WINDOW_MS }

    /** The ramp: started wins (the user's own act), then skipped; neither only once the block is over. */
    fun ramp(answer: NudgeAnswer?, startedSeen: Boolean, blockEndMs: Long, nowMs: Long): NudgeResult? = when {
        answer == NudgeAnswer.START_NOW || startedSeen -> NudgeResult.STARTED
        answer == NudgeAnswer.NOT_THIS_ONE -> NudgeResult.SKIPPED
        nowMs >= blockEndMs -> NudgeResult.NEITHER
        else -> null
    }

    /**
     * A ramp or heads-up taken down at or after its block's end went with the block ([NudgeAnswer.EXPIRED]: the notification's
     * own timeout, which says nothing to the app); before it, the app withdrew it.
     */
    fun takenDown(kind: NudgeKind, untilMs: Long, nowMs: Long): NudgeAnswer =
        if ((kind == NudgeKind.RAMP || kind == NudgeKind.BLOCK_END) && nowMs >= untilMs) NudgeAnswer.EXPIRED else NudgeAnswer.WITHDRAWN

    /** The sittings clipped to `[fromMs, toMs)`, sorted and joined where they touch or overlap. */
    private fun merge(inFront: List<InFront>, fromMs: Long, toMs: Long): List<InFront> {
        val merged = mutableListOf<InFront>()
        for (span in inFront.sortedBy { it.startMs }) {
            val start = maxOf(span.startMs, fromMs)
            val end = minOf(span.endMs, toMs)
            if (end <= start) continue
            val last = merged.lastOrNull()
            if (last != null && start <= last.endMs) merged[merged.size - 1] = last.copy(endMs = maxOf(last.endMs, end))
            else merged += InFront(start, end)
        }
        return merged
    }
}
