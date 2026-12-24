package com.timeorganizer.usagetracker.health

import com.timeorganizer.usagetracker.usagestats.EventKind
import com.timeorganizer.usagetracker.usagestats.UsageEventRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** When the energy question comes: the first unlock after the wake-up, once a Health day, and not in the evening. */
class MorningQuestionTest {

    private val zone = ZoneId.of("Europe/Bratislava")

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(2027, 1, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun unlock(ms: Long) = UsageEventRecord(EventKind.UNLOCKED, "android", "", ms)
    private fun opened(ms: Long, packageName: String) = UsageEventRecord(EventKind.RESUMED, packageName, "Main", ms)

    private val asking = KeptHealth("2027-01-10", emptyList(), askEnergy = true, firstUnlockCheckIn = true)

    // ---- the morning --------------------------------------------------------------------------------------------

    @Test
    fun theWakeUpHeardTheEveningBefore_isTheMorning_evenOnceTomorrowsIsHeard() {
        var kept = MorningQuestion.keepWakeUps(emptyList(), at(10, 7), at(9, 21), zone)
        assertEquals(at(10, 7), MorningQuestion.morningMs(kept, at(10, 6), zone))

        kept = MorningQuestion.keepWakeUps(kept, at(11, 9), at(10, 7, 15), zone)
        assertEquals(at(10, 7), MorningQuestion.morningMs(kept, at(10, 7, 15), zone))
        assertEquals(at(11, 9), MorningQuestion.morningMs(kept, at(11, 9), zone))
    }

    @Test
    fun aMovedWakeUp_replacesTheOneKept_andAnOldOneGoes() {
        val moved = MorningQuestion.keepWakeUps(listOf(at(9, 7), at(10, 7)), at(10, 8, 30), at(10, 5), zone)

        assertEquals(listOf(at(10, 8, 30)), moved)
        assertEquals(moved, MorningQuestion.keepWakeUps(moved, null, at(10, 5), zone))
    }

    @Test
    fun withoutAWakeUp_theMorningStartsAtFour() =
        assertEquals(at(10, 4), MorningQuestion.morningMs(emptyList(), at(10, 9), zone))

    // ---- the unlock ---------------------------------------------------------------------------------------------

    @Test
    fun theFirstUnlockFromTheMorningOn_counts() {
        val events = listOf(unlock(at(10, 5)), unlock(at(10, 7, 20)), unlock(at(10, 7, 40)))

        assertEquals(at(10, 7, 20), MorningQuestion.firstUnlockMs(events, at(10, 7), sawUnlock = true, emptySet()))
        assertNull(MorningQuestion.firstUnlockMs(events.take(1), at(10, 7), sawUnlock = true, emptySet()))
    }

    @Test
    fun aPhoneWithNoLockScreen_countsTheFirstAppOpened() {
        val events = listOf(opened(at(10, 7, 1), "home"), opened(at(10, 7, 2), "news"))

        assertEquals(at(10, 7, 2), MorningQuestion.firstUnlockMs(events, at(10, 7), sawUnlock = false, setOf("home")))
        assertNull(MorningQuestion.firstUnlockMs(events, at(10, 7), sawUnlock = true, setOf("home")))
    }

    // ---- asking -------------------------------------------------------------------------------------------------

    @Test
    fun asksOnce_onlyWhileTheSwitchIsOnAndTodayIsOpen() {
        assertTrue(MorningQuestion.mayAsk(asking, checkInPending = false, askedDay = "2027-01-09"))
        assertFalse("asked", MorningQuestion.mayAsk(asking, false, askedDay = "2027-01-10"))
        assertFalse("a check-in waits to be sent", MorningQuestion.mayAsk(asking, true, null))
        assertFalse("noted already", MorningQuestion.mayAsk(asking.copy(askEnergy = false), false, null))
        assertFalse("switched off", MorningQuestion.mayAsk(asking.copy(firstUnlockCheckIn = false), false, null))
        assertFalse("nothing known of today", MorningQuestion.mayAsk(null, false, null))
    }

    @Test
    fun theMorningIsOver_threeHoursAfterTheUnlock() {
        assertTrue(MorningQuestion.due(at(10, 7), at(10, 7, 15)))
        assertTrue(MorningQuestion.due(at(10, 7), at(10, 9, 59)))
        assertFalse(MorningQuestion.due(at(10, 7), at(10, 10)))
        assertFalse(MorningQuestion.due(null, at(10, 8)))
    }
}
