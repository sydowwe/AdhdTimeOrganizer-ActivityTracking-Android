package com.timeorganizer.usagetracker.health

import com.timeorganizer.usagetracker.data.api.dto.HealthTodayResponse
import com.timeorganizer.usagetracker.review.ReviewText
import java.time.LocalTime

/** One medication in the picker. [name] is the user's own and only ever on that dialog. */
data class MedsRow(val medicationId: Long, val name: String, val detail: String) {
    override fun toString(): String = "MedsRow(…)"
}

/** The picker's few words, handed in so the rows are built without Android. */
data class MedsRowWords(val logOne: String, val skipped: (String) -> String, val lastTaken: (String) -> String)

/**
 * **Pure.** The picker's rows from the server's answer: each medication with its times and what became of them, "08:00 ✓ · 20:30",
 * and when it was last taken. One with no time today says "Log one"; the answer can't tell an as-needed one from a scheduled one
 * with nothing today, so both do.
 */
object MedsPicker {

    fun rows(response: HealthTodayResponse, words: MedsRowWords, timeOfDay: (LocalTime) -> String, time: (Long) -> String): List<MedsRow> =
        response.medications.orEmpty().mapNotNull { medication ->
            val id = medication?.id ?: return@mapNotNull null
            val slots = medication.slots.orEmpty().mapNotNull { slot ->
                val at = slot?.timeOfDay?.takeIf { it.hours in 0..23 && it.minutes in 0..59 } ?: return@mapNotNull null
                val text = timeOfDay(LocalTime.of(at.hours, at.minutes))
                when (slot.state) {
                    KeptSlot.TAKEN -> "$text ✓"
                    KeptSlot.SKIPPED -> words.skipped(text)
                    else -> text
                }
            }
            val last = ReviewText.instantMs(medication.lastTakenAt)?.let { words.lastTaken(time(it)) }
            MedsRow(
                medicationId = id,
                name = medication.name?.takeIf { it.isNotBlank() } ?: "–",
                detail = listOfNotNull(slots.joinToString(" · ").ifEmpty { words.logOne }, last).joinToString("\n")
            )
        }
}
