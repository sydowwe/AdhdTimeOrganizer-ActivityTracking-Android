package com.timeorganizer.usagetracker.blockend

import com.timeorganizer.usagetracker.blockend.BlockEndPolicy.MINUTE_MS
import com.timeorganizer.usagetracker.drift.DriftSitting
import com.timeorganizer.usagetracker.now.DeskWork
import com.timeorganizer.usagetracker.now.NowBlock
import com.timeorganizer.usagetracker.now.NowFacts
import com.timeorganizer.usagetracker.ramp.RampBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's `BlockEndPolicyTests`, ported where they fit, and the phone's own: the desk hand-off, the phone's apps. */
class BlockEndPolicyTest {

    /** Thesis starts here and ends at [min] 90. */
    private val start = 1_000_000_000_000L

    private fun min(minutes: Int) = start + minutes * MINUTE_MS

    /** Thesis, 0–90 min, started. */
    private val thesis = NowBlock(7, "Thesis", min(0), min(90), inProgress = true, activityId = 12)
    private val email = NowBlock(8, "Email", min(90), min(120), inProgress = false, activityId = 15)

    /** When Thesis's warning comes due. */
    private val due = min(85)

    private fun facts(
        current: List<NowBlock> = listOf(thesis),
        next: NowBlock? = email,
        silent: Boolean = false,
        deskIdle: Boolean = true,
        deskLastActiveMs: Long? = null,
        deskWork: DeskWork? = null,
        timerRunning: Boolean? = false
    ) = NowFacts(silent, current, deskLastActiveMs, deskIdle = deskIdle, deskWork = deskWork, emptySet(), next, timerRunning)

    private fun decide(
        state: BlockEndState = BlockEndState.NONE,
        nowMs: Long = due,
        facts: NowFacts? = facts(),
        enabled: Boolean = true,
        blocks: RampBlocks = RampBlocks.NOT_OPTIONAL,
        sittings: List<DriftSitting> = emptyList(),
        ruleActivities: Map<String, Long> = emptyMap(),
        locallySilent: Boolean = false,
        awayUntilMs: Long? = null
    ) = BlockEndPolicy.decide(
        state,
        BlockEndInput(nowMs, enabled, blocks, facts, sittings, ruleActivities, locallySilent, awayUntilMs)
    )

    /** The heads-up for Thesis is on screen, the block settled for its end. */
    private val shownForThesis = BlockEndState(settled = mapOf(7L to min(90)), showingBlockId = 7, showingEndMs = min(90))

    // ---- when, and what it says ----------------------------------------------------

    @Test
    fun warnsFiveMinutesBeforeTheEnd_namingTheNextBlock() {
        val step = decide()

        assertEquals(BlockEndNudge(thesis, leftMs = 5 * MINUTE_MS, BlockEndAfter.NEXT, email), step.post)
        assertEquals(shownForThesis, step.state)
        assertEquals("the block's end takes it down", min(90), step.recheckAtMs)
        assertEquals("Email's warning is the next wake", min(115), step.wakeAtMs)
    }

    @Test
    fun beforeTheLead_nothingIsSaid_andTheWakeIsTheWarning() {
        val step = decide(nowMs = min(60))

        assertNull(step.post)
        assertEquals(due, step.wakeAtMs)
        assertEquals("the in-process look, for a phone in use when the alarm comes late", due, step.recheckAtMs)
    }

    @Test
    fun warnsOncePerBlock() {
        val step = decide(shownForThesis, nowMs = min(87))

        assertNull(step.post)
        assertEquals(shownForThesis, step.state)
    }

    @Test
    fun saysWhenNothingIsPlannedAfter() {
        val step = decide(facts = facts(next = null))

        assertEquals(BlockEndAfter.NOTHING, step.post?.after)
        assertNull(step.post?.next)
    }

    @Test
    fun aNextBlockOverlappingThisOne_isNotNamedAsWhatFollows() {
        val overlapping = email.copy(startMs = min(88))

        val step = decide(facts = facts(next = overlapping))

        assertEquals(BlockEndAfter.UNKNOWN, step.post?.after)
        assertNull(step.post?.next)
    }

