package com.timeorganizer.usagetracker.blockend

import com.timeorganizer.usagetracker.drift.DriftSitting
import com.timeorganizer.usagetracker.now.NowBlock
import com.timeorganizer.usagetracker.now.NowFacts
import com.timeorganizer.usagetracker.ramp.RampBlocks

/**
 * What the heads-up knows, saved across restarts so a restart doesn't warn twice. Ids and instants only, no names.
 */
data class BlockEndState(
    /** Blocks warned about (or let go), by planner task id, each with the end it was settled for. */
    val settled: Map<Long, Long> = emptyMap(),
    /** The heads-up on screen: its block and that block's end, so it can be withdrawn without an answer from the server. */
    val showingBlockId: Long? = null,
    val showingEndMs: Long = 0L
) {
    companion object {
        val NONE = BlockEndState()
    }
}

data class BlockEndInput(
    val nowMs: Long,
    /** The switch, signed in, and something to post with. Off ends everything. */
    val enabled: Boolean,
    /** Its own filter, separate from the ramp's (decision 33-1). */
    val blocks: RampBlocks,
    /** `/now`; `null` when the server couldn't be asked: nothing new is said. */
    val facts: NowFacts?,
    /** Sittings in apps a rule maps to an activity, in the lookback; read only while a warning is due. */
    val sittings: List<DriftSitting> = emptyList(),
    /** Package → the activity its rule maps it to (the drift nudge's cached rules). */
    val ruleActivities: Map<String, Long> = emptyMap(),
    /** A call, Do Not Disturb or car mode: a due heads-up waits. */
    val locallySilent: Boolean = false,
    /** The loop check's "Phone away" timer runs until then: a due heads-up waits. */
    val awayUntilMs: Long? = null
)

/** What the heads-up can say about after the block. */
enum class BlockEndAfter {
    /** `/now`'s `next` starts at or after this block's end: "Next: Email at 11:30." */
    NEXT,

    /** No `next`: "Nothing planned after." */
    NOTHING,

    /** The `next` starts inside this block, so it isn't what comes after; the heads-up doesn't say. */
    UNKNOWN
}

/**
 * "Thesis ends in 5 min · Next: Email at 11:30." [block] and [next] carry user-authored names: never log them.
 * @param leftMs how long the block has left as it is said.
 */
data class BlockEndNudge(val block: NowBlock, val leftMs: Long, val after: BlockEndAfter, val next: NowBlock? = null)

data class BlockEndStep(
    val state: BlockEndState,
    val post: BlockEndNudge? = null,
    /** The heads-up on screen is out of date: its block ended, was extended or shortened, completed, cancelled or moved. */
    val cancel: Boolean = false,
    /** Look again then, in-process: a hold ends, a warning comes due, the shown block ends. */
    val recheckAtMs: Long? = null,
    /** Wake the phone then (an alarm): the next warning comes due, or a held one is looked at again. */
    val wakeAtMs: Long? = null,
    /** Blocks left to the desk this time: it was in use when their warning came due (decision 33-2). */
    val leftToDesk: Boolean = false,
    /** Why a due heads-up waits, for the decision log; empty when none does. */
    val heldBy: Set<BlockEndHold> = emptySet()
)

/** What holds a due heads-up back. */
enum class BlockEndHold { SERVER, LOCAL, AWAY, DESK }

/**
 * **Pure.** The block-end heads-up (prompt 33), the desktop tracker's `BlockEndPolicy` for the phone and the start ramp's
 * mirror image: [LEAD_MS] before a block the user is in ends, one quiet notification — *"Thesis ends in 5 min · Next: Email
 * at 11:30."* — with **OK** (and **Note where I stopped**), so a thought can be finished rather than cut.
 *
 * - **When.** [LEAD_MS] before the end of a block covering now. Held under the quiet conditions, with the minutes left said
 *   as they are when it shows; let go once less than [MIN_LEFT_MS] is left. A block shorter than [MIN_BLOCK_MS] gets none.
 * - **Only a block the user is in** (decision 33-1): started (`inProgress`, by the ramp or the planner), or the desk's last
 *   minute on plan inside the block within [RECENT_MS], or an app a rule maps to the block's activity in front on this phone
 *   within [RECENT_MS]. A warning about a block the user wasn't doing would read as "you wasted it". A timer doesn't hold it:
 *   the block's own countdown rings only at the end.
 * - **Which blocks** — its own [RampBlocks] setting, All but Optional by default.
 * - **Who speaks** (decision 33-2): the device in front of the user, as the break's end (desktop decision D10-1). The desk
 *   warns someone at it, so a desk in use when the warning came due (its last active minute ended at or after `end − lead`)
 *   had its turn: the block is left to it, for good. A desk in use since then, but not then, holds the phone's heads-up until
 *   it goes idle (the server says so 2–4 min after the user stands up).
 * - **Once per block end.** Settled by planner task id with the end it was for, so a block extended in the planner is warned
 *   about again before its new end. Withdrawn at the block's end, and earlier when the block's end moves (a new warning follows
 *   for the new end) or it is no longer listed before its end (completed, cancelled, moved).
 * - **The next block's ramp.** When the named next block starts within [FOLLOWS_WITHIN_MS] of this one's end, the caller tells
 *   the ramp ([handsOverTo], `StartRampPolicy.announce`): it waits a few minutes into that block and asks only if the user
 *   hasn't moved on. The heads-up is outside the 10-minute gap between nudge kinds, or it would hold that ramp back.
 */
