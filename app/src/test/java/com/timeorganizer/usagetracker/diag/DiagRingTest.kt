package com.timeorganizer.usagetracker.diag

import com.timeorganizer.usagetracker.sync.SyncCounts
import com.timeorganizer.usagetracker.sync.SyncReport
import com.timeorganizer.usagetracker.sync.SyncState
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagRingTest {

    @Test
    fun theSameDecisionAgain_addsToItsLine_andMovesItLast() {
        var events = DiagRing.add(emptyList(), DiagSource.DRIFT, "held:call-or-dnd", 1_000L)
        events = DiagRing.add(events, DiagSource.LOOP, "posted", 2_000L)
        events = DiagRing.add(events, DiagSource.DRIFT, "held:call-or-dnd", 3_000L)

        assertEquals(2, events.size)
        assertEquals(DiagEvent(DiagSource.LOOP, "posted", 2_000L, 2_000L, 1), events[0])
        assertEquals(DiagEvent(DiagSource.DRIFT, "held:call-or-dnd", 1_000L, 3_000L, 2), events[1])
    }

    @Test
    fun aDifferentDecision_isANewLine_soTheOrderOfDecisionsSurvives() {
        var events = DiagRing.add(emptyList(), DiagSource.DRIFT, "posted", 1_000L)
        events = DiagRing.add(events, DiagSource.DRIFT, "withdrawn", 2_000L)
        events = DiagRing.add(events, DiagSource.DRIFT, "posted", 3_000L)

        assertEquals(listOf("posted", "withdrawn", "posted"), events.map { it.code })
    }

    @Test
    fun theRing_keepsTheNewest() {
        var events = emptyList<DiagEvent>()
        for (i in 0 until DiagRing.MAX_EVENTS + 10) {
            events = DiagRing.add(events, if (i % 2 == 0) DiagSource.DRIFT else DiagSource.LOOP, "code-$i", i.toLong())
        }
        assertEquals(DiagRing.MAX_EVENTS, events.size)
        assertEquals("code-10", events.first().code)
        assertEquals("code-${DiagRing.MAX_EVENTS + 9}", events.last().code)
    }

    @Test
    fun anythingButACode_isKeptAsRedacted() {
        val personal = listOf(
            "com.instagram.android",       // a package name
            "Instagram",                    // a label
            "Thesis",                       // an activity name
            "jakub@example.com",            // an email
            "eyJhbGciOiJIUzI1NiJ9",         // a token
            "posted Thesis",                // a space
            "a".repeat(DiagRing.MAX_CODE_LENGTH + 1),
            ""
        )
        for (code in personal) assertEquals(code, DiagRing.REDACTED, DiagRing.clean(code))
        for (code in listOf("posted", "held:call-or-dnd+gap", "alarm:late-3m", "started:until_morning", "checked:newer-13")) {
            assertEquals(code, DiagRing.clean(code))
        }
    }

    @Test
    fun events_roundTripThroughTheirLines_andAnUnreadableLineIsSkipped() {
        val events = listOf(
            DiagEvent(DiagSource.WATCH, "start-refused:drift", 1L, 5L, 3),
            DiagEvent(DiagSource.PAUSE, "resumed", 7L, 7L, 1)
        )
        assertEquals(events, DiagRing.decodeEvents(DiagRing.encodeEvents(events)))
        assertEquals(events, DiagRing.decodeEvents(DiagRing.encodeEvents(events) + "\nnonsense\nfoo|posted|1|2|3"))
        assertEquals(emptyList<DiagEvent>(), DiagRing.decodeEvents(null))
    }

    @Test
    fun reports_roundTrip_andOnlyTheLastTwentyAreKept() {
        var reports = emptyList<SyncReport>()
        for (i in 1..25) {
            reports = DiagRing.addReport(
                reports,
                SyncReport(SyncState.SENT, i * 1000L, i * 1000L, SyncCounts(accepted = i, duplicates = 1, dropped = 2, ignored = 3), 4, 5, -1200L)
            )
        }
        assertEquals(DiagRing.MAX_REPORTS, reports.size)
        assertEquals(6, reports.first().sent.accepted)
        assertEquals(reports, DiagRing.decodeReports(DiagRing.encodeReports(reports)))
    }
}