    @Test
    fun gettingOnWithItLate_stillWarns_withWhatIsLeft() {
        // The alarm is inexact: it came two minutes late.
        val step = decide(nowMs = min(87))

        assertEquals(3 * MINUTE_MS, step.post?.leftMs)
    }

    @Test
    fun aTimerRunning_doesNotHoldIt() {
        // The block's own countdown rings only at the end.
        assertEquals(thesis, decide(facts = facts(timerRunning = true)).post?.block)
    }

    // ---- which blocks --------------------------------------------------------------

    @Test
    fun aBlockShorterThanTwentyMinutes_getsNone() {
        val nineteen = thesis.copy(startMs = min(71))
        val twenty = thesis.copy(startMs = min(70))

        assertNull(decide(facts = facts(current = listOf(nineteen))).post)
        assertEquals(twenty, decide(facts = facts(current = listOf(twenty))).post?.block)
    }

    @Test
    fun whichBlocks_followsItsOwnSetting() {
        val optional = thesis.copy(isOptional = true)
        val critical = thesis.copy(isCritical = true)

        assertNull(decide(facts = facts(current = listOf(optional))).post)
        assertEquals(optional, decide(facts = facts(current = listOf(optional)), blocks = RampBlocks.ALL).post?.block)
        assertNull(decide(facts = facts(current = listOf(thesis)), blocks = RampBlocks.CRITICAL).post)
        assertEquals(critical, decide(facts = facts(current = listOf(critical)), blocks = RampBlocks.CRITICAL).post?.block)
    }

    @Test
    fun anOptionalNext_isStillNamed() {
        // The filter is about which blocks are warned about, not what follows.
        val step = decide(facts = facts(next = email.copy(isOptional = true)))

        assertEquals(BlockEndAfter.NEXT, step.post?.after)
    }

    // ---- only a block the user is in ----------------------------------------------

    @Test
    fun aBlockNotStarted_getsNoWarning_andIsLookedAtAgain() {
        val step = decide(facts = facts(current = listOf(thesis.copy(inProgress = false))))

        assertNull(step.post)
        assertTrue("not settled: it may still turn out to be under way", step.state.settled.isEmpty())
        assertEquals(due + MINUTE_MS, step.recheckAtMs)
    }

    @Test
    fun aBlockWorkedOnAtTheDeskRecently_countsAsIn() {
        val notStarted = thesis.copy(inProgress = false)
        val step = decide(
            facts = facts(current = listOf(notStarted), deskLastActiveMs = min(80), deskWork = DeskWork("Thesis", onPlan = true))
        )

        assertEquals(notStarted, step.post?.block)
    }

    @Test
    fun aDeskMinuteOnPlanLongAgo_orOffPlan_doesNotCount() {
        val notStarted = thesis.copy(inProgress = false)

        val longAgo = decide(
            facts = facts(current = listOf(notStarted), deskLastActiveMs = min(70), deskWork = DeskWork("Thesis", onPlan = true))
        )
        val offPlan = decide(
            facts = facts(current = listOf(notStarted), deskLastActiveMs = min(80), deskWork = DeskWork("Email", onPlan = false))
        )

        assertNull(longAgo.post)
        assertNull(offPlan.post)
    }

    @Test
    fun anAppMappedToTheBlocksActivity_onThePhoneRecently_countsAsIn() {
        // The block lived on the phone (a reading app mapped to Thesis), never started: the phone's own on-plan minute.
        val notStarted = thesis.copy(inProgress = false)
        val reading = DriftSitting("com.reader", min(60), min(82), open = false)

        val step = decide(
            facts = facts(current = listOf(notStarted)),
            sittings = listOf(reading),
            ruleActivities = mapOf("com.reader" to 12L)
        )

        assertEquals(notStarted, step.post?.block)
    }

