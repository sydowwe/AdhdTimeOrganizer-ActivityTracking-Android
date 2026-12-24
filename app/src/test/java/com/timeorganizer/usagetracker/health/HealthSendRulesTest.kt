package com.timeorganizer.usagetracker.health

import com.timeorganizer.usagetracker.health.HealthSendOutcome.REFUSED
import com.timeorganizer.usagetracker.health.HealthSendOutcome.SENT
import com.timeorganizer.usagetracker.health.HealthSendOutcome.STOP
import com.timeorganizer.usagetracker.health.HealthSendOutcome.WAIT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What each answer does to a waiting dose or check-in. */
class HealthSendRulesTest {

    private fun problem(code: String) = """{"errorCode":"$code","errorMessage":"…"}"""

    @Test
    fun any2xx_removesTheRow() {
        for (status in listOf(200, 201, 204)) assertEquals("$status", SENT, HealthSendRules.classify(status))
    }

    @Test
    fun whatStopsEveryRow_endsThePass() {
        for (status in listOf(null, 401, 408, 429, 500, 502, 503)) assertEquals("$status", STOP, HealthSendRules.classify(status))
    }

    @Test
    fun aRefusalForGood_dropsTheRow() {
        assertEquals(REFUSED, HealthSendRules.classify(400))
        assertEquals(REFUSED, HealthSendRules.classify(404, problem("NotFound")))
        assertEquals(REFUSED, HealthSendRules.classify(422, problem("DoseTooOld")))
        assertEquals(REFUSED, HealthSendRules.classify(422))
        assertEquals(REFUSED, HealthSendRules.classify(422, "not json"))
    }

    @Test
    fun aClockAhead_waitsForItsTime() {
        assertEquals(WAIT, HealthSendRules.classify(422, problem("DoseInFuture")))
        assertEquals(WAIT, HealthSendRules.classify(422, problem("CheckInInFuture")))
    }

    @Test
    fun aConflict_andAServerFromBeforeTheRoutes_waitWithoutBlockingTheNext() {
        assertEquals(WAIT, HealthSendRules.classify(409, problem("Conflict")))
        assertEquals(WAIT, HealthSendRules.classify(404))
        assertEquals(WAIT, HealthSendRules.classify(404, ""))
        assertEquals("a proxy's page", WAIT, HealthSendRules.classify(404, "<html>404</html>"))
        assertEquals(WAIT, HealthSendRules.classify(403))
    }

    @Test
    fun aRowADayOld_isDropped_andSoIsOneFromAClockFarAhead() {
        val now = 1_800_000_000_000L

        assertFalse(HealthSendRules.tooOld(now, now))
        assertFalse(HealthSendRules.tooOld(now - HealthSendRules.MAX_AGE_MS + 1, now))
        assertTrue(HealthSendRules.tooOld(now - HealthSendRules.MAX_AGE_MS, now))
        assertFalse("ten minutes ahead waits", HealthSendRules.tooOld(now + 600_000, now))
        assertTrue(HealthSendRules.tooOld(now + 2 * HealthSendRules.MAX_AGE_MS, now))
    }
}
