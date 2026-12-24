package com.timeorganizer.usagetracker.health

import com.timeorganizer.usagetracker.usagestats.EventKind
import com.timeorganizer.usagetracker.usagestats.UsageEventRecord
import java.time.ZoneId

/**
 * **Pure.** When the energy question comes at the day's first unlock (the owner, 2026-12-24): at the first sync after the wake-up
 * that finds an unlock in the usage log, so within about 15 minutes of it, once per Health day.
 *
 * The morning is the planner's wake-up for that day, **kept from the evening before**: `/now` only ever says the next one, which
 * once the user is up is tomorrow's. With none kept it is 04:00, the Health day's own start.
 */
object MorningQuestion {

    /**
     * How old the first unlock may be. Past it the morning is over: a phone that was offline until the evening, or a switch turned
     * on at night, doesn't bring a morning question then.
     */
    const val WINDOW_MS = 3 * 60 * 60 * 1000L

    /** The wake-ups worth keeping once [heardMs] is heard: one per Health day, from today on, the last heard winning. */
    fun keepWakeUps(kept: List<Long>, heardMs: Long?, nowMs: Long, zone: ZoneId): List<Long> {
        val today = HealthDay.of(nowMs, zone)
        val heardDay = heardMs?.let { HealthDay.of(it, zone) }
        return (kept.filter { HealthDay.of(it, zone) != heardDay } + listOfNotNull(heardMs))
            .filter { HealthDay.of(it, zone) >= today }
            .sorted()
    }

    fun morningMs(wakeUps: List<Long>, nowMs: Long, zone: ZoneId): Long {
        val today = HealthDay.of(nowMs, zone)
        return wakeUps.firstOrNull { HealthDay.of(it, zone) == today } ?: HealthDay.startMs(today, zone)
    }

    /** Whether today could still be asked about at all: what needs no look at the usage log. */
    fun mayAsk(today: KeptHealth?, checkInPending: Boolean, askedDay: String?): Boolean =
        today != null && today.firstUnlockCheckIn && today.askEnergy && !checkInPending && askedDay != today.day

    /**
     * The first unlock from [morningMs] on. A phone with no lock screen never logs one: until one has ever been seen
     * ([sawUnlock], the loop check's flag), an app other than [excluded] (the home screen, this app) coming to the front counts.
     */
    fun firstUnlockMs(events: List<UsageEventRecord>, morningMs: Long, sawUnlock: Boolean, excluded: Set<String>): Long? {
        val morning = events.filter { it.timestampMs >= morningMs }
        val unlock = morning.firstOrNull { it.kind == EventKind.UNLOCKED }
        if (unlock != null || sawUnlock) return unlock?.timestampMs
        return morning.firstOrNull { it.kind == EventKind.RESUMED && it.packageName !in excluded }?.timestampMs
    }

    fun due(firstUnlockMs: Long?, nowMs: Long): Boolean = firstUnlockMs != null && nowMs - firstUnlockMs in 0 until WINDOW_MS
}
