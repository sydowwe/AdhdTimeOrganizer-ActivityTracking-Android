package com.timeorganizer.usagetracker.focus

import com.timeorganizer.usagetracker.now.NowBlock
import com.timeorganizer.usagetracker.now.NowFacts
import com.timeorganizer.usagetracker.ramp.RampBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The focus mode's decisions (prompt 30): on with the plan, off at the end, the user's turn-off, the filter, offline. */
class FocusModePolicyTest {

    private val start = 1_000_000_000_000L
    private val minuteMs = 60_000L

    private fun min(minutes: Int) = start + minutes * minuteMs

    /** Thesis 0–90, Email 90–120 (Optional), Report 150–210 (Critical). */
    private val thesis = FocusBlock(7, min(0), min(90))
    private val email = FocusBlock(8, min(90), min(120), isOptional = true)
    private val report = FocusBlock(9, min(150), min(210), isCritical = true)

    private fun input(
        nowMs: Long,
        heard: List<FocusBlock>? = listOf(thesis, email),
        readsOn: Boolean? = false,
        blocks: RampBlocks = RampBlocks.NOT_OPTIONAL,
        switchOn: Boolean = true,
        signedIn: Boolean = true,
        access: Boolean = true,
        ruleEnabled: Boolean = true
    ) = FocusInput(nowMs, switchOn, signedIn, access, ruleEnabled, blocks, heard, readsOn)

    private fun on(block: FocusBlock, kept: List<FocusBlock> = listOf(thesis, email)) =
        FocusState(onForBlockId = block.plannerTaskId, onUntilMs = block.endMs, kept = kept)

    // --- With the plan ---

