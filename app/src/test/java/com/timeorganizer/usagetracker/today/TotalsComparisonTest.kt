package com.timeorganizer.usagetracker.today

import com.timeorganizer.usagetracker.pause.PauseRange
import com.timeorganizer.usagetracker.usagestats.EventKind
import com.timeorganizer.usagetracker.usagestats.UsageEventRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Ours against Android's own figures (prompt 20). The day under test is 2026-11-24 in Bratislava, where Android's daily bucket
 * may begin at 01:00 (midnight UTC) rather than local midnight.
 */
class TotalsComparisonTest {

    private val zone = ZoneId.of("Europe/Bratislava")

    private fun at(hour: Int, minute: Int = 0, day: Int = 24) =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun minutes(count: Int) = count * 60_000L

    private fun day(vararg apps: Pair<String, Long>, startMs: Long = at(0)) = AndroidDay(startMs, mapOf(*apps))

    private fun compare(
        android: AndroidDay,
        ours: List<AppToday>,
        oursTotalMs: Long = ours.sumOf { it.ms },
        home: Set<String> = emptySet(),
        ignored: Set<String> = emptySet(),
        open: Set<String> = emptySet(),
        paused: Boolean = false
    ) = TotalsComparison.compare(android, ours, oursTotalMs, home, ignored, open, paused)

    // ---- Android's day ------------------------------------------------------------------------------------------

    @Test
    fun theCurrentBucket_isTheLatestBegun_andYesterdaysOverlappingOneIsLeftOut() {
        val entries = listOf(
            AndroidUsage("com.reddit", at(1, day = 23), minutes(90)),
            AndroidUsage("com.reddit", at(1), minutes(20)),
            AndroidUsage("com.chrome", at(1), minutes(5))
        )

        assertEquals(
            AndroidDay(at(1), mapOf("com.reddit" to minutes(20), "com.chrome" to minutes(5))),
            AndroidDay.current(entries, nowMs = at(12))
        )
    }

    @Test
    fun aBucketNotBegunYet_andAppsWithNoTime_areLeftOut() {
        val entries = listOf(
            AndroidUsage("com.reddit", at(1), minutes(20)),
            AndroidUsage("com.chrome", at(1), 0L),
            AndroidUsage("com.reddit", at(13), minutes(3))
        )

        assertEquals(AndroidDay(at(1), mapOf("com.reddit" to minutes(20))), AndroidDay.current(entries, nowMs = at(12)))
    }

    @Test
    fun oneAppTwiceInTheSameBucket_isAddedUp() {
        val entries = listOf(AndroidUsage("com.reddit", at(0), minutes(20)), AndroidUsage("com.reddit", at(0), minutes(4)))

        assertEquals(mapOf("com.reddit" to minutes(24)), AndroidDay.current(entries, at(12))?.perApp)
    }

    @Test
    fun noBucket_isNoFigure() {
        assertNull(AndroidDay.current(emptyList(), at(12)))
    }

    @Test
    fun aDayBegunAtMidnight_orSecondsAfter_isToday_butOneAt0100IsNot() {
        fun startingAt(ms: Long) = compare(day(startMs = ms), emptyList())

        assertTrue(startingAt(at(0)).startsAt(at(0)))
        assertTrue(startingAt(at(0) + 5_000).startsAt(at(0)))
        assertFalse(startingAt(at(1)).startsAt(at(0)))
        assertFalse(startingAt(at(23, day = 23)).startsAt(at(0)))
    }

    // ---- rows and flags -----------------------------------------------------------------------------------------

    @Test
    fun matchingFigures_areNotFlagged() {
        val comparison = compare(day("com.reddit" to minutes(62)), listOf(AppToday("com.reddit", minutes(60))))

        assertEquals(listOf(ComparisonRow("com.reddit", minutes(60), minutes(62), null, flagged = false)), comparison.rows)
        assertEquals(0, comparison.flaggedCount)
    }

    @Test
    fun aGapOverBothThresholds_isFlagged_eitherWay() {
        val comparison = compare(
            day("com.reddit" to minutes(40), "com.chrome" to minutes(10)),
            listOf(AppToday("com.reddit", minutes(30)), AppToday("com.chrome", minutes(20)))
        )

        assertEquals(listOf(true, true), comparison.rows.map { it.flagged })
        assertEquals(2, comparison.flaggedCount)
    }

    @Test
    fun fiveMinutesOfThreeHours_isNoise_andTwoOfSixIsAGlanceOrTwo() {
        assertFalse(TotalsComparison.differs(minutes(180), minutes(185)))
        assertFalse(TotalsComparison.differs(minutes(4), minutes(6)))
        assertTrue(TotalsComparison.differs(minutes(30), minutes(36)))
        // On the thresholds counts: exactly 5 min, and 6 min of 40 is exactly 15 %.
        assertTrue(TotalsComparison.differs(minutes(0), minutes(5)))
        assertTrue(TotalsComparison.differs(minutes(34), minutes(40)))
        assertFalse(TotalsComparison.differs(minutes(35), minutes(41)))
    }

    @Test
    fun anAppOnlyOneSideSaw_isARow_andFlaggedWhenItIsBig() {
        val comparison = compare(day("com.reddit" to minutes(12)), listOf(AppToday("com.chrome", minutes(8))))

        assertEquals(
            listOf(
                ComparisonRow("com.reddit", 0L, minutes(12), null, flagged = true),
                ComparisonRow("com.chrome", minutes(8), 0L, null, flagged = true)
            ),
            comparison.rows
        )
    }

