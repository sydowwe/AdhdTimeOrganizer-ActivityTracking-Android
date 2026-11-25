package com.timeorganizer.usagetracker.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DecisionsTest {

    @Test
    fun off_namesTheFirstReason_andNothingWhileOn() {
        assertEquals("off:switch", Decisions.off(switchOn = false, signedIn = false, canPost = false))
        assertEquals("off:signed-out", Decisions.off(switchOn = true, signedIn = false, canPost = false))
        assertEquals("off:no-channel", Decisions.off(switchOn = true, signedIn = true, canPost = false))
        assertNull(Decisions.off(switchOn = true, signedIn = true, canPost = true))
    }

    @Test
    fun held_listsEveryReason_inAFixedOrder() {
        assertEquals("held:call-or-dnd", Decisions.held(callOrDnd = true))
        assertEquals("held:server+car+away", Decisions.held(server = true, car = true, away = true))
        assertEquals("held:gap+desk+timer", Decisions.held(gap = true, desk = true, timer = true))
        assertEquals("held:other", Decisions.held())
        assertEquals("skipped:call-or-dnd+gap", Decisions.skipped(callOrDnd = true, gap = true))
    }

    @Test
    fun alarm_saysHowLate() {
        assertEquals("alarm:on-time", Decisions.alarm(-5_000L))
        assertEquals("alarm:on-time", Decisions.alarm(59_999L))
        assertEquals("alarm:late-90s", Decisions.alarm(90_000L))
        assertEquals("alarm:late-12m", Decisions.alarm(12 * 60_000L + 30_000L))
    }

    @Test
    fun everyCode_isOneTheRingKeeps() {
        val codes = listOf(
            Decisions.off(false, true, true)!!, Decisions.off(true, false, true)!!, Decisions.off(true, true, false)!!,
            Decisions.NO_ANSWER, Decisions.POSTED, Decisions.WITHDRAWN,
            Decisions.held(true, true, true, true, true, true, true), Decisions.skipped(true, true),
            Decisions.alarm(0L), Decisions.alarm(100_000L), Decisions.alarm(10_000_000L)
        )
        for (code in codes) assertEquals(code, code, DiagRing.clean(code))
    }
}
