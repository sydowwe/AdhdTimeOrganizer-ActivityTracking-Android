package com.timeorganizer.usagetracker.ramp

import com.timeorganizer.usagetracker.now.NowBlock
import com.timeorganizer.usagetracker.now.NowFacts

/** Which blocks get a ramp, by the importance the planner already gives them (decision 10-4). */
enum class RampBlocks {
    /** Every planned block. */
    ALL,

    /** All but the Optional ones — those the user already said they may skip. The default. */
    NOT_OPTIONAL,

    /** Critical, or a level the user ranked above it. */
    CRITICAL;

    fun admits(block: NowBlock): Boolean = admits(block.isOptional, block.isCritical)

    /** The same choice over the two flags alone: the focus mode keeps blocks without their names (prompt 30). */
    fun admits(isOptional: Boolean, isCritical: Boolean): Boolean = when (this) {
        ALL -> true
        NOT_OPTIONAL -> !isOptional
        CRITICAL -> isCritical
    }
}

/**
 * What the start ramp knows, saved across restarts, so a restart neither asks again about a block it already offered nor
 * forgets an "In 2 min". Ids and instants only, no names.
 */
data class StartRampState(
    /** The blocks the ramp is done with, by planner task id, each with its end for pruning. */
    val settled: Map<Long, Long> = emptyMap(),
    /** **In 2 min**: this block is asked about once more at [againAtMs]. */
    val againBlockId: Long? = null,
    val againAtMs: Long? = null,
    /** The ramp on screen: its block and end, so it can be withdrawn without an answer from the server. */
    val showingBlockId: Long? = null,
    val showingEndMs: Long = 0L,
    /** The ramp on screen still has its **In 2 min**: false on the repeat. */
    val showingCanDefer: Boolean = false,
    /**
     * Blocks the previous block's heads-up named as next (prompt 33, [StartRampPolicy.announce]), each with when: not asked
     * about at their start.
     */
    val announced: Map<Long, Long> = emptyMap()
) {
    companion object {
        val NONE = StartRampState()
    }
}

data class StartRampInput(
    val nowMs: Long,
    /** The switch, signed in, and something to post with. Off ends everything. */
    val enabled: Boolean,
    val blocks: RampBlocks,
    /** `/now`; `null` when the server couldn't be asked: nothing starts, the state waits. */
    val facts: NowFacts?,
    /** A call, Do Not Disturb or car mode: a due ramp waits. */
    val locallySilent: Boolean,
    /** Another nudge's gap or the loop check's "Phone away" timer: a due ramp waits until then. */
    val heldUntilMs: Long?
)

/**
 * "Thesis starts now" (or "started 20 min ago") — "1 h 30 min, until 11:30. Start the timer?"
 * @param lateByMs how long ago the block started; under a minute is "starts now".
 * @param canDefer false on the one repeat "In 2 min" asks for: it has no third chance.
 */
data class StartRampNudge(val block: NowBlock, val lateByMs: Long, val canDefer: Boolean)

data class StartRampStep(
    val state: StartRampState,
    val post: StartRampNudge? = null,
    /** The ramp on screen is out of date: its block started, ended or is gone, or the feature is off. */
    val cancel: Boolean = false,
    /** Look again then, in-process: a hold ends, a block starts, an "In 2 min" comes due, the shown block ends. */
    val recheckAtMs: Long? = null,
    /** Wake the phone then (an alarm): the next block to ask about starts, or an "In 2 min" comes due. */
    val wakeAtMs: Long? = null,
    /** Keep the watcher on until then, so the first pickup is seen: a ramp is due but held. */
    val watchUntilMs: Long? = null
)