object BlockEndPolicy {

    const val MINUTE_MS = 60_000L

    /** How long before the end the heads-up speaks. */
    const val LEAD_MS = 5 * MINUTE_MS

    /** Less left than this and the warning is let go: a "1 min" warning is no warning. */
    const val MIN_LEFT_MS = MINUTE_MS

    /** A block shorter than this gets no warning. */
    const val MIN_BLOCK_MS = 20 * MINUTE_MS

    /** An on-plan minute (at the desk or on the phone) this recent says the user is in the block. */
    const val RECENT_MS = 10 * MINUTE_MS

    /** A next block starting this soon after the end is the one the heads-up hands over to (`NudgeGap.MIN_GAP_MS`). */
    const val FOLLOWS_WITHIN_MS = 10 * MINUTE_MS

    /** A held or not-yet-in warning is looked at again this often. */
    const val RECHECK_MS = MINUTE_MS

    /** A settled block is remembered this long past its end, as the ramp's are. */
    const val REMEMBER_MS = 24 * 60 * MINUTE_MS

    fun decide(state: BlockEndState, input: BlockEndInput): BlockEndStep {
        val nowMs = input.nowMs
        if (!input.enabled) return BlockEndStep(BlockEndState.NONE, cancel = state.showingBlockId != null)

        var current = prune(state, nowMs)

        // No answer: nothing new is said. The heads-up still up leaves once its block is over by the end last heard.
        val facts = input.facts ?: return if (current.showingBlockId != null && nowMs >= current.showingEndMs) {
            BlockEndStep(withdrawn(current), cancel = true)
        } else {
            BlockEndStep(current, recheckAtMs = current.showingEndMs.takeIf { current.showingBlockId != null })
        }

        // A reused answer may call "next" a block that has begun meanwhile.
        val covering = (facts.current + listOfNotNull(facts.next))
            .distinctBy { it.plannerTaskId }
            .filter { it.startMs <= nowMs && nowMs < it.endMs }

        var cancel = false
        current.showingBlockId?.let { id ->
            val listed = covering.firstOrNull { it.plannerTaskId == id }
            if (nowMs >= current.showingEndMs || listed == null || listed.endMs != current.showingEndMs) {
                current = withdrawn(current)
                cancel = true
            }
        }

        var leftToDesk = false
        var waitingToBeIn = false
        for (block in covering.sortedBy { it.endMs }) {
            if (current.settled[block.plannerTaskId] == block.endMs) continue
            if (!input.blocks.admits(block) || block.endMs - block.startMs < MIN_BLOCK_MS) continue

            val leftMs = block.endMs - nowMs
            if (leftMs > LEAD_MS) continue
            if (leftMs < MIN_LEFT_MS || deskHadItsTurn(block, facts)) {
                leftToDesk = leftToDesk || leftMs >= MIN_LEFT_MS
                current = settle(current, block)
                continue
            }
            if (!isIn(block, facts, input, nowMs)) {
                waitingToBeIn = true
                continue
            }

            val heldBy = buildSet {
                if (facts.silent) add(BlockEndHold.SERVER)
                if (input.locallySilent) add(BlockEndHold.LOCAL)
                if ((input.awayUntilMs ?: 0L) > nowMs) add(BlockEndHold.AWAY)
                if (!facts.deskIdle) add(BlockEndHold.DESK)
            }
            if (heldBy.isNotEmpty()) {
                val againMs = nowMs + RECHECK_MS
                return BlockEndStep(
                    current, cancel = cancel, recheckAtMs = againMs, wakeAtMs = againMs, leftToDesk = leftToDesk, heldBy = heldBy
                )
            }

            val posted = settle(current, block).copy(showingBlockId = block.plannerTaskId, showingEndMs = block.endMs)
            return BlockEndStep(
                posted,
                post = nudge(block, leftMs, facts.next),
                cancel = cancel,
                recheckAtMs = listOfNotNull(block.endMs, nextDue(posted, facts, input.blocks, nowMs)).min(),
                wakeAtMs = nextDue(posted, facts, input.blocks, nowMs),
                leftToDesk = leftToDesk
            )
        }

        val nextDueMs = nextDue(current, facts, input.blocks, nowMs)
        return BlockEndStep(
            current,
            cancel = cancel,
            recheckAtMs = listOfNotNull(
                nextDueMs,
                (nowMs + RECHECK_MS).takeIf { waitingToBeIn },
                current.showingEndMs.takeIf { current.showingBlockId != null }
            ).minOrNull(),
            wakeAtMs = nextDueMs,
            leftToDesk = leftToDesk
        )
    }