    @Test
    fun anAppMappedElsewhere_orUsedLongAgo_doesNotCount() {
        val notStarted = thesis.copy(inProgress = false)

        val elsewhere = decide(
            facts = facts(current = listOf(notStarted)),
            sittings = listOf(DriftSitting("com.mail", min(80), min(84), open = false)),
            ruleActivities = mapOf("com.mail" to 15L)
        )
        val longAgo = decide(
            facts = facts(current = listOf(notStarted)),
            sittings = listOf(DriftSitting("com.reader", min(40), min(70), open = false)),
            ruleActivities = mapOf("com.reader" to 12L)
        )

        assertNull(elsewhere.post)
        assertNull(longAgo.post)
    }

    // ---- who speaks: the desk hand-off (decision 33-2) ------------------------------

    @Test
    fun theDeskInUseWhenItCameDue_hadItsTurn_andThePhoneNeverSpeaks() {
        // At the desk through 85 (its newest active minute ended at 86): the desk's own heads-up spoke there.
        val atTheDesk = decide(nowMs = min(86), facts = facts(deskIdle = false, deskLastActiveMs = min(86)))

        assertNull(atTheDesk.post)
        assertTrue(atTheDesk.leftToDesk)
        assertEquals("settled, so leaving the desk afterwards doesn't bring a second warning", min(90), atTheDesk.state.settled[7])

        val leftAfterwards = decide(atTheDesk.state, nowMs = min(88), facts = facts(deskIdle = true, deskLastActiveMs = min(86)))
        assertNull(leftAfterwards.post)
    }

    @Test
    fun theDeskLeftBeforeItCameDue_holdsThePhoneUntilIdle_thenItSpeaks() {
        // Up from the desk at 84; the server calls it idle only 2–4 minutes later.
        val held = decide(facts = facts(deskIdle = false, deskLastActiveMs = min(84)))

        assertNull(held.post)
        assertEquals(setOf(BlockEndHold.DESK), held.heldBy)
        assertEquals(due + MINUTE_MS, held.recheckAtMs)
        assertEquals("held across a sleep too", due + MINUTE_MS, held.wakeAtMs)

        val idle = decide(held.state, nowMs = min(87), facts = facts(deskIdle = true, deskLastActiveMs = min(84)))
        assertEquals(3 * MINUTE_MS, idle.post?.leftMs)
    }

    @Test
    fun backAtTheDeskDuringTheHold_leavesItToTheDesk() {
        val held = decide(facts = facts(deskIdle = false, deskLastActiveMs = min(84)))

        val back = decide(held.state, nowMs = min(87), facts = facts(deskIdle = false, deskLastActiveMs = min(87)))

        assertNull(back.post)
        assertTrue(back.leftToDesk)
    }

    @Test
    fun aDeskIdleLongBefore_orNoDesktopTracker_letsThePhoneSpeak() {
        assertEquals(thesis, decide(facts = facts(deskLastActiveMs = min(30))).post?.block)
        assertEquals(thesis, decide(facts = facts(deskLastActiveMs = null)).post?.block)
    }

    // ---- held, never dropped --------------------------------------------------------

    @Test
    fun aQuietCondition_holdsIt_andItIsSaidOnceOver() {
        val server = decide(facts = facts(silent = true))
        val local = decide(locallySilent = true)
        val away = decide(awayUntilMs = min(100))

        assertEquals(setOf(BlockEndHold.SERVER), server.heldBy)
        assertEquals(setOf(BlockEndHold.LOCAL), local.heldBy)
        assertEquals(setOf(BlockEndHold.AWAY), away.heldBy)
        listOf(server, local, away).forEach { assertNull(it.post) }

        val over = decide(local.state, nowMs = min(86))
        assertEquals(4 * MINUTE_MS, over.post?.leftMs)
    }

    @Test
    fun heldPastTheLastMinute_itIsLetGo() {
        val held = decide(locallySilent = true)

        val late = decide(held.state, nowMs = min(89) + 30_000L)

        assertNull(late.post)
        assertEquals("a \"1 min\" warning is no warning", min(90), late.state.settled[7])
        assertFalse(late.leftToDesk)
    }

