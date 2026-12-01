package com.timeorganizer.usagetracker.charge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeLogTest {

    private val min = 60_000L
    private val t0 = 1_000_000_000L

    private fun at(minutes: Long) = t0 + minutes * min

    private fun ChargeState.see(minutes: Long, plugged: Boolean, seen: ChargeSeen = ChargeSeen.SAMPLE, paused: Boolean = false) =
        ChargeLog.observe(this, at(minutes), plugged, seen, paused)

    @Test
    fun theJob_startsAnExactCharge_atItsRun() {
        val step = ChargeState().see(0, plugged = true, seen = ChargeSeen.JOB)

        assertEquals(OpenCharge(at(0), exact = true, lastSeenMs = at(0), queued = false), step.state.open)
        assertEquals("start:job", step.code)
        assertFalse(step.rearm)
        assertTrue(ChargeLog.unsent(step.state).isEmpty())
    }

    @Test
    fun aSample_startsAChargeThatIsNotExact() {
        val step = ChargeState().see(0, plugged = true)

        assertFalse(step.state.open!!.exact)
        assertEquals("start:sample", step.code)
    }

    @Test
    fun aCharge_isQueuedOnce_whenALaterLookSeesItLastedTheMinimum() {
        var state = ChargeState().see(0, plugged = true, seen = ChargeSeen.JOB).state
        state = state.see(15, plugged = true).state
        assertTrue("15 min is a top-up so far", ChargeLog.unsent(state).isEmpty())

        val lasted = state.see(30, plugged = true)
        assertEquals("lasted", lasted.code)
        assertEquals(listOf(ChargeEntry(at(0))), ChargeLog.unsent(lasted.state))

        val again = lasted.state.see(45, plugged = true)
        assertNull(again.code)
        assertEquals("queued once", 1, again.state.entries.size)
    }

    @Test
    fun aLaterLook_neverMovesTheStart() {
        val sampled = ChargeState().see(0, plugged = true).state
        val jobLate = sampled.see(5, plugged = true, seen = ChargeSeen.JOB).state

        assertEquals(at(0), jobLate.open!!.startMs)
    }

    @Test
    fun aTopUp_unpluggedBeforeTheMinimum_neverLeavesThePhone_andTheJobIsArmedAgain() {
        val state = ChargeState().see(0, plugged = true, seen = ChargeSeen.JOB).state.see(20, plugged = true).state

        val off = state.see(29, plugged = false)

        assertNull(off.state.open)
        assertTrue(off.state.entries.isEmpty())
        assertTrue(off.rearm)
        assertEquals("end", off.code)
    }

    @Test
    fun offTheCharger_withNothingOpen_rearmsQuietly() {
        val step = ChargeState().see(0, plugged = false)

        assertTrue(step.rearm)
        assertNull(step.code)
        assertEquals(ChargeState(), step.state)
    }

    @Test
    fun aSilenceLongerThanTheGap_endsTheChargeAtItsLastLook_andStartsANewOne() {
        val first = ChargeState().see(0, plugged = true, seen = ChargeSeen.JOB).state.see(40, plugged = true).state

        val afterSilence = first.see(40 + 61, plugged = true)

        assertEquals(listOf(ChargeEntry(at(0))), ChargeLog.unsent(afterSilence.state))
        assertEquals(OpenCharge(at(101), exact = false, lastSeenMs = at(101), queued = false), afterSilence.state.open)
        assertEquals("gap+start:sample", afterSilence.code)
    }

    @Test
    fun aSilenceOfExactlyTheGap_isStillTheSameCharge() {
        val state = ChargeState().see(0, plugged = true).state

        assertEquals(at(0), state.see(60, plugged = true).state.open!!.startMs)
    }

    @Test
    fun whilePaused_noChargeStarts_butOneAlreadyGoingGoesOn() {
        val paused = ChargeState().see(0, plugged = true, paused = true)
        assertNull(paused.state.open)
        assertNull(paused.code)

        val going = ChargeState().see(0, plugged = true).state.see(30, plugged = true, paused = true)
        assertEquals(listOf(ChargeEntry(at(0))), ChargeLog.unsent(going.state))
    }

    @Test
    fun sentCharges_leaveTheUnsentList_andArePrunedAfterAWeek_unsentAfterAMonth() {
        val state = ChargeState(entries = listOf(ChargeEntry(at(0)), ChargeEntry(at(10))))
        val sent = ChargeLog.markSent(state, setOf(at(0)), at(20))
        assertEquals(listOf(ChargeEntry(at(10))), ChargeLog.unsent(sent))

        val day = 24 * 60L
        assertEquals(2, ChargeLog.prune(sent, at(7 * day - 1)).entries.size)
        assertEquals(listOf(ChargeEntry(at(10))), ChargeLog.prune(sent, at(7 * day)).entries)
        assertTrue(ChargeLog.prune(sent, at(30 * day + 10)).entries.isEmpty())
    }

    @Test
    fun unsent_isOldestFirst() {
        val state = ChargeState(entries = listOf(ChargeEntry(at(50)), ChargeEntry(at(5))))

        assertEquals(listOf(at(5), at(50)), ChargeLog.unsent(state).map { it.startMs })
    }
}
