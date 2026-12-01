package com.timeorganizer.usagetracker.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The grey screen through Android's color correction (decision 30-7): grey for a block, the user's values back after. */
class GreyRulesTest {

    private val untouched = GreyNow(enabledRaw = "0", modeRaw = null)
    private val never = GreyNow(enabledRaw = null, modeRaw = null)
    private val grey = GreyNow(enabledRaw = "1", modeRaw = GreyRules.MODE_GRAYSCALE)

    /** A color-blindness filter the user relies on (deuteranomaly). */
    private val deuter = GreyNow(enabledRaw = "1", modeRaw = "12")

    @Test
    fun aBlockStarts_theScreenGoesGrey_andTheUsersValuesAreKept() {
        val step = GreyRules.decide(GreyState.NONE, untouched, wantForBlock = 7)

        assertEquals(GreyWrite.Grey, step.write)
        assertEquals(7L, step.state.appliedForBlock)
        assertEquals("0", step.state.previousEnabled)
        assertNull(step.state.previousMode)
    }

    @Test
    fun theBlockEnds_theUsersValuesComeBack_exactly() {
        val on = GreyRules.decide(GreyState.NONE, never, wantForBlock = 7).state

        val step = GreyRules.decide(on, grey, wantForBlock = null)

        assertEquals(GreyWrite.Restore(enabledRaw = null, modeRaw = null), step.write)
        assertNull(step.state.appliedForBlock)
    }

    @Test
    fun duringTheBlock_nothingIsWrittenAgain() {
        val on = GreyRules.decide(GreyState.NONE, untouched, wantForBlock = 7).state

        assertNull(GreyRules.decide(on, grey, wantForBlock = 7).write)
    }

    @Test
    fun theUsersOwnColorCorrection_isLeftAlone_andNeverPutBack() {
        for (theirs in listOf(grey, deuter)) {
            val step = GreyRules.decide(GreyState.NONE, theirs, wantForBlock = 7)
            assertNull(step.write)
            assertNull("not claimed, so nothing is restored over it later", step.state.appliedForBlock)
        }
    }

    @Test
    fun greyTurnedOffByHand_staysOffForThatBlock_andNothingIsRestoredOverIt() {
        val on = GreyRules.decide(GreyState.NONE, untouched, wantForBlock = 7).state

        val turnedOff = GreyRules.decide(on, untouched, wantForBlock = 7)
        assertNull(turnedOff.write)
        assertEquals(7L, turnedOff.state.userOffForBlock)

        assertNull("not again in that block", GreyRules.decide(turnedOff.state, untouched, wantForBlock = 7).write)
        assertNull("its end restores nothing", GreyRules.decide(turnedOff.state, untouched, wantForBlock = null).write)
        assertEquals("the next block is grey again", GreyWrite.Grey, GreyRules.decide(turnedOff.state, untouched, wantForBlock = 8).write)
    }

    @Test
    fun straightIntoTheNextBlock_staysGrey_withTheSameValuesToPutBack() {
        val on = GreyRules.decide(GreyState.NONE, untouched, wantForBlock = 7).state

        val next = GreyRules.decide(on, grey, wantForBlock = 8)
        assertNull(next.write)
        assertEquals(8L, next.state.appliedForBlock)
        assertEquals("0", next.state.previousEnabled)
    }

    @Test
    fun nothingWanted_nothingApplied_nothingWritten() {
        assertNull(GreyRules.decide(GreyState.NONE, untouched, wantForBlock = null).write)
    }
}
