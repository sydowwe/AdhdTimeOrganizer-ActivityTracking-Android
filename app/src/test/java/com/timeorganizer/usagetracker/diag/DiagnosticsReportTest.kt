package com.timeorganizer.usagetracker.diag

import com.timeorganizer.usagetracker.auth.SignOutReason
import com.timeorganizer.usagetracker.sync.SyncCounts
import com.timeorganizer.usagetracker.sync.SyncReport
import com.timeorganizer.usagetracker.sync.SyncState
import com.timeorganizer.usagetracker.today.ComparisonRow
import com.timeorganizer.usagetracker.today.RowNote
import com.timeorganizer.usagetracker.today.TotalsComparison
import com.timeorganizer.usagetracker.util.HibernationState
import com.timeorganizer.usagetracker.util.OemVendor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DiagnosticsReportTest {

    private val zone = ZoneId.of("Europe/Bratislava")
    private val now = ZonedDateTime.of(2026, 11, 25, 19, 40, 0, 0, zone).toInstant().toEpochMilli()
    private val minute = 60_000L

    /** What a real phone holds: every one of these must stay out of the export. */
    private val personal = listOf(
        "com.instagram.android", "Instagram", "com.whatsapp", "WhatsApp", "com.reddit.frontpage",
        "Thesis", "jakub@example.com", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI0MiJ9.c2ln"
    )

    private fun facts(
        comparison: TotalsComparison? = comparison(),
        events: List<DiagEvent> = eventsWithPersonalCodes(),
        signedIn: Boolean = true
    ) = DiagFacts(
        nowMs = now,
        zone = zone,
        versionName = "1.9.0",
        versionCode = 13,
        buildType = "debug",
        serverHost = "test.backend.adhdtimeorganizer.com",
        androidRelease = "14",
        sdkInt = 34,
        manufacturer = "samsung",
        model = "SM-S918B",
        deviceId = "android-0123456789abcdef",
        signedIn = signedIn,
        signOutReason = if (signedIn) null else SignOutReason.SESSION_ENDED,
        usageAccess = true,
        batteryExempt = false,
        notifications = true,
        hibernation = HibernationState.RESTRICTED,
        oemVendor = OemVendor.SAMSUNG,
        paused = false,
        usageLogFromMs = now - 9 * 24 * 60 * minute - 14 * 60 * minute,
        firstRunBackfillMs = 7 * 24 * 60 * minute,
        outbox =OutboxCounts(sessionsUnsent = 3, sessionsSent = 120, pickupsUnsent = 2, interruptionsUnsent = 0, derailmentsUnsent = 1),
        loopsUnsent = 0,
        capturesWaiting = 1,
        sessionCursorMs = now - 10 * minute,
        pickupCursorMs = now - 12 * minute,
        derailmentCursorMs = null,
        comparison = comparison,
        reports = listOf(
            SyncReport(SyncState.SENT, now - 20 * minute, now - 20 * minute, SyncCounts(accepted = 5, duplicates = 1), 0, 0, 2_000L),
            SyncReport(SyncState.WAITING, now - 5 * minute, now - 20 * minute, SyncCounts(), 0, 3, 0L)
        ),
        events = events
    )

    private fun comparison() = TotalsComparison(
        startMs = now - 19 * 60 * minute,
        oursTotalMs = 138 * minute,
        androidTotalMs = 151 * minute,
        rows = listOf(
            ComparisonRow("com.instagram.android", oursMs = 40 * minute, androidMs = 52 * minute, note = null, flagged = true),
            ComparisonRow("com.whatsapp", oursMs = 30 * minute, androidMs = 31 * minute, note = null, flagged = false),
            ComparisonRow("com.reddit.frontpage", oursMs = 7 * minute, androidMs = 0L, note = null, flagged = true),
            ComparisonRow("com.sec.android.app.launcher", oursMs = 0L, androidMs = 9 * minute, note = RowNote.HOME_SCREEN, flagged = false)
        ),
        paused = false
    )

    /** Codes a careless caller might pass: the ring turns them into "redacted" on the way in and on the way out. */
    private fun eventsWithPersonalCodes() = listOf(
        DiagEvent(DiagSource.DRIFT, "held:call-or-dnd", now - 30 * minute, now - 10 * minute, 4),
        DiagEvent(DiagSource.WATCH, "start-refused:drift", now - 8 * minute, now - 8 * minute, 1),
        DiagEvent(DiagSource.BUDGET, "com.instagram.android", now - 7 * minute, now - 7 * minute, 1),
        DiagEvent(DiagSource.BREAK, "Thesis", now - 6 * minute, now - 6 * minute, 1),
        DiagEvent(DiagSource.PUSH, "jakub@example.com", now - 5 * minute, now - 5 * minute, 1)
    )

    @Test
    fun nothingPersonal_isWritten() {
        for (f in listOf(facts(), facts(signedIn = false), facts(comparison = null), facts(events = emptyList()))) {
            val text = DiagnosticsReport.format(f)
            for (secret in personal) assertFalse("\"$secret\" in:\n$text", text.contains(secret, ignoreCase = true))
            // No package name shape at all: a word, a dot, a word, as in com.example.
            assertFalse(text, Regex("\\b[a-z]{2,}\\.[a-z]{2,}\\.[a-z]").containsMatchIn(text.replace("test.backend.adhdtimeorganizer.com", "")))
        }
    }

    @Test
    fun whatABugReportNeeds_isThere() {
        val text = DiagnosticsReport.format(facts())
        for (line in listOf(
            "App 1.9.0 (13) debug · server test.backend.adhdtimeorganizer.com",
            "Android 14 (SDK 34) · samsung SM-S918B",
            "Device id android-0123456789abcdef",
            "battery exemption off",
            "hibernation restricted",
            "maker samsung",
            "Usage log reaches back to 2026-11-16 05:40:00 +01:00 (9.6 days) · the first sync reads 7.0 days",
            "sessions 3 unsent, 120 sent",
            "pickups 2 · interruptions 0 · derailments 1 · loops 0 · captures 1",
            "cursors: sessions 11-25 19:30 · pickups 11-25 19:28 · notifications none",
            "2 h 18 m counted · Android 2 h 31 m · 2 of 4 apps flagged",
            "40 m counted, Android 52 m (Android +12 m)",
            "7 m counted, Android 0 m (Android −7 m)",
            "11-25 19:35 waiting",
            "11-25 19:20 sent · accepted 5 dup 1",
            "clock +2 s",
            "11-25 19:30 drift held:call-or-dnd ×4 since 11-25 19:10",
            "11-25 19:32 watch start-refused:drift",
            "budget redacted"
        )) {
            assertTrue("missing \"$line\" in:\n$text", text.contains(line))
        }
    }

    @Test
    fun aSignedOutPhone_saysWhy() {
        assertTrue(DiagnosticsReport.format(facts(signedIn = false)).contains("Signed out (session_ended)"))
    }

    @Test
    fun theNewestDecision_comesFirst() {
        val text = DiagnosticsReport.format(facts())
        assertTrue(text.indexOf("push redacted") < text.indexOf("watch start-refused"))
        assertTrue(text.indexOf("watch start-refused") < text.indexOf("drift held"))
    }
}
