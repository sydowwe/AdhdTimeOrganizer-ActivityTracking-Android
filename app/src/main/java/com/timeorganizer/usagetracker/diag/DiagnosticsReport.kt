package com.timeorganizer.usagetracker.diag

import com.timeorganizer.usagetracker.auth.SignOutReason
import com.timeorganizer.usagetracker.sync.SyncReport
import com.timeorganizer.usagetracker.today.TotalsComparison
import com.timeorganizer.usagetracker.util.HibernationState
import com.timeorganizer.usagetracker.util.OemVendor
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** How many rows each outbox table holds (prompt 24). Room fills it from `OutboxDao.counts`. */
data class OutboxCounts(
    val sessionsUnsent: Int,
    val sessionsSent: Int,
    val pickupsUnsent: Int,
    val interruptionsUnsent: Int,
    val derailmentsUnsent: Int
)

/** Everything the export says, gathered by `DiagnosticsReader`. A part that couldn't be read is `null` and says so. */
data class DiagFacts(
    val nowMs: Long,
    val zone: ZoneId,
    val versionName: String,
    val versionCode: Int,
    val buildType: String,
    val serverHost: String,
    val androidRelease: String,
    val sdkInt: Int,
    val manufacturer: String,
    val model: String,
    val deviceId: String,
    val signedIn: Boolean,
    val signOutReason: SignOutReason?,
    val usageAccess: Boolean,
    val batteryExempt: Boolean,
    val notifications: Boolean,
    val hibernation: HibernationState,
    val oemVendor: OemVendor?,
    val paused: Boolean,
    /** The usage log's first event (prompt 24 item 5, [UsageLogReach]); `null` without usage access or an empty log. */
    val usageLogFromMs: Long?,
    /** How far back the first run reads (`Constants.FIRST_RUN_BACKFILL_MS`), beside it. */
    val firstRunBackfillMs: Long,
    val outbox: OutboxCounts?,
    val loopsUnsent: Int?,
    val capturesWaiting: Int?,
    val sessionCursorMs: Long?,
    val pickupCursorMs: Long?,
    val derailmentCursorMs: Long?,
    /** Ours against Android's own figures (prompt 20); only its totals and the flagged rows' figures are written. */
    val comparison: TotalsComparison?,
    val reports: List<SyncReport>,
    val events: List<DiagEvent>
)

/**
 * **Pure.** The text "Copy diagnostics" puts on the clipboard and the diagnostics screen shows (prompt 24): for a bug
 * report, so it says how the app is set up and what it decided, and **nothing about the person**. No package name, app
 * label, activity name, email or token is ever written: the comparison gives only figures (decision 20: "without package
 * names"), and the decision log only codes ([DiagRing]). The device id is there on purpose: it is what the server's rows
 * are keyed by. `DiagnosticsReportTest` checks a report built from personal data carries none of it.
 */