    @Test
    fun anExpiredAwayTimer_holdsNothing() {
        assertEquals(thesis, decide(awayUntilMs = min(80)).post?.block)
    }

    // ---- once per block end, and withdrawn when out of date -------------------------

    @Test
    fun aBlockExtended_withdrawsTheHeadsUp_andWarnsAgainBeforeItsNewEnd() {
        val extended = thesis.copy(endMs = min(120))

        val withdrawn = decide(shownForThesis, nowMs = min(87), facts = facts(current = listOf(extended), next = null))
        assertTrue(withdrawn.cancel)
        assertNull(withdrawn.state.showingBlockId)
        assertEquals("the new end's warning", min(115), withdrawn.wakeAtMs)

        val again = decide(withdrawn.state, nowMs = min(115), facts = facts(current = listOf(extended), next = null))
        assertEquals(extended, again.post?.block)
    }

    @Test
    fun aBlockExtendedBeforehand_isWarnedAboutAtItsNewEnd() {
        val extended = thesis.copy(endMs = min(120))

        assertNull(decide(facts = facts(current = listOf(extended))).post)
        assertEquals(extended, decide(nowMs = min(115), facts = facts(current = listOf(extended), next = null)).post?.block)
    }

    @Test
    fun aBlockCompletedOrCancelled_takesTheHeadsUpAway() {
        val step = decide(shownForThesis, nowMs = min(87), facts = facts(current = emptyList()))

        assertTrue(step.cancel)
        assertNull(step.state.showingBlockId)
        assertEquals("still settled", min(90), step.state.settled[7])
    }

    @Test
    fun aBlockCancelledBeforehand_getsNoWarning() {
        assertNull(decide(facts = facts(current = emptyList())).post)
    }

    @Test
    fun theHeadsUp_leavesWhenTheBlockEnds_evenWithoutAnAnswer() {
        val step = decide(shownForThesis, nowMs = min(90), facts = null)

        assertTrue(step.cancel)
        assertNull(step.state.showingBlockId)
    }

    @Test
    fun withoutAnAnswer_nothingNewIsSaid() {
        val step = decide(facts = null)

        assertNull(step.post)
        assertNull(step.wakeAtMs)
    }

    @Test
    fun ok_answersIt_andTheBlockStaysSettled() {
        val answered = BlockEndPolicy.answered(shownForThesis)

        assertNull(answered.showingBlockId)
        assertNull(decide(answered, nowMs = min(87)).post)
    }

    @Test
    fun off_saysNothing_andTakesTheHeadsUpAway() {
        val step = decide(shownForThesis, nowMs = min(87), enabled = false)

        assertNull(step.post)
        assertTrue(step.cancel)
        assertEquals(BlockEndState.NONE, step.state)
        assertNull(step.wakeAtMs)
    }

    @Test
    fun settledBlocks_areForgottenADayAfterTheirEnd() {
        val step = decide(shownForThesis, nowMs = min(90) + BlockEndPolicy.REMEMBER_MS + 1, facts = facts(current = emptyList(), next = null))

        assertTrue(step.state.settled.isEmpty())
    }

    // ---- the next block's ramp ------------------------------------------------------

    @Test
    fun handsOver_onlyToABlockFollowingWithinTenMinutes() {
        fun handOver(gapMinutes: Int) = BlockEndPolicy.handsOverTo(
            BlockEndNudge(thesis, 5 * MINUTE_MS, BlockEndAfter.NEXT, email.copy(startMs = min(90 + gapMinutes)))
        )

        assertEquals(8L, handOver(0))
        assertEquals(8L, handOver(10))
        assertNull(handOver(11))
        assertNull(BlockEndPolicy.handsOverTo(BlockEndNudge(thesis, 5 * MINUTE_MS, BlockEndAfter.NOTHING)))
        assertNull(BlockEndPolicy.handsOverTo(BlockEndNudge(thesis, 5 * MINUTE_MS, BlockEndAfter.UNKNOWN)))
    }
}
