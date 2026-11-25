package com.timeorganizer.usagetracker.diag

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

/**
 * How far back the usage log reaches on this phone (prompt 24 item 5), for the diagnostics. The first run reads
 * `Constants.FIRST_RUN_BACKFILL_MS` (7 days); Android keeps the log for a time of its own choosing (AOSP about 10 days, makers
 * differ), and widening the first read is worth it only if the phones keep more. Read on the diagnostics screen only.
 *
 * `queryEvents` answers with every event of its window, so the log isn't read whole: one-day windows from [PROBE_DAYS] ago
 * forwards, stopping at the first that has any event — usually one full day read and the rest empty answers.
 */
object UsageLogReach {

    const val PROBE_DAYS = 60
    private const val DAY_MS = 24 * 60 * 60_000L

    /** **Pure.** The windows to probe, oldest first: [days] one-day windows ending at [nowMs]. */
    fun windows(nowMs: Long, days: Int = PROBE_DAYS): List<Pair<Long, Long>> =
        (days downTo 1).map { back -> (nowMs - back * DAY_MS) to (nowMs - (back - 1) * DAY_MS) }

    /** **Pure.** The first event of the first window that has one; [firstIn] is asked oldest first and no further. */
    fun oldest(windows: List<Pair<Long, Long>>, firstIn: (Long, Long) -> Long?): Long? {
        for ((from, to) in windows) firstIn(from, to)?.let { return it }
        return null
    }

    /** `null` without usage access or with an empty log. Off the main thread. */
    fun read(context: Context, nowMs: Long): Long? {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        return try {
            oldest(windows(nowMs)) { from, to ->
                val events = usm.queryEvents(from, to) ?: return@oldest null
                val event = UsageEvents.Event()
                if (events.getNextEvent(event)) event.timeStamp else null
            }
        } catch (_: SecurityException) {
            null
        }
    }
}
