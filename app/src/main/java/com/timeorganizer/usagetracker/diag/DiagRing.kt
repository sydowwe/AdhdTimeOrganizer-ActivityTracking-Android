package com.timeorganizer.usagetracker.diag

import com.timeorganizer.usagetracker.sync.SyncCounts
import com.timeorganizer.usagetracker.sync.SyncReport
import com.timeorganizer.usagetracker.sync.SyncState

/** Which part of the app made a decision the diagnostics screen lists (prompt 24). */
enum class DiagSource(val wire: String) {
    SYNC("sync"),
    DRIFT("drift"),
    BREAK("break"),
    RAMP("ramp"),
    BLOCK_END("block-end"),
    FOCUS("focus"),
    CHIME("chime"),
    LOOP("loop"),
    BUDGET("budget"),
    WATCH("watch"),
    PUSH("push"),
    UPDATE("update"),
    WIDGET("widget"),
    PAUSE("pause"),
    CHARGE("charge"),

    /** Health's queue and the morning question: that something was sent, refused or posted, never what. */
    HEALTH("health");

    companion object {
        fun of(wire: String): DiagSource? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * One line of the decision log: [source] decided [code], [count] times in a row from [firstMs] to [lastMs]. The same
 * decision again from the same source adds to the line instead of a new one, so a nudge held all night is one line.
 */
data class DiagEvent(val source: DiagSource, val code: String, val firstMs: Long, val lastMs: Long, val count: Int)

/**
 * **Pure.** The decision log (prompt 24): a ring of [MAX_EVENTS] lines, newest last, and the last [MAX_REPORTS] sync
 * reports, with the line format they are kept in.
 *
 * **Nothing personal can get in.** A code is a short lowercase token — `posted`, `held:call-or-dnd`, `alarm:late-3m` — made
 * by the app from its own constants and enum names, never from what the user or the server named. As a backstop anything
 * else (a dot as in a package name, a capital as in a label, a space, an `@`, anything longer than [MAX_CODE_LENGTH]) is
 * kept as [REDACTED] instead.
 */
object DiagRing {

    const val MAX_EVENTS = 150
    const val MAX_REPORTS = 20
    /** The longest code the app makes is a hold with every reason (48). */
    const val MAX_CODE_LENGTH = 64
    const val REDACTED = "redacted"

    private val CODE = Regex("[a-z0-9][a-z0-9:+_-]{0,${MAX_CODE_LENGTH - 1}}")

    fun clean(code: String): String = if (CODE.matches(code)) code else REDACTED

    fun add(events: List<DiagEvent>, source: DiagSource, code: String, nowMs: Long): List<DiagEvent> {
        val clean = clean(code)
        val lastOfSource = events.indexOfLast { it.source == source }
        if (lastOfSource >= 0 && events[lastOfSource].code == clean) {
            val repeated = events[lastOfSource]
            return events.filterIndexed { i, _ -> i != lastOfSource } +
                repeated.copy(lastMs = maxOf(repeated.lastMs, nowMs), count = repeated.count + 1)
        }
        return (events + DiagEvent(source, clean, nowMs, nowMs, 1)).takeLast(MAX_EVENTS)
    }

    fun addReport(reports: List<SyncReport>, report: SyncReport): List<SyncReport> = (reports + report).takeLast(MAX_REPORTS)

    /** `source|code|firstMs|lastMs|count`, one per line. */
    fun encodeEvents(events: List<DiagEvent>): String =
        events.joinToString("\n") { "${it.source.wire}|${it.code}|${it.firstMs}|${it.lastMs}|${it.count}" }

    /** An unreadable line is skipped: a log that can't be read must not stop the app. */
    fun decodeEvents(text: String?): List<DiagEvent> = text.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('|')
        if (parts.size != 5) return@mapNotNull null
        DiagEvent(
            source = DiagSource.of(parts[0]) ?: return@mapNotNull null,
            code = clean(parts[1]),
            firstMs = parts[2].toLongOrNull() ?: return@mapNotNull null,
            lastMs = parts[3].toLongOrNull() ?: return@mapNotNull null,
            count = parts[4].toIntOrNull() ?: return@mapNotNull null
        )
    }.toList().takeLast(MAX_EVENTS)

    /** `state|atMs|lastSentAtMs|accepted|duplicates|dropped|ignored|rejected|pending|clockAheadMs`, one per line. */
    fun encodeReports(reports: List<SyncReport>): String = reports.joinToString("\n") {
        listOf(
            it.state.name, it.atMs, it.lastSentAtMs, it.sent.accepted, it.sent.duplicates, it.sent.dropped, it.sent.ignored,
            it.rejected, it.pending, it.clockAheadMs
        ).joinToString("|")
    }

    fun decodeReports(text: String?): List<SyncReport> = text.orEmpty().lineSequence().mapNotNull { line ->
        val p = line.split('|')
        if (p.size != 10) return@mapNotNull null
        val longs = p.drop(1).map { it.toLongOrNull() ?: return@mapNotNull null }
        SyncReport(
            state = SyncState.entries.firstOrNull { it.name == p[0] } ?: return@mapNotNull null,
            atMs = longs[0],
            lastSentAtMs = longs[1],
            sent = SyncCounts(
                accepted = longs[2].toInt(),
                duplicates = longs[3].toInt(),
                dropped = longs[4].toInt(),
                ignored = longs[5].toInt()
            ),
            rejected = longs[6].toInt(),
            pending = longs[7].toInt(),
            clockAheadMs = longs[8]
        )
    }.toList().takeLast(MAX_REPORTS)
}
