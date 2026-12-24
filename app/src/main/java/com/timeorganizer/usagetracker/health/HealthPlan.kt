package com.timeorganizer.usagetracker.health

import java.time.LocalDate
import java.time.ZoneId

/** A dose tapped here that the server doesn't have yet. */
data class PendingDose(val medicationId: Long, val atMs: Long)

/** What the tile's second line and the widget's line say: never a name, a count or a "missed". */
sealed interface MedsWords {
    data object Nothing : MedsWords

    /** The next open slot: "08:00". */
    data class Next(val atMs: Long) : MedsWords

    /** The latest dose: "08:12 ✓". */
    data class Taken(val atMs: Long) : MedsWords

    /** Tapped, not on the server yet: "Saved, will send". */
    data object Waiting : MedsWords

    /** The words themselves; `null` for none. [time] writes an instant as the phone's clock does. */
    fun text(waiting: String, time: (Long) -> String): String? = when (this) {
        Nothing -> null
        is Next -> time(atMs)
        is Taken -> "${time(atMs)} ✓"
        Waiting -> waiting
    }
}

/** The Meds tile: lit once nothing of today is open any more. */
data class MedsFace(val active: Boolean, val words: MedsWords)

/** What a tap on the tile or the widget's line does. */
sealed interface MedsTap {
    /** One medication it can only mean: log it, the server picks the slot. */
    data class Log(val medicationId: Long) : MedsTap

    /** More than one it could mean, or nothing known: ask, in the picker. */
    data object Pick : MedsTap
}

/**
 * **Pure.** What the tile and the widget say about today's doses, and what a tap means, from the kept Today and the doses still
 * waiting to be sent.
 *
 * **Open** is `NotYet` with no dose of that medication at or after the slot's time that Health day: a dose more than 3 hours from
 * its time is stored as an extra one and leaves the slot `NotYet` on the server. A dose waiting here counts like one taken.
 */
object HealthPlan {

    /** How long the widget says a dose was taken before it moves on to the next slot, or to nothing. */
    const val WIDGET_TAKEN_MS = 60 * 60 * 1000L

    /** [kept] while it is about the phone's own Health day; a stale one says nothing, never yesterday's "taken". */
    fun today(kept: KeptHealth?, nowMs: Long, zone: ZoneId): KeptHealth? =
        kept?.takeIf { it.day == HealthDay.of(nowMs, zone).toString() }

    fun face(today: KeptHealth?, pending: List<PendingDose>, nowMs: Long, zone: ZoneId): MedsFace {
        val day = Day(today, pending, nowMs, zone)
        val open = day.openMs()
        val taken = day.takenMs()
        val words = when {
            day.waiting() -> MedsWords.Waiting
            open.isNotEmpty() -> MedsWords.Next(open.min())
            taken != null -> MedsWords.Taken(taken)
            else -> MedsWords.Nothing
        }
        return MedsFace(active = open.isEmpty() && taken != null, words)
    }

    /**
     * One medication with an open slot is logged at once; more open the picker. With nothing open, a tap logs only when the one
     * medication there is has times today: the server then answers "already taken", which asks before another is logged. An
     * as-needed one has no such guard, so it goes through the picker.
     */
    fun tap(today: KeptHealth?, pending: List<PendingDose>, nowMs: Long, zone: ZoneId): MedsTap {
        val day = Day(today, pending, nowMs, zone)
        val medications = today?.medications.orEmpty()
        val open = medications.filter { day.openMs(it).isNotEmpty() }
        return when {
            open.size == 1 -> MedsTap.Log(open.single().id)
            open.isEmpty() && medications.size == 1 && medications.single().slots.isNotEmpty() -> MedsTap.Log(medications.single().id)
            else -> MedsTap.Pick
        }
    }

    /**
     * The widget's line: "08:12 ✓" for an hour after a dose, unless a slot whose time has come is still open; else the next open
     * slot; else nothing. Nothing at all on a stale day, a waiting dose included.
     */
    fun widget(today: KeptHealth?, pending: List<PendingDose>, nowMs: Long, zone: ZoneId): MedsWords {
        if (today == null) return MedsWords.Nothing
        val day = Day(today, pending, nowMs, zone)
        val open = day.openMs()
        val taken = day.takenMs()
        return when {
            day.waiting() -> MedsWords.Waiting
            taken != null && nowMs - taken < WIDGET_TAKEN_MS && open.none { it <= nowMs } -> MedsWords.Taken(taken)
            open.isNotEmpty() -> MedsWords.Next(open.min())
            else -> MedsWords.Nothing
        }
    }

    /** The moments the widget's Health rows change with nothing said by the server: a slot's time, a "taken" an hour old, 04:00. */
    fun widgetChangesMs(today: KeptHealth?, pending: List<PendingDose>, nowMs: Long, zone: ZoneId): List<Long> {
        if (today == null) return emptyList()
        val day = Day(today, pending, nowMs, zone)
        return day.openMs() + listOfNotNull(day.takenMs()?.plus(WIDGET_TAKEN_MS)) + HealthDay.endMs(day.date, zone)
    }

    /** Whether the energy is still asked about today: the server says so, and no check-in made here is waiting to be sent. */
    fun asksEnergy(today: KeptHealth?, pendingCheckInsMs: List<Long>, nowMs: Long, zone: ZoneId): Boolean =
        today?.askEnergy == true && !checkedInHere(pendingCheckInsMs, nowMs, zone)

    fun checkedInHere(pendingCheckInsMs: List<Long>, nowMs: Long, zone: ZoneId): Boolean {
        val day = HealthDay.of(nowMs, zone)
        return pendingCheckInsMs.any { HealthDay.of(it, zone) == day }
    }

    /** Today's doses with the waiting ones laid over them. */
    private class Day(private val today: KeptHealth?, pending: List<PendingDose>, nowMs: Long, private val zone: ZoneId) {

        val date: LocalDate = HealthDay.of(nowMs, zone)
        private val pending = pending.filter { HealthDay.of(it.atMs, zone) == date }

        /** A dose of a medication that is no longer there (deleted on the web meanwhile) is waited for by nobody. */
        fun waiting(): Boolean = pending.any { dose -> today == null || today.medications.any { it.id == dose.medicationId } }

        fun openMs(medication: KeptMedication): List<Long> {
            val taken = latest(medication, listOfNotNull(medication.lastTakenAtMs))
            return medication.slots
                .filter { it.state == KeptSlot.NOT_YET }
                .map { HealthDay.timeMs(date, it.minuteOfDay, zone) }
                .filter { taken == null || taken < it }
        }

        fun openMs(): List<Long> = today?.medications.orEmpty().flatMap(::openMs)

        /**
         * The latest dose of the medications with times today. An as-needed one doesn't count: "10:00 ✓" for a painkiller would
         * answer a question about the morning's pill. An older server says when only per slot.
         */
        fun takenMs(): Long? = today?.medications.orEmpty().filter { it.slots.isNotEmpty() }.mapNotNull { medication ->
            val slots = medication.slots.filter { it.state == KeptSlot.TAKEN }.mapNotNull { it.loggedAtMs }
            latest(medication, slots + listOfNotNull(medication.lastTakenAtMs))
        }.maxOrNull()

        private fun latest(medication: KeptMedication, knownMs: List<Long>): Long? =
            (knownMs + pending.filter { it.medicationId == medication.id }.map { it.atMs }).maxOrNull()
    }
}
