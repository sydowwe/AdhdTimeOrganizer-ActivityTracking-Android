package com.timeorganizer.usagetracker.focus

import com.timeorganizer.usagetracker.now.NowBlock
import com.timeorganizer.usagetracker.now.NowFacts
import com.timeorganizer.usagetracker.ramp.RampBlocks

/**
 * A planned block the focus mode follows: its id, instants and importance, **no name** — kept in prefs so an alarm with no
 * answer from the server can still turn the mode on at a block's start and off at its end.
 */
data class FocusBlock(
    val plannerTaskId: Long,
    val startMs: Long,
    val endMs: Long,
    val isOptional: Boolean = false,
    val isCritical: Boolean = false
) {
    companion object {
        fun of(block: NowBlock) = FocusBlock(block.plannerTaskId, block.startMs, block.endMs, block.isOptional, block.isCritical)

        /** `/now`'s blocks covering now and the next, once each. */
        fun fromFacts(facts: NowFacts): List<FocusBlock> =
            (facts.current + listOfNotNull(facts.next)).map(::of).distinctBy { it.plannerTaskId }
    }
}

/**
 * **Pure.** The two rules that keep the app from talking to itself (1.9.0 looped): Android answers each change the app makes
 * to its own mode with a status broadcast, and the app listens for that broadcast to hear the user's changes.
 */
object FocusRules {

    /** A status broadcast this soon after the app's own change is Android's answer to it, not the user's doing. */
    const val ECHO_MS = 10_000L

    /** The mode's grey screen differs from the setting. No effects at all reads back as `null`: that is "not grey". */
    fun needsGreyUpdate(current: Boolean?, wanted: Boolean): Boolean = (current ?: false) != wanted

    fun isEcho(nowMs: Long, lastWriteMs: Long): Boolean = lastWriteMs > 0L && nowMs - lastWriteMs in 0 until ECHO_MS
}

/** What the focus mode remembers across restarts: ids and instants only. */
data class FocusState(
    /** The block the app turned the mode on for; `null` while the app holds it off. */
    val onForBlockId: Long? = null,
    /** That block's end as last heard: the mode goes off then. */
    val onUntilMs: Long = 0L,
    /**
     * Blocks the mode stays off for, each with its end for pruning: the user turned the mode off during one (the Modes tile,
     * or the card's "End for this block"), or the start ramp's **Not this one** skipped it.
     */
    val ended: Map<Long, Long> = emptyMap(),
    /** The blocks last heard from `/now`, used when the server can't be asked. */
    val kept: List<FocusBlock> = emptyList()
) {
    companion object {
        val NONE = FocusState()
    }
}

/** Why the focus mode isn't running. */
enum class FocusOff {
    /** The card's switch is off. */
    SWITCH,
    SIGNED_OUT,

    /** Do Not Disturb access is missing or was withdrawn: the app can't touch a mode at all. */
    NO_ACCESS,

    /** The mode was turned off in Android's own settings (Modes / Do Not Disturb schedules): setting it does nothing. */
    RULE_DISABLED
}

data class FocusInput(
    val nowMs: Long,
    val switchOn: Boolean,
    val signedIn: Boolean,
    val access: Boolean,
    /** The mode exists and is enabled in Android's settings. */
    val ruleEnabled: Boolean,
    val blocks: RampBlocks,
    /** `/now`'s blocks covering now and the next; `null` without an answer, when the kept ones stand in. */
    val heard: List<FocusBlock>?,
    /**
     * What Android says about the mode right now: on, off, or `null` when it can't tell (below Android 15 the app reads only
     * the interruption filter, and a filter other than "all" may be someone else's Do Not Disturb).
     */
    val readsOn: Boolean?
)

enum class FocusAction { TURN_ON, TURN_OFF, NONE }

data class FocusStep(
    val state: FocusState,
    val action: FocusAction,
    /** Why the mode isn't running, or `null` while it is in charge (on or off by the plan). */
    val off: FocusOff?,
    /** Take the mode out of Android's settings altogether: the switch went off, or the user signed out. */
    val removeRule: Boolean,
    /** The block the mode now runs for. */
    val block: FocusBlock?,
    /** The user turned the mode off during its block: it stays off until the next block. */
    val endedByUser: Boolean,
    /** The next moment something changes: the running block's end, or the next admitted block's start. */
    val wakeAtMs: Long?
)

