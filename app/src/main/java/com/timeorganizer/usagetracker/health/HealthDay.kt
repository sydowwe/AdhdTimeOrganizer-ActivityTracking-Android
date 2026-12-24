package com.timeorganizer.usagetracker.health

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * **Pure.** The Health day, the server's rule: it turns at 04:00 on the wall clock, so 01:30 still belongs to the day before
 * and a slot at 00:30 comes after the one at 23:00.
 */
object HealthDay {

    private const val START_HOUR = 4
    private const val START_MINUTE_OF_DAY = START_HOUR * 60

    fun of(ms: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().minusHours(START_HOUR.toLong()).toLocalDate()

    fun startMs(day: LocalDate, zone: ZoneId): Long = day.atTime(START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()

    /** When [day] is over: 04:00 the next morning. */
    fun endMs(day: LocalDate, zone: ZoneId): Long = startMs(day.plusDays(1), zone)

    /** The instant of a time of day on the Health day [day]: before 04:00 it is the next calendar day's. */
    fun timeMs(day: LocalDate, minuteOfDay: Int, zone: ZoneId): Long {
        val date = if (minuteOfDay < START_MINUTE_OF_DAY) day.plusDays(1) else day
        return date.atTime(LocalTime.ofSecondOfDay(minuteOfDay * 60L)).atZone(zone).toInstant().toEpochMilli()
    }
}