object DiagnosticsReport {

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx")
    private val SHORT = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    fun format(f: DiagFacts): String = buildString {
        appendLine("AdhdTimeOrganizer phone tracker — diagnostics")
        appendLine("Made ${stamp(f.nowMs, f.zone)}")
        appendLine()
        appendLine("App ${f.versionName} (${f.versionCode}) ${f.buildType} · server ${f.serverHost}")
        appendLine("Android ${f.androidRelease} (SDK ${f.sdkInt}) · ${f.manufacturer} ${f.model}")
        appendLine("Device id ${f.deviceId}")
        appendLine(
            if (f.signedIn) "Signed in" else "Signed out" + (f.signOutReason?.let { " (${it.name.lowercase()})" } ?: "")
        )
        appendLine(
            "Usage access ${onOff(f.usageAccess)} · battery exemption ${onOff(f.batteryExempt)} · " +
                "notifications ${onOff(f.notifications)} · hibernation ${f.hibernation.name.lowercase()}" +
                (f.oemVendor?.let { " · maker ${it.name.lowercase()} (its background setting can't be read)" } ?: "")
        )
        if (f.paused) appendLine("Tracking is paused now")
        appendLine(
            "Usage log reaches back to " + (f.usageLogFromMs?.let { "${stamp(it, f.zone)} (${days(f.nowMs - it)} days)" } ?: "? (unreadable)") +
                " · the first sync reads ${days(f.firstRunBackfillMs)} days"
        )
        appendLine()

        appendLine("Outbox")
        val o = f.outbox
        if (o == null) {
            appendLine("  couldn't be read")
        } else {
            appendLine("  sessions ${o.sessionsUnsent} unsent, ${o.sessionsSent} sent (kept until the cursor passes them)")
            appendLine("  unsent: pickups ${o.pickupsUnsent} · interruptions ${o.interruptionsUnsent} · derailments ${o.derailmentsUnsent}" +
                " · loops ${f.loopsUnsent ?: "?"} · captures ${f.capturesWaiting ?: "?"}")
        }
        appendLine(
            "  cursors: sessions ${cursor(f.sessionCursorMs, f.zone)} · pickups ${cursor(f.pickupCursorMs, f.zone)}" +
                " · notifications ${cursor(f.derailmentCursorMs, f.zone)}"
        )
        appendLine()

        appendComparison(f)
        appendLine()

        appendLine("Last ${f.reports.size} syncs, newest first")
        if (f.reports.isEmpty()) appendLine("  none yet")
        for (r in f.reports.asReversed()) {
            append("  ${short(r.atMs, f.zone)} ${r.state.name.lowercase()}")
            append(" · accepted ${r.sent.accepted} dup ${r.sent.duplicates} dropped ${r.sent.dropped} ignored ${r.sent.ignored}")
            append(" rejected ${r.rejected} · pending ${r.pending}")
            if (r.clockAheadMs != 0L) append(" · clock ${signed(r.clockAheadMs / 1000)} s")
            appendLine()
        }
        appendLine()

        appendLine("Decisions, newest first")
        if (f.events.isEmpty()) appendLine("  none yet")
        for (e in f.events.sortedByDescending { it.lastMs }) {
            append("  ${short(e.lastMs, f.zone)} ${e.source.wire} ${DiagRing.clean(e.code)}")
            if (e.count > 1) append(" ×${e.count} since ${short(e.firstMs, f.zone)}")
            appendLine()
        }
    }

    /** Totals and the flagged rows' two figures, biggest gap first: never which app a row is. */
    private fun StringBuilder.appendComparison(f: DiagFacts) {
        val c = f.comparison
        if (c == null) {
            appendLine("Counted vs Android: couldn't be read")
            return
        }
        val flagged = c.rows.filter { it.flagged }.sortedByDescending { abs(it.oursMs - it.androidMs) }
        appendLine(
            "Counted vs Android since ${TIME.format(Instant.ofEpochMilli(c.startMs).atZone(f.zone))}: " +
                "${duration(c.oursTotalMs)} counted · Android ${duration(c.androidTotalMs)} · " +
                "${flagged.size} of ${c.rows.size} apps flagged" + if (c.paused) " · a pause in the stretch" else ""
        )
        for (row in flagged) {
            val gap = row.androidMs - row.oursMs
            appendLine("  ${duration(row.oursMs)} counted, Android ${duration(row.androidMs)} (Android ${if (gap >= 0) "+" else "−"}${duration(abs(gap))})")
        }
    }

    private fun onOff(on: Boolean) = if (on) "on" else "off"

    private fun stamp(ms: Long, zone: ZoneId) = STAMP.format(Instant.ofEpochMilli(ms).atZone(zone))

    private fun short(ms: Long, zone: ZoneId) = SHORT.format(Instant.ofEpochMilli(ms).atZone(zone))

    private fun cursor(ms: Long?, zone: ZoneId) = ms?.let { short(it, zone) } ?: "none"

    private fun signed(n: Long) = if (n > 0) "+$n" else "$n"

    /** Whole days, one decimal: "9.6". */
    private fun days(ms: Long) = String.format(java.util.Locale.ROOT, "%.1f", ms / 86_400_000.0)

    /** "2 h 18 m", "7 m", "0 m". */
    fun duration(ms: Long): String {
        val minutes = ms / 60_000L
        return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} m" else "$minutes m"
    }
}
