package com.timeorganizer.usagetracker.nudge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class NudgeOutcomeTest {

    private val minute = NudgeOutcome.MINUTE_MS
    private val post = 1_000 * minute
    private val window = NudgeOutcome.windowMs(NudgeKind.DRIFT)
    private val gap = NudgeOutcome.gapMs(NudgeKind.DRIFT)

    private fun at(minutes: Double) = post + (minutes * minute).toLong()
    private fun sitting(from: Double, to: Double) = InFront(at(from), at(to))
    private fun left(inFront: List<InFront>, readUntil: Double) = NudgeOutcome.left(inFront, post, window, gap, at(readUntil))

    @Test
    fun driftAndChime_useTheirOwnWindowsAndGaps() {
        assertEquals(2 * minute, window)
        assertEquals(minute, gap)
        assertEquals(2 * minute, NudgeOutcome.windowMs(NudgeKind.CHIME))
        assertEquals(3 * minute, NudgeOutcome.gapMs(NudgeKind.CHIME))
    }

    @Test
    fun inFrontAtThePost_thenOutLongerThanTheGap_isLeft() {
        assertEquals(NudgeResult.LEFT, left(listOf(sitting(-20.0, 0.5)), readUntil = 4.0))
    }

    @Test
    fun aGapNoLongerThanTheGap_isStayed() {
        assertEquals(NudgeResult.STAYED, left(listOf(sitting(-20.0, 1.0), sitting(1.5, 10.0)), readUntil = 4.0))
        // Exactly the gap is not longer than it.
        assertEquals(NudgeResult.STAYED, left(listOf(sitting(-20.0, 1.0), sitting(2.0, 10.0)), readUntil = 4.0))
    }

    @Test
    fun aGapBetweenTwoSittings_longerThanTheGap_isLeft() {
        assertEquals(NudgeResult.LEFT, left(listOf(sitting(-20.0, 0.5), sitting(2.0, 10.0)), readUntil = 4.0))
    }

    @Test
    fun aGapStartingAfterTheWindow_isStayed() {
        assertEquals(NudgeResult.STAYED, left(listOf(sitting(-20.0, 2.5)), readUntil = 4.0))
    }

    @Test
    fun theTrailingGap_isLeftOnlyOnceItIsLongerThanTheGap() {
        // Out from 1.5 min: at 2.4 min the gap is 0.9 min and could still close; at 2.6 min it has proved itself.
        assertNull(left(listOf(sitting(-20.0, 1.5)), readUntil = 2.4))
        assertEquals(NudgeResult.LEFT, left(listOf(sitting(-20.0, 1.5)), readUntil = 2.6))
    }

    @Test
    fun beforeItCanBeDecided_isNull() {
        // In front the whole time, read only to 2.5 min: a gap starting at 2 min could still prove itself until 3.
        assertNull(left(listOf(sitting(-20.0, 10.0)), readUntil = 2.5))
        assertEquals(NudgeResult.STAYED, left(listOf(sitting(-20.0, 10.0)), readUntil = 3.5))
    }

    @Test
    fun theSameWindowReadWhole_orInPieces_orOverlapping_settlesTheSame() {
        val whole = listOf(sitting(-20.0, 1.0), sitting(1.5, 10.0))
        val pieces = listOf(sitting(1.5, 3.0), sitting(-20.0, 0.2), sitting(3.0, 10.0), sitting(0.2, 1.0))
        val overlapping = listOf(sitting(-20.0, 0.8), sitting(0.5, 1.0), sitting(1.5, 6.0), sitting(4.0, 10.0))

        for (readUntil in listOf(2.5, 4.0, 10.0)) {
            val expected = left(whole, readUntil)
            assertEquals(expected, left(pieces, readUntil))
            assertEquals(expected, left(overlapping, readUntil))
            assertEquals("read twice", expected, left(whole, readUntil))
        }
    }

    @Test
    fun minutesIn_countsAnOverlapOnce_andRoundsHalfUp() {
        val overlap = listOf(InFront(post, post + 10 * minute), InFront(post + 5 * minute, post + 15 * minute))
        assertEquals(15, NudgeOutcome.minutesIn(overlap, post, post + 60 * minute))
        // Clipped to the nudge: what was before it doesn't count.
        assertEquals(5, NudgeOutcome.minutesIn(listOf(InFront(post - 30 * minute, post + 5 * minute)), post, post + 60 * minute))
        assertEquals(2, NudgeOutcome.minutesIn(listOf(InFront(post, post + 90_000)), post, post + 60 * minute))
        assertEquals(1, NudgeOutcome.minutesIn(listOf(InFront(post, post + 89_999)), post, post + 60 * minute))
        assertEquals(0, NudgeOutcome.minutesIn(emptyList(), post, post + 60 * minute))
    }

    @Test
    fun unlocksAfter_countsTheHalfHourAfterThePost_notThePostItself() {
        val window = NudgeOutcome.LOOP_WINDOW_MS
        val unlocks = listOf(post - 1, post, post + 1, post + window, post + window + 1)
        assertEquals(2, NudgeOutcome.unlocksAfter(unlocks, post))
    }

    @Test
    fun theRamp_startedWins_thenSkipped_neitherOnlyAtTheBlocksEnd() {
        val end = post + 30 * minute
        assertEquals(NudgeResult.STARTED, NudgeOutcome.ramp(NudgeAnswer.START_NOW, false, end, post))
        assertEquals(NudgeResult.STARTED, NudgeOutcome.ramp(NudgeAnswer.NOT_THIS_ONE, true, end, post))
        assertEquals(NudgeResult.STARTED, NudgeOutcome.ramp(null, true, end, post))
        assertEquals(NudgeResult.SKIPPED, NudgeOutcome.ramp(NudgeAnswer.NOT_THIS_ONE, false, end, post))
        assertNull(NudgeOutcome.ramp(NudgeAnswer.IN_TWO_MIN, false, end, end - 1))
        assertEquals(NudgeResult.NEITHER, NudgeOutcome.ramp(NudgeAnswer.IN_TWO_MIN, false, end, end))
        assertEquals(NudgeResult.NEITHER, NudgeOutcome.ramp(null, false, end, end + minute))
    }

    @Test
    fun settlesAt_eachKindsOwnMoment() {
        val zone = ZoneId.of("Europe/Bratislava")
        assertEquals(post + 3 * minute, NudgeOutcome.settlesAtMs(NudgeKind.DRIFT, post, null, zone))
        assertEquals(post + 5 * minute, NudgeOutcome.settlesAtMs(NudgeKind.CHIME, post, null, zone))
        assertEquals(post + 30 * minute, NudgeOutcome.settlesAtMs(NudgeKind.LOOP, post, null, zone))
        assertEquals(post + 20 * minute, NudgeOutcome.settlesAtMs(NudgeKind.RAMP, post, post + 20 * minute, zone))
        assertEquals("a block already over", post, NudgeOutcome.settlesAtMs(NudgeKind.RAMP, post, post - minute, zone))
        assertEquals(post, NudgeOutcome.settlesAtMs(NudgeKind.BREAK, post, null, zone))
        assertEquals(post, NudgeOutcome.settlesAtMs(NudgeKind.BLOCK_END, post, post + 5 * minute, zone))
    }

    @Test
    fun aLimit_settlesAtLocalMidnight() {
        val zone = ZoneId.of("Europe/Bratislava")
        // 21:10 summer time is 19:10Z; that day ends at 22:00Z.
        val posted = Instant.parse("2026-10-22T19:10:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-10-22T22:00:00Z").toEpochMilli(), NudgeOutcome.settlesAtMs(NudgeKind.LIMIT, posted, null, zone))
        // The night the clocks go back: that day is 25 hours long and ends at 23:00Z.
        val onTheChange = Instant.parse("2026-10-25T10:00:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-10-25T23:00:00Z").toEpochMilli(), NudgeOutcome.dayEndMs(onTheChange, zone))
    }

    @Test
    fun takenDown_atOrAfterItsBlocksEnd_expired_elseWithdrawn() {
        val end = post + 10 * minute
        assertEquals(NudgeAnswer.WITHDRAWN, NudgeOutcome.takenDown(NudgeKind.RAMP, end, end - 1))
        assertEquals(NudgeAnswer.EXPIRED, NudgeOutcome.takenDown(NudgeKind.RAMP, end, end))
        assertEquals(NudgeAnswer.EXPIRED, NudgeOutcome.takenDown(NudgeKind.BLOCK_END, end, end + minute))
        assertEquals(NudgeAnswer.WITHDRAWN, NudgeOutcome.takenDown(NudgeKind.BLOCK_END, end, end - minute))
        // Drift has no block end of its own: always withdrawn.
        assertEquals(NudgeAnswer.WITHDRAWN, NudgeOutcome.takenDown(NudgeKind.DRIFT, end, end + minute))
    }
}
