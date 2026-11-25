package com.timeorganizer.usagetracker.diag

import android.content.Context
import com.timeorganizer.usagetracker.sync.SyncReport

/**
 * Where the decision log and the last sync reports are kept (prompt 24): `diagnostics` prefs, in [DiagRing]'s line format.
 * Never throws into a caller: a log that can't be written loses a line, nothing else.
 *
 * A repeat of the last decision from the same source only adds to its line, in memory, and is written at most once a
 * minute — the loop check decides on every app switch. A new line is written at once. A process killed in between loses
 * the latest repeats' count, never a decision.
 *
 * **Kept across sign-outs and account switches**: there is nothing of the person in it, and it is this phone's history.
 */
object DiagLog {

    private const val PREFS = "diagnostics"
    private const val KEY_EVENTS = "events"
    private const val KEY_REPORTS = "reports"
    private const val REPEAT_WRITE_GAP_MS = 60_000L

    private var events: List<DiagEvent>? = null
    private var writtenAtMs = 0L

    @Synchronized
    fun record(context: Context, source: DiagSource, code: String, nowMs: Long = System.currentTimeMillis()) {
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val before = events ?: DiagRing.decodeEvents(prefs.getString(KEY_EVENTS, null))
            val after = DiagRing.add(before, source, code, nowMs)
            events = after
            val isNewLine = after.size != before.size || after.lastOrNull()?.count == 1
            if (isNewLine || nowMs - writtenAtMs !in 0 until REPEAT_WRITE_GAP_MS) {
                prefs.edit().putString(KEY_EVENTS, DiagRing.encodeEvents(after)).apply()
                writtenAtMs = nowMs
            }
        } catch (_: Exception) {
            // A lost line, nothing more.
        }
    }

    @Synchronized
    fun events(context: Context): List<DiagEvent> = try {
        events ?: DiagRing.decodeEvents(
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EVENTS, null)
        ).also { events = it }
    } catch (_: Exception) {
        emptyList()
    }

    /** After every `SyncEngine.run`, beside the status screen's last report. */
    @Synchronized
    fun recordReport(context: Context, report: SyncReport) {
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val reports = DiagRing.addReport(DiagRing.decodeReports(prefs.getString(KEY_REPORTS, null)), report)
            prefs.edit().putString(KEY_REPORTS, DiagRing.encodeReports(reports)).apply()
        } catch (_: Exception) {
            // A lost report, nothing more.
        }
    }

    @Synchronized
    fun reports(context: Context): List<SyncReport> = try {
        DiagRing.decodeReports(
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_REPORTS, null)
        )
    } catch (_: Exception) {
        emptyList()
    }
}
