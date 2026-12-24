package com.timeorganizer.usagetracker.health

import com.google.gson.Gson
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.timeorganizer.usagetracker.data.api.dto.DoseSlot
import com.timeorganizer.usagetracker.data.api.dto.HealthCheckInResponse
import com.timeorganizer.usagetracker.data.api.dto.HealthDoseRequest
import com.timeorganizer.usagetracker.data.api.dto.HealthDoseResponse
import com.timeorganizer.usagetracker.data.api.dto.HealthTodayResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The Health routes' half of `AndroidTrackerWire.samples.json` (`WireSampleTest` has the rest), read and written with the app's Gson. */
class HealthWireTest {

    private val gson = Gson()

    private val samples: JsonObject by lazy {
        checkNotNull(javaClass.classLoader?.getResourceAsStream("AndroidTrackerWire.samples.json"))
            .reader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject }
    }

    private val today: HealthTodayResponse get() = gson.fromJson(samples["healthToday"], HealthTodayResponse::class.java)
    private val takenMs = ms("2027-01-10T07:12:00Z")

    private fun ms(instant: String) = Instant.parse(instant).toEpochMilli()

    private fun row(another: Boolean = false) =
        PendingDoseEntity("6f1c2a34-5b7d-4e8f-9a01-23456789abcd", 3, another, takenMs, HealthSource.TILE.wire)

    // ---- Today --------------------------------------------------------------------------------------------------

    @Test
    fun today_isKeptWithEverythingButTheNames() {
        val kept = KeptHealth.from(today)!!

        assertEquals(
            KeptHealth(
                day = "2027-01-10",
                medications = listOf(
                    KeptMedication(4, emptyList(), null),
                    KeptMedication(
                        3,
                        listOf(KeptSlot(21, 480, KeptSlot.TAKEN, takenMs), KeptSlot(22, 1230, KeptSlot.NOT_YET, null)),
                        takenMs
                    )
                ),
                askEnergy = true,
                firstUnlockCheckIn = false
            ),
            kept
        )
    }

    @Test
    fun aNameIsNeverInWhatIsStored() {
        val stored = KeptHealth.write(KeptHealth.from(today)!!)

        assertFalse(stored, stored.contains("Ibuprofen") || stored.contains("Morning pill"))
        assertEquals(KeptHealth.from(today), KeptHealth.read(stored))
    }

    @Test
    fun aStoredDayMissingAPart_readsAsNone() {
        for (broken in listOf("", "nonsense", "{}", """{"day":"2027-01-10"}""", """{"day":"2027-01-10","medications":[{"id":1}]}""")) {
            assertNull(broken, KeptHealth.read(broken))
        }
    }

    @Test
    fun whatIsLoggedByAccident_saysNothing() {
        val texts = listOf(today, today.medications!!.first()!!, HealthWire.dose(row())).map { it.toString() }

        assertTrue(texts.toString(), texts.none { it.contains("Ibuprofen") || it.contains("Morning") || it.contains("07:12") })
    }

    @Test
    fun anOlderServersAnswer_withoutLastTakenAt_andHalfASlot_stillReads() {
        val older = gson.fromJson(
            """{"day":"2027-01-10","medications":[{"id":3,"slots":[{"id":21,"timeOfDay":{"hours":8,"minutes":0},"state":"NotYet"},
                {"id":22,"state":"NotYet"},null]},{"name":"no id"},null]}""",
            HealthTodayResponse::class.java
        )

        assertEquals(
            KeptHealth("2027-01-10", listOf(KeptMedication(3, listOf(KeptSlot(21, 480, "NotYet", null)), null)), false, false),
            KeptHealth.from(older)
        )
    }

    @Test
    fun anAnswerWithNoReadableDay_isNotKept() {
        assertNull(KeptHealth.from(HealthTodayResponse()))
        assertNull(KeptHealth.from(HealthTodayResponse(day = "today")))
    }

    // ---- the dose -----------------------------------------------------------------------------------------------

    @Test
    fun theDoseSample_isWhatTheAppWrites() {
        val request = HealthWire.dose(row()).copy(slot = DoseSlot.Of(21))

        assertEquals(samples["healthDoseRequest"], JsonParser.parseString(gson.toJson(request)))
    }

    @Test
    fun aTap_leavesTheSlotOut_andLogAnotherWritesNull() {
        val tap = JsonParser.parseString(gson.toJson(HealthWire.dose(row()))).asJsonObject
        val another = JsonParser.parseString(gson.toJson(HealthWire.dose(row(another = true)))).asJsonObject

        assertFalse("the server picks only when the field isn't there", tap.has("slotId"))
        assertTrue("another dose on purpose is a written null", another.has("slotId"))
        assertEquals(JsonNull.INSTANCE, another["slotId"])
    }

    @Test
    fun aRetry_isTheSameRequest() {
        assertEquals(gson.toJson(HealthWire.dose(row())), gson.toJson(HealthWire.dose(row())))
        assertEquals("2027-01-10T07:12:00Z", HealthWire.instant(takenMs))
    }

    @Test
    fun theAnswers_sayWhichDoseStands() {
        val logged = gson.fromJson(samples["healthDoseLogged"], HealthDoseResponse::class.java)
        val already = gson.fromJson(samples["healthDoseAlready"], HealthDoseResponse::class.java)

        assertEquals(HealthWire.Answered(already = false, slotId = 21, atMs = takenMs), HealthWire.answered(logged, row()))
        assertEquals(HealthWire.Answered(already = true, slotId = 21, atMs = takenMs), HealthWire.answered(already, row()))
    }

    @Test
    fun anEmptyOrUnknownAnswer_isADoseTakenWhenTapped() {
        assertEquals(HealthWire.Answered(false, null, takenMs), HealthWire.answered(null, row()))
        assertEquals(HealthWire.Answered(false, null, takenMs), HealthWire.answered(HealthDoseResponse(outcome = "New"), row()))
    }

    // ---- the check-in -------------------------------------------------------------------------------------------

    @Test
    fun theCheckInSample_isWhatTheAppWrites() {
        val row = PendingCheckInEntity(
            "0b9d8c7e-1f2a-4b3c-8d4e-5f60718293a4", 4, 2, ms("2027-01-10T09:00:00Z"), HealthSource.QUESTION.wire
        )

        assertEquals(samples["healthCheckInRequest"], JsonParser.parseString(gson.toJson(HealthWire.checkIn(row))))
        assertFalse(JsonParser.parseString(gson.toJson(HealthWire.checkIn(row.copy(mood = null)))).asJsonObject.has("mood"))
    }

    @Test
    fun theCheckedInSample_reads() {
        assertEquals(
            HealthCheckInResponse("2027-01-10", "2027-01-10T09:00:00Z"),
            gson.fromJson(samples["healthCheckedIn"], HealthCheckInResponse::class.java)
        )
    }

    @Test
    fun theSourceNames_areTheServers() {
        assertEquals(listOf("AndroidTile", "AndroidWidget", "AndroidPrompt"), HealthSource.entries.map { it.wire })
        HealthSource.entries.forEach { assertEquals(it, HealthSource.of(it.wire)) }
    }

    @Test
    fun theStatusWord_isTheServers() = assertEquals("Taken", HealthDoseRequest.TAKEN)
}
