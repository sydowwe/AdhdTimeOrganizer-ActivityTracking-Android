package com.timeorganizer.usagetracker.data.api.dto

import com.google.gson.TypeAdapter
import com.google.gson.annotations.JsonAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter

/**
 * The Health routes' wire (server health phase 4): `GET tracker/android/health/today`, `POST …/dose`, `POST …/check-in`. Health
 * data: none of these is ever logged, so the ones that carry any have a `toString` that says nothing.
 *
 * Every field read is nullable: an older server leaves some out, and Gson leaves a missing field `null` whatever the type says.
 * A state or an outcome the app doesn't know is kept as its text and treated as "neither taken nor open".
 */
data class HealthTodayResponse(
    /** The server's Health day (`2027-01-10`), which turns at 04:00. Another day than the phone's own is a stale answer. */
    val day: String? = null,
    val medications: List<HealthMedicationDto?>? = null,
    val askEnergy: Boolean? = null,
    val firstUnlockCheckIn: Boolean? = null
) {
    override fun toString(): String = "HealthTodayResponse(…)"
}

data class HealthMedicationDto(
    val id: Long? = null,
    /** For the picker only, in memory only: never on a tile, the widget or a notification, never on disk, never in a log. */
    val name: String? = null,
    /** The slots due today; empty for an as-needed medication and for one with nothing today. */
    val slots: List<HealthSlotDto?>? = null,
    /** The day's latest dose of any kind, UTC. A server from before 2026-12-23 doesn't send it. */
    val lastTakenAt: String? = null
) {
    override fun toString(): String = "HealthMedicationDto(…)"
}

data class HealthSlotDto(
    val id: Long? = null,
    val timeOfDay: HoursMinutesDto? = null,
    /** `NotYet`, `Taken` or `Skipped`. */
    val state: String? = null,
    val loggedAt: String? = null
) {
    override fun toString(): String = "HealthSlotDto(…)"
}

/** Which slot a dose is for. The server tells "left out" from `null`, so the two must reach the wire differently. */
sealed interface DoseSlot {
    /** The field is left out: the server picks the slot, and answers a second tap with `AlreadyLogged`. */
    data object ServerPicks : DoseSlot

    /** `"slotId": null`, written out: another dose on purpose. */
    data object Another : DoseSlot

    data class Of(val id: Long) : DoseSlot
}

/** [writeId] and [at] are made once per tap and are the same on every retry, which is what makes a retry harmless. */
@JsonAdapter(HealthDoseRequestAdapter::class)
data class HealthDoseRequest(
    val writeId: String,
    val medicationId: Long,
    val slot: DoseSlot,
    val at: String,
    val status: String,
    val source: String
) {
    override fun toString(): String = "HealthDoseRequest(…)"

    companion object {
        const val TAKEN = "Taken"
    }
}

/**
 * Gson leaves a `null` field out, even from a `JsonObject`, so "log another" would arrive as "you pick" and be answered
 * `AlreadyLogged` for ever. This writes the `null` for that one case and nothing else differently.
 */
class HealthDoseRequestAdapter : TypeAdapter<HealthDoseRequest>() {

    override fun write(out: JsonWriter, value: HealthDoseRequest) {
        out.beginObject()
        out.name("writeId").value(value.writeId)
        out.name("medicationId").value(value.medicationId)
        when (val slot = value.slot) {
            DoseSlot.ServerPicks -> Unit
            is DoseSlot.Of -> out.name("slotId").value(slot.id)
            DoseSlot.Another -> {
                val before = out.serializeNulls
                out.serializeNulls = true
                out.name("slotId").nullValue()
                out.serializeNulls = before
            }
        }
        out.name("at").value(value.at)
        out.name("status").value(value.status)
        out.name("source").value(value.source)
        out.endObject()
    }

    override fun read(reader: JsonReader): HealthDoseRequest = throw UnsupportedOperationException("a request is only written")
}

/** The dose that stands: `201` `Logged`, `200` `AlreadyLogged` with [alreadyAt]. */
data class HealthDoseResponse(
    val outcome: String? = null,
    val slotId: Long? = null,
    val status: String? = null,
    val at: String? = null,
    val alreadyAt: String? = null
) {
    override fun toString(): String = "HealthDoseResponse(…)"

    companion object {
        const val ALREADY_LOGGED = "AlreadyLogged"
    }
}

/** [energy] and [mood] are 1–5; no mood is left out. */
data class HealthCheckInRequest(
    val writeId: String,
    val energy: Int,
    val mood: Int?,
    val at: String,
    val source: String
) {
    override fun toString(): String = "HealthCheckInRequest(…)"
}

/** Only its status matters today; the fields are pinned for whoever reads it. */
data class HealthCheckInResponse(val forDate: String? = null, val at: String? = null)
