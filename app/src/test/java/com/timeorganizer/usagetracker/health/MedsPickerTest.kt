package com.timeorganizer.usagetracker.health

import com.timeorganizer.usagetracker.data.api.dto.HealthMedicationDto
import com.timeorganizer.usagetracker.data.api.dto.HealthSlotDto
import com.timeorganizer.usagetracker.data.api.dto.HealthTodayResponse
import com.timeorganizer.usagetracker.data.api.dto.HoursMinutesDto
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** The picker's rows. */
class MedsPickerTest {

    private val words = MedsRowWords(logOne = "Log one", skipped = { "$it skipped" }, lastTaken = { "Last taken $it" })

    private fun rows(vararg medications: HealthMedicationDto?) = MedsPicker.rows(
        HealthTodayResponse(day = "2027-01-10", medications = medications.toList()), words,
        timeOfDay = { it.toString() },
        time = { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalTime().toString() }
    )

    @Test
    fun aRow_hasItsTimes_whatBecameOfThem_andTheLastDose() {
        val pill = HealthMedicationDto(
            3, "Pill",
            listOf(
                HealthSlotDto(1, HoursMinutesDto(8, 0), "Taken", "2027-01-10T08:12:00Z"),
                HealthSlotDto(2, HoursMinutesDto(14, 0), "Skipped"),
                HealthSlotDto(3, HoursMinutesDto(20, 30), "NotYet")
            ),
            "2027-01-10T08:12:00Z"
        )

        assertEquals(listOf(MedsRow(3, "Pill", "08:00 ✓ · 14:00 skipped · 20:30\nLast taken 08:12")), rows(pill))
    }

    @Test
    fun oneWithNoTimeToday_saysLogOne() = assertEquals(
        listOf(MedsRow(4, "Painkiller", "Log one"), MedsRow(5, "–", "Log one\nLast taken 09:00")),
        rows(HealthMedicationDto(4, "Painkiller"), HealthMedicationDto(5, " ", emptyList(), "2027-01-10T09:00:00Z"), HealthMedicationDto(name = "no id"), null)
    )
}
