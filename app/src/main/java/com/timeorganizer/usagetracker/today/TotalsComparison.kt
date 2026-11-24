package com.timeorganizer.usagetracker.today

/**
 * One app's time in one of Android's daily buckets, as `UsageStatsManager.queryUsageStats(INTERVAL_DAILY, …)` reports it:
 * `UsageStats.firstTimeStamp` is the bucket's start, `totalTimeInForeground` the app's time resumed in it.
 */
data class AndroidUsage(val packageName: String, val bucketStartMs: Long, val foregroundMs: Long)

/** Android's own day: where the bucket it is filling now began, and each app's time in it. */
data class AndroidDay(val startMs: Long, val perApp: Map<String, Long>) {

    companion object {
        /**
         * **Pure.** The bucket that is current at [nowMs]: the latest one already begun. Android rolls its daily bucket over on
         * its own clock, not at local midnight, so its "today" may begin at 01:00, or the evening before; the comparison is made
         * over the same stretch on both sides ([TotalsComparison.startMs]) rather than pretending the days agree. Older buckets
         * the query also returns (yesterday's, which overlaps the asked-for range) are left out. `null` with no bucket at all.
         */
        fun current(entries: List<AndroidUsage>, nowMs: Long): AndroidDay? {
            val startMs = entries.map { it.bucketStartMs }.filter { it <= nowMs }.maxOrNull() ?: return null
            val perApp = entries.filter { it.bucketStartMs == startMs && it.foregroundMs > 0 }
                .groupBy { it.packageName }
                .mapValues { (_, own) -> own.sumOf { it.foregroundMs } }
            return AndroidDay(startMs, perApp)
        }
    }
}

/** Why an app's two figures are allowed to differ: one of our rules leaves its time out on purpose. */
enum class RowNote {
    /** The home screen and Recents: left out of both totals. */
    HOME_SCREEN,

    /** The user ignores it: we never count it. */
    IGNORED,

    /** In front right now: we count it up to now, Android may add it only when it is left. */
    OPEN_NOW
}

/** One app, ours against Android's. [flagged]: a gap bigger than our rules explain, a lead for a `SessionBuilder` bug. */
data class ComparisonRow(
    val packageName: String,
    val oursMs: Long,
    val androidMs: Long,
    val note: RowNote?,
    val flagged: Boolean
)

/**
 * **Pure.** This phone's time as we count it against Android's own per-app figures (prompt 20), over [startMs] → now.
 *
 * - **Ours** is what the sync sends ([TodaySummary.sittings]); [oursTotalMs] is their union, so split-screen counts once.
 * - **Android's total** adds every app's time up, except the home screen's: it is the gap between apps, not something used,
 *   and we leave it out too, so it would only blur the comparison. Its row still shows. Split-screen counts twice there.
 * - **Rows** are the apps with at least [MIN_ROW_MS] on either side, busiest first.
 * - **A row is flagged** when the gap is at least [FLAG_MIN_MS] *and* [FLAG_MIN_PERCENT] % of the larger figure, and none of
 *   our rules explains it ([RowNote]). Nothing is flagged while a pause overlapped the stretch: paused time is ours to drop and
 *   Android's to count, for whichever app was in front.
 */
data class TotalsComparison(
    val startMs: Long,
    val oursTotalMs: Long,
    val androidTotalMs: Long,
    val rows: List<ComparisonRow>,
    val paused: Boolean
) {
    val flaggedCount: Int get() = rows.count { it.flagged }

    /** Whether Android's day began at local midnight ([dayStartMs]), give or take its rollover's first event. */
    fun startsAt(dayStartMs: Long): Boolean = startMs - dayStartMs in 0 until MIDNIGHT_SLACK_MS

    companion object {
        /** A bucket may begin a little after its boundary (when the service gets round to the rollover): still "today". */
        const val MIDNIGHT_SLACK_MS = 60_000L
        const val MIN_ROW_MS = 60_000L
        const val FLAG_MIN_MS = 5 * 60_000L
        const val FLAG_MIN_PERCENT = 15

        fun compare(
            android: AndroidDay,
            ours: List<AppToday>,
            oursTotalMs: Long,
            homePackages: Set<String>,
            ignoredPackages: Set<String>,
            openPackages: Set<String>,
            paused: Boolean
        ): TotalsComparison {
            val oursByApp = ours.associate { it.packageName to it.ms }
            val rows = (oursByApp.keys + android.perApp.keys).mapNotNull { packageName ->
                val oursMs = oursByApp[packageName] ?: 0L
                val androidMs = android.perApp[packageName] ?: 0L
                if (maxOf(oursMs, androidMs) < MIN_ROW_MS) return@mapNotNull null
                val note = when (packageName) {
                    in homePackages -> RowNote.HOME_SCREEN
                    in ignoredPackages -> RowNote.IGNORED
                    in openPackages -> RowNote.OPEN_NOW
                    else -> null
                }
                ComparisonRow(packageName, oursMs, androidMs, note, flagged = note == null && !paused && differs(oursMs, androidMs))
            }.sortedWith(compareByDescending<ComparisonRow> { maxOf(it.oursMs, it.androidMs) }.thenBy { it.packageName })

            val androidTotalMs = android.perApp.filterKeys { it !in homePackages }.values.sum()
            return TotalsComparison(android.startMs, oursTotalMs, androidTotalMs, rows, paused)
        }

        /** Both thresholds at once: 5 min of 3 h is noise, 2 min of 6 min is a glance or two. */
        fun differs(oursMs: Long, androidMs: Long): Boolean {
            val gapMs = kotlin.math.abs(oursMs - androidMs)
            return gapMs >= FLAG_MIN_MS && gapMs * 100 >= FLAG_MIN_PERCENT * maxOf(oursMs, androidMs)
        }
    }
}