/**
 * **Pure.** The start ramp: at a planned block's start, one notification — *"Thesis starts now · 1 h 30 min, until 11:30.
 * Start the timer?"* — with **Start now**, **In 2 min** and **Not this one**. The desktop tracker's `StartRampPolicy`,
 * for the phone: the server decides every part of the plan (the blocks, their importance, whether one is started, whether
 * a timer runs, whether the desk is in use); this only decides when to speak.
 *
 * - **When.** At a block's start (an alarm planned from `/now`'s `next`), or later, from the blocks covering now: "Thesis
 *   started 20 min ago". Late only while [MIN_LEFT_WHEN_LATE_MS] of the block is left; asking about a block nearly over
 *   only makes someone feel behind.
 * - **Which blocks** — [RampBlocks], from the planner's importance; All but Optional by default. Never a booked appointment
 *   ([NowBlock.isFixed]), whatever the choice: its own reminder is the only one.
 * - **Settled without a word** when the block is already under way (started in the planner — the web app's timer marks it
 *   — or from this ramp, or the desk's last minutes inside it were on plan, the desktop's own test), or too late.
 * - **Held, never dropped**: while the desk is in use (the desktop tracker's own ramp asks there, and asks nothing once the
 *   user has walked away, decision 10-7), while a countdown, pomodoro or stopwatch runs (stopping it is the moment to move on
 *   to the plan), the server's silence, a call, DND, car mode, the "Phone away" timer and another nudge in the last 10 minutes.
 *   Said once the hold is over, if still worth saying. Only the desk's hold runs without the watcher: someone can sit at their
 *   desk for hours, and a foreground service for all of that would be for a pickup that isn't coming. Its look-again and the
 *   sync hear the desk go idle.
 * - **Not nagging.** One ramp per block. **In 2 min** asks exactly once more, without that button, so it can't become a
 *   snooze loop; **Start now**, **Not this one** and a swipe settle the block — the block is settled the moment it is
 *   posted, so ignoring it settles it too. Withdrawn when the block is started, ends, or is gone from the plan.
 * - **After a block-end heads-up** (prompt 33, the desktop's `Announce`). A block the previous block's heads-up already
 *   named ("Next: Email at 11:30") is not offered at its start: the user was told a few minutes ago. The ramp waits
 *   [ANNOUNCED_WAIT_MS] into it and then follows its usual rules — settled without a word if the user moved on to it, the
 *   late form if they haven't.
 */
object StartRampPolicy {

    const val MINUTE_MS = 60_000L

    /** Up to this late, the ramp is about a start; after it, only while [MIN_LEFT_WHEN_LATE_MS] is left. */
    const val ON_TIME_MS = 3 * MINUTE_MS

    /** A block with less than this left, asked about late, is let go. */
    const val MIN_LEFT_WHEN_LATE_MS = 10 * MINUTE_MS

    /** **In 2 min**. */
    const val AGAIN_MS = 2 * MINUTE_MS

    /** A held ramp is looked at again this often. */
    const val RECHECK_MS = MINUTE_MS

    /** A settled block is remembered this long past its end: a block extended later keeps its id. */
    const val REMEMBER_MS = 24 * 60 * MINUTE_MS

    /** How far into a block a heads-up named the ramp waits before asking: as long as "starts now" lasts. */
    const val ANNOUNCED_WAIT_MS = ON_TIME_MS

    /**
     * The previous block's heads-up named [blockId] as next (`BlockEndPolicy.handsOverTo`): don't offer it at its start. A
     * block already settled or announced is left as it is.
     */
    fun announce(state: StartRampState, blockId: Long, nowMs: Long): StartRampState =
        if (blockId in state.settled || blockId in state.announced) state
        else state.copy(announced = state.announced + (blockId to nowMs))