/**
 * **Pure.** The focus mode (prompt 30): Android's own Do Not Disturb mode, owned by the app, on for the length of each
 * planned block the user's filter admits.
 *
 * - **It follows the plan** (decision 30-2): on at a block's start whether or not the block was started — silence before
 *   starting helps someone start — or as soon as a late look finds one running; off at its end, and off as soon as the block
 *   leaves `/now` (completed, cancelled, moved). A block extended in the planner keeps it on to its new end.
 * - **Which blocks:** the start ramp's three choices, its own setting, All but Optional by default (decision 30-1).
 * - **The user ends it for one block** (decision 30-5) by turning the mode off from Android's tile or Modes page, or with the
 *   card's "End for this block": the policy sees the mode read off while it should run, and leaves that block alone.
 * - **Overlapping blocks:** the one ending last decides, so the mode doesn't blink off between them.
 * - **Without an answer from the server** the kept blocks stand in: a phone offline at a block's start still goes quiet.
 */
object FocusModePolicy {

    /** An ended block is forgotten a day after its end. */
    const val KEEP_ENDED_MS = 24L * 60 * 60 * 1000

    fun decide(state: FocusState, input: FocusInput): FocusStep {
        val nowMs = input.nowMs
        val kept = input.heard ?: state.kept
        var ended = state.ended.filterValues { endMs -> endMs + KEEP_ENDED_MS > nowMs }

        val off = when {
            !input.switchOn -> FocusOff.SWITCH
            !input.signedIn -> FocusOff.SIGNED_OUT
            !input.access -> FocusOff.NO_ACCESS
            !input.ruleEnabled -> FocusOff.RULE_DISABLED
            else -> null
        }
        if (off != null) {
            // Without access there is nothing to turn off: Android takes an app's modes away with the access.
            val wasOn = state.onForBlockId != null || input.readsOn == true
            val action = if (off != FocusOff.NO_ACCESS && wasOn) FocusAction.TURN_OFF else FocusAction.NONE
            return FocusStep(
                state = FocusState(ended = ended, kept = kept),
                action = action,
                off = off,
                removeRule = off == FocusOff.SWITCH || off == FocusOff.SIGNED_OUT,
                block = null,
                endedByUser = false,
                wakeAtMs = null
            )
        }

        // The mode reads off while the app had it on for a block still running: the user turned it off for this block.
        var onFor = state.onForBlockId
        var endedByUser = false
        if (onFor != null && input.readsOn == false && nowMs < state.onUntilMs) {
            ended = ended + (onFor to state.onUntilMs)
            endedByUser = true
            onFor = null
        }

        val admitted = kept.filter { input.blocks.admits(it.isOptional, it.isCritical) && it.plannerTaskId !in ended }
        val running = admitted.filter { it.startMs <= nowMs && nowMs < it.endMs }.maxByOrNull { it.endMs }

        if (running != null) {
            // On already for this block (a mode read off here was the user's, handled above): nothing to set again.
            val alreadyOn = onFor == running.plannerTaskId
            return FocusStep(
                state = FocusState(running.plannerTaskId, running.endMs, ended, kept),
                action = if (alreadyOn) FocusAction.NONE else FocusAction.TURN_ON,
                off = null,
                removeRule = false,
                block = running,
                endedByUser = endedByUser,
                wakeAtMs = running.endMs
            )
        }

        val turnOff = onFor != null || input.readsOn == true
        return FocusStep(
            state = FocusState(null, 0L, ended, kept),
            action = if (turnOff) FocusAction.TURN_OFF else FocusAction.NONE,
            off = null,
            removeRule = false,
            block = null,
            endedByUser = endedByUser,
            wakeAtMs = admitted.filter { it.startMs > nowMs }.minOfOrNull { it.startMs }
        )
    }

    /**
     * The mode stays off for [blockId] from now on: the card's "End for this block", or the start ramp's **Not this one**.
     * Its end is the kept one when known, else a day from [nowMs] (only pruning reads it).
     */
    fun end(state: FocusState, blockId: Long, nowMs: Long): FocusState {
        val endMs = state.kept.firstOrNull { it.plannerTaskId == blockId }?.endMs
            ?: state.onUntilMs.takeIf { state.onForBlockId == blockId }
            ?: (nowMs + KEEP_ENDED_MS)
        return state.copy(ended = state.ended + (blockId to endMs))
    }
}