    @Test
    fun appsUnderAMinuteOnBothSides_getNoRow() {
        val comparison = compare(day("com.android.systemui" to 50_000L), listOf(AppToday("com.reddit", 30_000L)))

        assertTrue(comparison.rows.isEmpty())
    }

    @Test
    fun rows_areBusiestFirst_byTheLargerFigure_thenByPackage() {
        val comparison = compare(
            day("com.a" to minutes(10), "com.b" to minutes(30), "com.c" to minutes(10)),
            listOf(AppToday("com.a", minutes(40)), AppToday("com.c", minutes(10)), AppToday("com.b", minutes(30)))
        )

        assertEquals(listOf("com.a", "com.b", "com.c"), comparison.rows.map { it.packageName })
    }

    // ---- what our rules explain -----------------------------------------------------------------------------------

    @Test
    fun theHomeScreen_isARowWithItsReason_andLeftOutOfAndroidsTotal() {
        val comparison = compare(
            day("com.sec.android.app.launcher" to minutes(14), "com.reddit" to minutes(30)),
            listOf(AppToday("com.reddit", minutes(30))),
            home = setOf("com.sec.android.app.launcher")
        )

        assertEquals(minutes(30), comparison.androidTotalMs)
        val home = comparison.rows.single { it.packageName == "com.sec.android.app.launcher" }
        assertEquals(RowNote.HOME_SCREEN, home.note)
        assertFalse(home.flagged)
    }

    @Test
    fun anIgnoredApp_countsInAndroidsTotal_butIsNeverFlagged() {
        val comparison = compare(day("com.bank" to minutes(20)), emptyList(), ignored = setOf("com.bank"))

        assertEquals(minutes(20), comparison.androidTotalMs)
        assertEquals(listOf(ComparisonRow("com.bank", 0L, minutes(20), RowNote.IGNORED, flagged = false)), comparison.rows)
    }

    @Test
    fun theAppInFrontNow_isNeverFlagged() {
        val comparison = compare(day("com.reddit" to minutes(5)), listOf(AppToday("com.reddit", minutes(25))), open = setOf("com.reddit"))

        assertEquals(RowNote.OPEN_NOW, comparison.rows.single().note)
        assertFalse(comparison.rows.single().flagged)
    }

    @Test
    fun aPauseInTheStretch_flagsNothing() {
        val comparison = compare(day("com.reddit" to minutes(60)), listOf(AppToday("com.reddit", minutes(20))), paused = true)

        assertTrue(comparison.paused)
        assertEquals(0, comparison.flaggedCount)
    }

    @Test
    fun splitScreen_countsOnceInOurTotal_andTwiceInAndroids() {
        val comparison = compare(
            day("com.youtube" to minutes(30), "com.chrome" to minutes(30)),
            listOf(AppToday("com.youtube", minutes(30)), AppToday("com.chrome", minutes(30))),
            oursTotalMs = minutes(30)
        )

        assertEquals(minutes(30), comparison.oursTotalMs)
        assertEquals(minutes(60), comparison.androidTotalMs)
        assertEquals(0, comparison.flaggedCount)
    }

    // ---- ours over Android's stretch --------------------------------------------------------------------------------

    private fun event(kind: EventKind, pkg: String, atMs: Long) = UsageEventRecord(kind, pkg, "$pkg.Main", atMs)

    private fun sitting(pkg: String, fromMs: Long, toMs: Long) =
        listOf(event(EventKind.RESUMED, pkg, fromMs), event(EventKind.PAUSED, pkg, toMs))

    private fun oursFrom(startMs: Long, events: List<UsageEventRecord>, nowMs: Long = at(12), pauses: List<PauseRange> = emptyList()) =
        TodaySummary.clip(TodaySummary.sittings(events.sortedBy { it.timestampMs }, nowMs, emptySet(), emptySet(), pauses), startMs, nowMs)

    @Test
    fun oursIsCountedFromWhereAndroidsDayBegan_notFromMidnight() {
        val sittings = oursFrom(at(1), sitting("com.reddit", at(0, 30), at(1, 30)) + sitting("com.chrome", at(9), at(9, 10)))

        assertEquals(
            listOf(AppToday("com.reddit", minutes(30)), AppToday("com.chrome", minutes(10))),
            TodaySummary.perApp(sittings)
        )
        assertEquals(minutes(40), TodaySummary.unionMs(sittings))
    }

    @Test
    fun theAppInFront_runsToNow_soTheReaderCanCallItOpen() {
        val nowMs = at(12)
        val sittings = oursFrom(at(0), listOf(event(EventKind.RESUMED, "com.reddit", at(11, 50))), nowMs)

        assertEquals(listOf(nowMs), sittings.map { it.endMs })
    }

    @Test
    fun ourSittingsKeepTheSyncsRules_theFloorAndThePause() {
        val sittings = oursFrom(
            at(0),
            sitting("com.glance", at(9), at(9) + 4_000) + sitting("com.reddit", at(10), at(11)),
            pauses = listOf(PauseRange(at(10, 30), at(11)))
        )

        assertEquals(listOf(AppToday("com.reddit", minutes(30))), TodaySummary.perApp(sittings))
    }
}