    fun decide(state: StartRampState, input: StartRampInput): StartRampStep {
        val nowMs = input.nowMs
        if (!input.enabled) return StartRampStep(StartRampState.NONE, cancel = state.showingBlockId != null)

        var current = prune(state, nowMs)

        // No answer: nothing new can start. A ramp still up leaves once its block is over by the end last heard.
        val facts = input.facts ?: return if (current.showingBlockId != null && nowMs >= current.showingEndMs) {
            StartRampStep(withdrawn(current), cancel = true)
        } else {
            StartRampStep(current, recheckAtMs = current.showingEndMs.takeIf { current.showingBlockId != null })
        }

        val listed = (facts.current + listOfNotNull(facts.next)).distinctBy { it.plannerTaskId }

        // The ramp on screen goes once its block is started, over, or no longer an open block of today's.
        var cancel = false
        current.showingBlockId?.let { id ->
            val block = listed.firstOrNull { it.plannerTaskId == id }
            if (block == null || block.inProgress || nowMs >= block.endMs) {
                current = withdrawn(current)
                cancel = true
            } else {
                current = current.copy(showingEndMs = block.endMs)
            }
        }

        val started = listed.filter { it.startMs <= nowMs && nowMs < it.endMs }.sortedBy { it.startMs }
        for (block in started) {
            val id = block.plannerTaskId
            if (!asksAbout(block, input.blocks) || id in current.settled) continue

            val isAgain = current.againBlockId == id
            val againAtMs = current.againAtMs
            if (isAgain && againAtMs != null && nowMs < againAtMs) continue

            val lateByMs = nowMs - block.startMs
            // Named by the heads-up a few minutes ago: wait into the block; a start meanwhile settles it below.
            if (id in current.announced && lateByMs < ANNOUNCED_WAIT_MS && !block.inProgress) continue
            val tooLate = lateByMs > ON_TIME_MS && block.endMs - nowMs < MIN_LEFT_WHEN_LATE_MS
            if (block.inProgress || workedOnAtTheDesk(block, facts) || tooLate) {
                current = settle(current, block)
                continue
            }

            val heldOnThePhone = when {
                facts.silent || input.locallySilent || facts.timerRunning == true -> nowMs + RECHECK_MS
                else -> input.heldUntilMs?.takeIf { it > nowMs }
            }
            val heldUntilMs = heldOnThePhone ?: (nowMs + RECHECK_MS).takeIf { !facts.deskIdle }
            if (heldUntilMs != null) {
                return StartRampStep(
                    current,
                    cancel = cancel,
                    recheckAtMs = heldUntilMs,
                    wakeAtMs = wakeAt(current, facts, input.blocks, nowMs),
                    watchUntilMs = askableUntil(block).takeIf { heldOnThePhone != null }
                )
            }

            val posted = settle(current, block).copy(showingBlockId = id, showingEndMs = block.endMs, showingCanDefer = !isAgain)
            return StartRampStep(
                posted,
                post = StartRampNudge(block, lateByMs, canDefer = !isAgain),
                cancel = cancel,
                recheckAtMs = listOfNotNull(block.endMs, nextLook(posted, facts, nowMs)).min(),
                wakeAtMs = wakeAt(posted, facts, input.blocks, nowMs)
            )
        }

        return StartRampStep(
            current,
            cancel = cancel,
            recheckAtMs = listOfNotNull(
                nextLook(current, facts, nowMs),
                current.showingEndMs.takeIf { current.showingBlockId != null }
            ).minOrNull(),
            wakeAtMs = wakeAt(current, facts, input.blocks, nowMs)
        )
    }

    /** **Start now** and **Not this one**: the block is settled already; the ramp leaves. */
    fun answered(state: StartRampState): StartRampState = withdrawn(state)

    /** A swipe: the same — the block was settled when it was posted. */
    fun dismissed(state: StartRampState): StartRampState = withdrawn(state)

    /**
     * **In 2 min** for [blockId]: asked once more [AGAIN_MS] from [nowMs] — only for the ramp on screen with that button; a
     * press on anything else (the repeat, a ramp already withdrawn) only withdraws.
     */
    fun later(state: StartRampState, blockId: Long, nowMs: Long): StartRampState {
        val withdrawn = withdrawn(state)
        if (state.showingBlockId != blockId || !state.showingCanDefer) return withdrawn
        return withdrawn.copy(settled = state.settled - blockId, againBlockId = blockId, againAtMs = nowMs + AGAIN_MS)
    }