    /** **OK**, a swipe, or a note written: nothing is left to decide; the block was settled when it was posted. */
    fun answered(state: BlockEndState): BlockEndState = withdrawn(state)

    /**
     * The block a heads-up hands over to, for the ramp: the next block when it starts within [FOLLOWS_WITHIN_MS] of the end,
     * or `null`.
     */
    fun handsOverTo(nudge: BlockEndNudge): Long? {
        val next = nudge.next ?: return null
        return next.plannerTaskId.takeIf {
            nudge.after == BlockEndAfter.NEXT && it > 0 && next.startMs - nudge.block.endMs <= FOLLOWS_WITHIN_MS
        }
    }

    /**
     * The desk was in use when this block's warning came due (`end − lead`): its own heads-up spoke there, to someone at it
     * (decision 33-2). The desk's last active minute ends at or after that moment.
     */
    private fun deskHadItsTurn(block: NowBlock, facts: NowFacts): Boolean {
        val deskMs = facts.deskLastActiveMs ?: return false
        return deskMs >= block.endMs - LEAD_MS
    }

    /** Started, or a minute on plan inside it recently — at the desk or on this phone (decision 33-1). */
    private fun isIn(block: NowBlock, facts: NowFacts, input: BlockEndInput, nowMs: Long): Boolean {
        if (block.inProgress) return true

        val sinceMs = maxOf(block.startMs, nowMs - RECENT_MS)
        val deskMs = facts.deskLastActiveMs
        if (deskMs != null && deskMs > sinceMs && facts.deskWork?.onPlan == true) return true

        val activityId = block.activityId ?: return false
        return input.sittings.any { sitting ->
            input.ruleActivities[sitting.packageName] == activityId && sitting.endMs > sinceMs && sitting.startMs < nowMs
        }
    }

    private fun nudge(block: NowBlock, leftMs: Long, next: NowBlock?): BlockEndNudge = when {
        next == null -> BlockEndNudge(block, leftMs, BlockEndAfter.NOTHING)
        next.startMs < block.endMs -> BlockEndNudge(block, leftMs, BlockEndAfter.UNKNOWN)
        else -> BlockEndNudge(block, leftMs, BlockEndAfter.NEXT, next)
    }

    /** The next moment a warning comes due for a block listed now: its end less the lead, still ahead and not settled. */
    private fun nextDue(state: BlockEndState, facts: NowFacts, blocks: RampBlocks, nowMs: Long): Long? =
        (facts.current + listOfNotNull(facts.next))
            .filter { blocks.admits(it) && it.endMs - it.startMs >= MIN_BLOCK_MS && state.settled[it.plannerTaskId] != it.endMs }
            .map { it.endMs - LEAD_MS }
            .filter { it > nowMs }
            .minOrNull()

    private fun settle(state: BlockEndState, block: NowBlock): BlockEndState =
        state.copy(settled = state.settled + (block.plannerTaskId to block.endMs))

    private fun withdrawn(state: BlockEndState): BlockEndState = state.copy(showingBlockId = null, showingEndMs = 0L)

    private fun prune(state: BlockEndState, nowMs: Long): BlockEndState =
        state.copy(settled = state.settled.filterValues { endMs -> endMs + REMEMBER_MS >= nowMs })
}
