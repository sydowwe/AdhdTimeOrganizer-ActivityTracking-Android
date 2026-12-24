package com.timeorganizer.usagetracker.health

import com.google.gson.Gson
import com.timeorganizer.usagetracker.data.api.dto.HealthMedicationDto
import com.timeorganizer.usagetracker.data.api.dto.HealthSlotDto
import com.timeorganizer.usagetracker.data.api.dto.HealthTodayResponse
import com.timeorganizer.usagetracker.review.ReviewText
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** One slot due today, as kept. [state] is the server's word; one the app doesn't know is neither taken nor open. */
data class KeptSlot(val id: Long, val minuteOfDay: Int, val state: String, val loggedAtMs: Long?) {
    companion object {
        const val TAKEN = "Taken"
        const val SKIPPED = "Skipped"
        const val NOT_YET = "NotYet"
    }
}

/** **There is no name here, on purpose**: a medication's name is never on disk. [lastTakenAtMs] is `null` from an older server too. */
data class KeptMedication(val id: Long, val slots: List<KeptSlot>, val lastTakenAtMs: Long?)

/**
 * **Pure.** What the phone keeps of the server's Today between reads: ids, times and states, for the tile and the widget. Stored
 * as JSON in prefs (`proguard-rules.pro` keeps the names of all three classes). Worth something only on its own [day]
 * ([HealthPlan.today]).
 */
data class KeptHealth(
    val day: String,
    val medications: List<KeptMedication>,
    val askEnergy: Boolean,
    val firstUnlockCheckIn: Boolean
) {
    /**
     * A dose the server just took, before the next read of Today: without it a failed read would show the dose open again. The
     * slot the server answered becomes taken, and the medication's latest dose moves on.
     */
    fun withDose(medicationId: Long, slotId: Long?, atMs: Long): KeptHealth = copy(
        medications = medications.map { medication ->
            if (medication.id != medicationId) return@map medication
            medication.copy(
                slots = medication.slots.map { if (it.id == slotId) it.copy(state = KeptSlot.TAKEN, loggedAtMs = atMs) else it },
                lastTakenAtMs = maxOf(medication.lastTakenAtMs ?: atMs, atMs)
            )
        }
    )

    /** A check-in the server just took: today's question is answered. */
    fun withCheckIn(): KeptHealth = copy(askEnergy = false)

    companion object {
        /** Read back from prefs; `null` when it can't be, or is missing a field Gson then left `null` whatever the type says. */
        fun read(json: String): KeptHealth? = try {
            gson.fromJson(json, KeptHealth::class.java)?.takeIf(::isComplete)
        } catch (_: RuntimeException) {
            null
        }

        fun write(kept: KeptHealth): String = gson.toJson(kept)

        @Suppress("SENSELESS_COMPARISON")
        private fun isComplete(kept: KeptHealth): Boolean = kept.day != null && kept.medications != null &&
            kept.medications.all { it != null && it.slots != null && it.slots.all { slot -> slot != null && slot.state != null } }

        private val gson = Gson()

        /** `null` when it names no readable day: such an answer can't be told from a stale one. What can't be read is left out. */
        fun from(response: HealthTodayResponse): KeptHealth? {
            val day = try {
                LocalDate.parse(response.day ?: return null)
            } catch (_: DateTimeParseException) {
                return null
            }
            return KeptHealth(
                day = day.toString(),
                medications = response.medications.orEmpty().mapNotNull(::medication),
                askEnergy = response.askEnergy == true,
                firstUnlockCheckIn = response.firstUnlockCheckIn == true
            )
        }

        private fun medication(dto: HealthMedicationDto?): KeptMedication? {
            val id = dto?.id ?: return null
            return KeptMedication(id, dto.slots.orEmpty().mapNotNull(::slot), ReviewText.instantMs(dto.lastTakenAt))
        }

        private fun slot(dto: HealthSlotDto?): KeptSlot? {
            val time = dto?.timeOfDay ?: return null
            val minuteOfDay = time.hours * 60 + time.minutes
            if (minuteOfDay !in 0 until 24 * 60) return null
            return KeptSlot(dto.id ?: return null, minuteOfDay, dto.state.orEmpty(), ReviewText.instantMs(dto.loggedAt))
        }
    }
}