    private fun asksAbout(block: NowBlock, blocks: RampBlocks): Boolean = !block.isFixed && blocks.admits(block)

    /**
     * The desk's last minutes were on plan and its newest one ended inside [block]: it is under way, started or not, as the
     * desktop's ramp reads an on-plan minute. Minutes from before the block say nothing about it.
     */
    private fun workedOnAtTheDesk(block: NowBlock, facts: NowFacts): Boolean {
        val lastActiveMs = facts.deskLastActiveMs ?: return false
        return facts.deskWork?.onPlan == true && lastActiveMs > block.startMs
    }

    /** How long a held ramp is still worth saying: past this the late rule lets the block go. */
    fun askableUntil(block: NowBlock): Long =
        maxOf(block.startMs + ON_TIME_MS, block.endMs - MIN_LEFT_WHEN_LATE_MS).coerceAtMost(block.endMs)

    private fun settle(state: StartRampState, block: NowBlock): StartRampState {
        val again = state.againBlockId == block.plannerTaskId
        return state.copy(
            settled = state.settled + (block.plannerTaskId to block.endMs),
            againBlockId = if (again) null else state.againBlockId,
            againAtMs = if (again) null else state.againAtMs,
            announced = state.announced - block.plannerTaskId
        )
    }

    private fun withdrawn(state: StartRampState): StartRampState =
        state.copy(showingBlockId = null, showingEndMs = 0L, showingCanDefer = false)

    /**
     * Settled blocks a day past their end, an "In 2 min" whose block never came round again (it ended first), and an
     * announcement a day old whose block never came.
     */
    private fun prune(state: StartRampState, nowMs: Long): StartRampState {
        val staleAgain = state.againAtMs != null && state.againAtMs + REMEMBER_MS < nowMs
        return state.copy(
            settled = state.settled.filterValues { endMs -> endMs + REMEMBER_MS >= nowMs },
            againBlockId = if (staleAgain) null else state.againBlockId,
            againAtMs = if (staleAgain) null else state.againAtMs,
            announced = state.announced.filterValues { atMs -> atMs + REMEMBER_MS >= nowMs }
        )
    }

    /**
     * When the ramp may first speak about [block]: its start, or [ANNOUNCED_WAIT_MS] into it when the heads-up named it.
     */
    private fun firstAsk(state: StartRampState, block: NowBlock): Long =
        if (block.plannerTaskId in state.announced) block.startMs + ANNOUNCED_WAIT_MS else block.startMs

    /** The next moment something may come due without a word from anyone: a block's first ask, an "In 2 min". */
    private fun nextLook(state: StartRampState, facts: NowFacts, nowMs: Long): Long? = listOfNotNull(
        facts.next?.let { firstAsk(state, it) }?.takeIf { it > nowMs },
        state.againAtMs?.takeIf { it > nowMs },
        facts.current.filter { it.plannerTaskId in state.announced && it.plannerTaskId !in state.settled }
            .map { firstAsk(state, it) }.filter { it > nowMs }.minOrNull()
    ).minOrNull()

    /** The alarm: the next block's first ask when it is one to ask about, an announced block's wait ending, or an "In 2 min". */
    private fun wakeAt(state: StartRampState, facts: NowFacts, blocks: RampBlocks, nowMs: Long): Long? = listOfNotNull(
        facts.next?.takeIf { asksAbout(it, blocks) && it.plannerTaskId !in state.settled }
            ?.let { firstAsk(state, it) }?.takeIf { it > nowMs },
        facts.current.filter { asksAbout(it, blocks) && it.plannerTaskId in state.announced && it.plannerTaskId !in state.settled }
            .map { firstAsk(state, it) }.filter { it > nowMs }.minOrNull(),
        state.againAtMs?.takeIf { it > nowMs }
    ).minOrNull()
}
