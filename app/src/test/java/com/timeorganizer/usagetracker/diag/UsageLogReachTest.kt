package com.timeorganizer.usagetracker.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageLogReachTest {

    private val day = 24 * 60 * 60_000L
    private val now = 100 * day + 12_345L

    @Test
    fun theWindows_coverTheLastSixtyDays_oldestFirst_withoutAGap() {
        val windows = UsageLogReach.windows(now)
        assertEquals(UsageLogReach.PROBE_DAYS, windows.size)
        assertEquals(now - 60 * day, windows.first().first)
        assertEquals(now, windows.last().second)
        windows.zipWithNext().forEach { (a, b) -> assertEquals(a.second, b.first) }
    }

    @Test
    fun theFirstWindowWithAnEvent_answers_andNothingNewerIsRead() {
        val logStartsAt = now - 10 * day + 3_600_000L
        val asked = mutableListOf<Long>()
        val oldest = UsageLogReach.oldest(UsageLogReach.windows(now)) { from, to ->
            asked += from
            if (to > logStartsAt) maxOf(from, logStartsAt) else null
        }
        assertEquals(logStartsAt, oldest)
        assertEquals(now - 10 * day, asked.last())
        assertEquals(51, asked.size)
    }

    @Test
    fun anEmptyLog_isNull() {
        assertNull(UsageLogReach.oldest(UsageLogReach.windows(now)) { _, _ -> null })
    }
}