    @Test
    fun turnsOn_atABlocksStart_whetherOrNotItWasStarted() {
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(0)))

        assertEquals(FocusAction.TURN_ON, step.action)
        assertEquals(7L, step.state.onForBlockId)
        assertEquals(min(90), step.state.onUntilMs)
        assertEquals("the next look is the block's end", min(90), step.wakeAtMs)
        assertNull(step.off)
    }

    @Test
    fun aLateLook_findsTheBlockRunning_andTurnsItOn() {
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(40)))

        assertEquals(FocusAction.TURN_ON, step.action)
        assertEquals(7L, step.state.onForBlockId)
    }

    @Test
    fun beforeTheBlock_staysOff_andWakesAtItsStart() {
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(-10)))

        assertEquals(FocusAction.NONE, step.action)
        assertNull(step.state.onForBlockId)
        assertEquals(min(0), step.wakeAtMs)
    }

    @Test
    fun onAlready_setsNothingAgain() {
        val step = FocusModePolicy.decide(on(thesis), input(min(30), readsOn = true))

        assertEquals(FocusAction.NONE, step.action)
        assertEquals(7L, step.state.onForBlockId)
    }

    @Test
    fun onAlready_belowAndroid15_whereTheModeCantBeRead_setsNothingAgain() {
        val step = FocusModePolicy.decide(on(thesis), input(min(30), readsOn = null))

        assertEquals(FocusAction.NONE, step.action)
        assertFalse(step.endedByUser)
    }

    @Test
    fun turnsOff_atTheEnd() {
        val step = FocusModePolicy.decide(on(thesis), input(min(90), readsOn = true))

        assertEquals(FocusAction.TURN_OFF, step.action)
        assertNull(step.state.onForBlockId)
        assertFalse("its end is not the user's turn-off", step.endedByUser)
    }

    @Test
    fun turnsOff_whenTheBlockLeavesThePlan_completedOrSkipped() {
        // /now lists only open blocks: a completed or cancelled block is simply gone.
        val step = FocusModePolicy.decide(on(thesis), input(min(30), heard = listOf(email), readsOn = true))

        assertEquals(FocusAction.TURN_OFF, step.action)
        assertNull(step.state.onForBlockId)
        assertEquals("Email is Optional, so nothing to wake for", null, step.wakeAtMs)
    }

    @Test
    fun aBlockExtendedInThePlanner_keepsTheModeOnToItsNewEnd() {
        val extended = thesis.copy(endMs = min(120))
        val step = FocusModePolicy.decide(on(thesis), input(min(95), heard = listOf(extended), readsOn = true))

        assertEquals(FocusAction.NONE, step.action)
        assertEquals(7L, step.state.onForBlockId)
        assertEquals(min(120), step.state.onUntilMs)
        assertEquals(min(120), step.wakeAtMs)
    }

    @Test
    fun overlappingBlocks_theOneEndingLastDecides() {
        val long = FocusBlock(10, min(-30), min(150))
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(10), heard = listOf(thesis, long)))

        assertEquals(10L, step.state.onForBlockId)
        assertEquals(min(150), step.wakeAtMs)
    }

    @Test
    fun fromOneBlockStraightIntoTheNext_turnsOnForTheNext() {
        val next = FocusBlock(11, min(90), min(150))
        val step = FocusModePolicy.decide(on(thesis), input(min(90), heard = listOf(next), readsOn = true))

        assertEquals(FocusAction.TURN_ON, step.action)
        assertEquals(11L, step.state.onForBlockId)
    }

    // --- Which blocks ---

    @Test
    fun allButOptional_leavesAnOptionalBlockAlone() {
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(100)))

        assertEquals(FocusAction.NONE, step.action)
        assertNull(step.state.onForBlockId)
    }

    @Test
    fun everyBlock_takesTheOptionalOneToo() {
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(100), blocks = RampBlocks.ALL))

        assertEquals(FocusAction.TURN_ON, step.action)
        assertEquals(8L, step.state.onForBlockId)
    }

    @Test
    fun criticalOnly_waitsForTheCriticalBlock() {
        val heard = listOf(thesis, report)
        val during = FocusModePolicy.decide(FocusState.NONE, input(min(10), heard = heard, blocks = RampBlocks.CRITICAL))
        assertEquals(FocusAction.NONE, during.action)
        assertEquals(min(150), during.wakeAtMs)

        val critical = FocusModePolicy.decide(FocusState.NONE, input(min(150), heard = heard, blocks = RampBlocks.CRITICAL))
        assertEquals(9L, critical.state.onForBlockId)
    }

    // --- The user ends it for one block ---

    @Test
    fun turnedOffByTheUserMidBlock_staysOffForThatBlock() {
        val step = FocusModePolicy.decide(on(thesis), input(min(30), readsOn = false))

        assertTrue(step.endedByUser)
        assertEquals(FocusAction.NONE, step.action)
        assertNull(step.state.onForBlockId)
        assertEquals(min(90), step.state.ended[7L])

        val later = FocusModePolicy.decide(step.state, input(min(60), readsOn = false))
        assertEquals("not turned back on later in the block", FocusAction.NONE, later.action)
        assertFalse(later.endedByUser)
    }

    @Test
    fun turnedOffByTheUser_theNextBlockStillGetsIt() {
        val ended = FocusModePolicy.decide(on(thesis), input(min(30), readsOn = false)).state
        val next = FocusBlock(11, min(90), min(150))

        val step = FocusModePolicy.decide(ended, input(min(90), heard = listOf(thesis, next), readsOn = false))

        assertEquals(FocusAction.TURN_ON, step.action)
        assertEquals(11L, step.state.onForBlockId)
    }

    @Test
    fun endThisBlock_fromTheCard_turnsItOff() {
        val state = FocusModePolicy.end(on(thesis), 7L, min(30))
        val step = FocusModePolicy.decide(state, input(min(30), readsOn = true))

        assertEquals(FocusAction.TURN_OFF, step.action)
        assertNull(step.state.onForBlockId)
        assertFalse("the app turned it off, not the user from the tile", step.endedByUser)
    }

    @Test
    fun theRampsNotThisOne_beforeTheBlock_keepsItOffForThatBlock() {
        val kept = FocusModePolicy.decide(FocusState.NONE, input(min(-5))).state
        val skipped = FocusModePolicy.end(kept, 7L, min(-5))
        assertEquals("the kept end is used", min(90), skipped.ended[7L])

        val step = FocusModePolicy.decide(skipped, input(min(0)))
        assertEquals(FocusAction.NONE, step.action)
    }

    @Test
    fun endedBlocks_areForgottenADayAfterTheirEnd() {
        val state = FocusState(ended = mapOf(7L to min(90)))
        val step = FocusModePolicy.decide(state, input(min(90) + FocusModePolicy.KEEP_ENDED_MS, heard = emptyList()))

        assertTrue(step.state.ended.isEmpty())
    }

    // --- Offline ---

    @Test
    fun withoutAnAnswer_theKeptBlocksStandIn() {
        val kept = FocusModePolicy.decide(FocusState.NONE, input(min(-10))).state

        val atStart = FocusModePolicy.decide(kept, input(min(0), heard = null))
        assertEquals(FocusAction.TURN_ON, atStart.action)

        val atEnd = FocusModePolicy.decide(atStart.state, input(min(90), heard = null, readsOn = true))
        assertEquals(FocusAction.TURN_OFF, atEnd.action)
    }

    @Test
    fun fromFacts_takesTheCurrentBlocksAndTheNext_once() {
        val nowThesis = NowBlock(7, "Thesis", min(0), min(90), inProgress = false, isCritical = true)
        val nowEmail = NowBlock(8, "Email", min(90), min(120), inProgress = false, isOptional = true)
        val facts = NowFacts(false, listOf(nowThesis), null, deskIdle = true, deskWork = null, emptySet(), nowEmail, null)

        assertEquals(
            listOf(FocusBlock(7, min(0), min(90), isCritical = true), FocusBlock(8, min(90), min(120), isOptional = true)),
            FocusBlock.fromFacts(facts)
        )
    }

    // --- Off, and why ---

    @Test
    fun switchedOff_turnsTheModeOff_andTakesItOutOfAndroidsSettings() {
        val step = FocusModePolicy.decide(on(thesis), input(min(30), switchOn = false, readsOn = true))

        assertEquals(FocusAction.TURN_OFF, step.action)
        assertTrue(step.removeRule)
        assertEquals(FocusOff.SWITCH, step.off)
        assertNull(step.wakeAtMs)
    }

    @Test
    fun signedOut_turnsTheModeOff_andRemovesIt() {
        val step = FocusModePolicy.decide(on(thesis), input(min(30), signedIn = false, readsOn = true))

        assertEquals(FocusAction.TURN_OFF, step.action)
        assertTrue(step.removeRule)
        assertEquals(FocusOff.SIGNED_OUT, step.off)
    }

    @Test
    fun accessWithdrawn_saysSo_andTouchesNothing() {
        // Android takes an app's modes away with its access: there is nothing left to turn off.
        val step = FocusModePolicy.decide(on(thesis), input(min(30), access = false, readsOn = null))

        assertEquals(FocusOff.NO_ACCESS, step.off)
        assertEquals(FocusAction.NONE, step.action)
        assertFalse(step.removeRule)
        assertNull(step.state.onForBlockId)
    }

    @Test
    fun turnedOffInAndroidsSettings_saysSo_andKeepsTheMode() {
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(30), ruleEnabled = false))

        assertEquals(FocusOff.RULE_DISABLED, step.off)
        assertEquals(FocusAction.NONE, step.action)
        assertFalse("the user's choice there stands; the mode isn't deleted", step.removeRule)
    }

    // --- Not talking to itself (1.9.0) ---

    @Test
    fun noEffectsReadBack_isNotGrey_andNeedsNoUpdate() {
        assertFalse("1.9.0 rewrote the mode on every look here", FocusRules.needsGreyUpdate(current = null, wanted = false))
        assertFalse(FocusRules.needsGreyUpdate(current = false, wanted = false))
        assertFalse(FocusRules.needsGreyUpdate(current = true, wanted = true))
    }

    @Test
    fun aChangedGreySetting_needsAnUpdate() {
        assertTrue(FocusRules.needsGreyUpdate(current = null, wanted = true))
        assertTrue(FocusRules.needsGreyUpdate(current = false, wanted = true))
        assertTrue(FocusRules.needsGreyUpdate(current = true, wanted = false))
    }

    @Test
    fun aBroadcastRightAfterTheAppsOwnChange_isItsEcho() {
        val wrote = min(10)
        assertTrue(FocusRules.isEcho(wrote, wrote))
        assertTrue(FocusRules.isEcho(wrote + FocusRules.ECHO_MS - 1, wrote))
        assertFalse("later, it is the user's", FocusRules.isEcho(wrote + FocusRules.ECHO_MS, wrote))
        assertFalse("nothing written in this process yet", FocusRules.isEcho(wrote, 0L))
    }

    @Test
    fun theModeReadingOnWithNoBlock_isTurnedOff() {
        val step = FocusModePolicy.decide(FocusState.NONE, input(min(130), readsOn = true))

        assertEquals(FocusAction.TURN_OFF, step.action)
    }
}
