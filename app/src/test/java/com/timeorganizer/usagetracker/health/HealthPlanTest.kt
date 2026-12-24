package com.timeorganizer.usagetracker.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The Health day, what the tile and the widget say about it, and what a tap means. */
class HealthPlanTest {

    private val zone = ZoneId.of("Europe/Bratislava")
    private val day = LocalDate.of(2027, 1, 10)

    /** A wall-clock time on the Health day; an hour below 4 is the night after it. */
    private fun at(hour: Int, minute: Int = 0): Long {
        val date = if (hour < 4) day.plusDays(1) else day
        return LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()
    }

    private fun slot(id: Long, hour: Int, state: String = KeptSlot.NOT_YET, loggedAtMs: Long? = null) =
        KeptSlot(id, hour * 60, state, loggedAtMs)

    private fun kept(vararg medications: KeptMedication, askEnergy: Boolean = false) =
        KeptHealth(day.toString(), medications.toList(), askEnergy, firstUnlockCheckIn = false)

    private val morningPill = KeptMedication(1, listOf(slot(11, 8)), null)
    private val asNeeded = KeptMedication(2, emptyList(), null)

    private fun face(today: KeptHealth?, nowMs: Long, vararg pending: PendingDose) = HealthPlan.face(today, pending.toList(), nowMs, zone)
    private fun tap(today: KeptHealth?, nowMs: Long, vararg pending: PendingDose) = HealthPlan.tap(today, pending.toList(), nowMs, zone)
    private fun widget(today: KeptHealth?, nowMs: Long, vararg pending: PendingDose) = HealthPlan.widget(today, pending.toList(), nowMs, zone)

    // ---- the day ------------------------------------------------------------------------------------------------

    @Test
    fun theDay_turnsAtFour() {
        assertEquals(day, HealthDay.of(at(3, 59), zone))
        assertEquals(day.plusDays(1), HealthDay.of(HealthDay.endMs(day, zone), zone))
        assertEquals(at(4), HealthDay.startMs(day, zone))
        assertTrue("00:30 comes after 23:00", HealthDay.timeMs(day, 30, zone) > HealthDay.timeMs(day, 23 * 60, zone))
    }

    @Test
    fun theDay_turnsAtFourOnTheWallClock_onTheNightTheClockChanges() {
        val changes = LocalDate.of(2027, 3, 28)

        assertEquals(changes, HealthDay.of(HealthDay.startMs(changes, zone), zone))
        assertEquals(changes.minusDays(1), HealthDay.of(HealthDay.startMs(changes, zone) - 1, zone))
        assertEquals(23 * 3_600_000L, HealthDay.endMs(changes.minusDays(1), zone) - HealthDay.startMs(changes.minusDays(1), zone))
    }

    @Test
    fun aKeptAnswer_countsUntil0359_andSaysNothingFrom0400() {
        val taken = kept(KeptMedication(1, listOf(slot(11, 8, KeptSlot.TAKEN, at(8, 12))), at(8, 12)))

        assertEquals(taken, HealthPlan.today(taken, at(3, 59), zone))
        assertNull(HealthPlan.today(taken, HealthDay.endMs(day, zone), zone))
        assertNull(HealthPlan.today(null, at(9), zone))
        assertEquals(MedsFace(false, MedsWords.Nothing), face(null, HealthDay.endMs(day, zone)))
        assertEquals(MedsWords.Nothing, widget(null, HealthDay.endMs(day, zone)))
    }

    // ---- the tile -----------------------------------------------------------------------------------------------

    @Test
    fun anOpenSlot_showsItsTime() = assertEquals(MedsFace(false, MedsWords.Next(at(8))), face(kept(morningPill), at(7)))

    @Test
    fun theEarliestOpenSlotShows_andTheOneAfterMidnightComesLast() {
        val two = KeptMedication(1, listOf(KeptSlot(13, 30, KeptSlot.NOT_YET, null), slot(12, 23)), null)

        assertEquals(MedsWords.Next(at(23)), face(kept(two), at(9)).words)
    }

    @Test
    fun allTaken_isLitWithTheLatestTime() {
        val done = KeptMedication(1, listOf(slot(11, 8, KeptSlot.TAKEN, at(8, 12)), slot(12, 20, KeptSlot.TAKEN, at(20, 5))), at(20, 5))

        assertEquals(MedsFace(true, MedsWords.Taken(at(20, 5))), face(kept(done), at(21)))
    }

    @Test
    fun theEightOClockPill_takenAtTwo_isNotOpenAnyMore() {
        // More than 3 h from its time the server keeps it as an extra dose: the slot stays NotYet and only lastTakenAt says it.
        val late = KeptMedication(1, listOf(slot(11, 8)), at(14))

        assertEquals(MedsFace(true, MedsWords.Taken(at(14))), face(kept(late), at(15)))
    }

    @Test
    fun aDoseBeforeTheSlotsTime_leavesTheSlotOpen() {
        val evening = KeptMedication(1, listOf(slot(11, 8, KeptSlot.TAKEN, at(8, 12)), slot(12, 20)), at(8, 12))

        assertEquals(MedsFace(false, MedsWords.Next(at(20))), face(kept(evening), at(12)))
    }

    @Test
    fun anOlderServer_goesByTheSlotsAlone() {
        val taken = KeptMedication(1, listOf(slot(11, 8, KeptSlot.TAKEN, at(8, 12))), null)

        assertEquals(MedsFace(true, MedsWords.Taken(at(8, 12))), face(kept(taken), at(9)))
    }

    @Test
    fun aSkippedDay_andAnUnknownState_sayNothing() {
        val skipped = KeptMedication(1, listOf(slot(11, 8, KeptSlot.SKIPPED), slot(12, 9, "Later")), null)

        assertEquals(MedsFace(false, MedsWords.Nothing), face(kept(skipped), at(10)))
        assertEquals(MedsFace(false, MedsWords.Nothing), face(kept(), at(10)))
    }

    @Test
    fun anAsNeededDose_neverReadsAsTheMorningPill() {
        val painkiller = asNeeded.copy(lastTakenAtMs = at(10))

        assertEquals(MedsFace(false, MedsWords.Nothing), face(kept(painkiller), at(11)))
        assertEquals(MedsWords.Next(at(8)), face(kept(painkiller, morningPill), at(11)).words)
    }

    @Test
    fun aWaitingDose_saysSo_andCountsAsTaken() {
        val pending = PendingDose(1, at(8, 12))

        assertEquals(MedsFace(true, MedsWords.Waiting), face(kept(morningPill), at(9), pending))
        assertEquals(MedsWords.Waiting, face(null, at(9), pending).words)
    }

    @Test
    fun aWaitingDose_ofYesterday_orOfAMedicationThatIsGone_isntShown() {
        assertEquals(MedsWords.Next(at(8)), face(kept(morningPill), at(9), PendingDose(1, at(8) - 24 * 3_600_000L)).words)
        assertEquals(MedsWords.Next(at(8)), face(kept(morningPill), at(9), PendingDose(99, at(8, 30))).words)
    }

    @Test
    fun theWords() {
        val time = { ms: Long -> "t$ms" }

        assertNull(MedsWords.Nothing.text("wait", time))
        assertEquals("t5", MedsWords.Next(5).text("wait", time))
        assertEquals("t5 ✓", MedsWords.Taken(5).text("wait", time))
        assertEquals("wait", MedsWords.Waiting.text("wait", time))
    }

    // ---- the tap ------------------------------------------------------------------------------------------------

    @Test
    fun oneOpenMedication_isLogged_whateverElseThereIs() {
        val done = KeptMedication(3, listOf(slot(31, 7, KeptSlot.TAKEN, at(7))), at(7))

        assertEquals(MedsTap.Log(1), tap(kept(morningPill, asNeeded, done), at(8)))
        assertEquals("two open times of one medication are still one", MedsTap.Log(1), tap(kept(morningPill.copy(slots = listOf(slot(11, 8), slot(12, 20)))), at(8)))
    }

    @Test
    fun moreOpen_asks() = assertEquals(MedsTap.Pick, tap(kept(morningPill, morningPill.copy(id = 5)), at(8)))

    @Test
    fun nothingKnown_asks() {
        assertEquals(MedsTap.Pick, tap(null, at(8)))
        assertEquals(MedsTap.Pick, tap(kept(), at(8)))
    }

    @Test
    fun nothingOpen_theOnlyMedicationGoesToTheServer_whichSaysAlreadyTaken() {
        val done = KeptMedication(1, listOf(slot(11, 8, KeptSlot.TAKEN, at(8, 12))), at(8, 12))

        assertEquals(MedsTap.Log(1), tap(kept(done), at(9)))
        assertEquals(MedsTap.Pick, tap(kept(done, asNeeded), at(9)))
    }

    @Test
    fun anAsNeededOne_isNeverLoggedByOneTap() = assertEquals(MedsTap.Pick, tap(kept(asNeeded), at(9)))

    @Test
    fun aSecondTap_whileTheFirstWaits_doesntPickTheOtherMedicationSilently() {
        // Pill 1 waits to be sent; the only open one left is pill 5: that is what "log it at once" means.
        assertEquals(MedsTap.Log(5), tap(kept(morningPill, morningPill.copy(id = 5)), at(9), PendingDose(1, at(8, 30))))
    }

    // ---- the widget ---------------------------------------------------------------------------------------------

    private val twice = KeptMedication(1, listOf(slot(11, 8, KeptSlot.TAKEN, at(8, 12)), slot(12, 20)), at(8, 12))

    @Test
    fun aDose_showsForAnHour_thenTheNextSlot() {
        assertEquals(MedsWords.Taken(at(8, 12)), widget(kept(twice), at(9, 11)))
        assertEquals(MedsWords.Next(at(20)), widget(kept(twice), at(9, 12)))
        assertTrue(at(9, 12) in HealthPlan.widgetChangesMs(kept(twice), emptyList(), at(9), zone))
    }

    @Test
    fun afterTheLastDose_theLineGoes() {
        val done = KeptMedication(1, listOf(slot(11, 8, KeptSlot.TAKEN, at(8, 12))), at(8, 12))

        assertEquals(MedsWords.Nothing, widget(kept(done), at(10)))
    }

    @Test
    fun aSlotWhoseTimeHasCome_beatsTheDoseJustTaken() {
        val other = KeptMedication(5, listOf(slot(51, 9)), null)

        assertEquals(MedsWords.Taken(at(8, 12)), widget(kept(twice, other), at(8, 59)))
        assertEquals(MedsWords.Next(at(9)), widget(kept(twice, other), at(9)))
    }

    @Test
    fun theWidget_staysEmpty_onAStaleDay_evenWithADoseWaiting() =
        assertEquals(MedsWords.Nothing, widget(null, at(9), PendingDose(1, at(8, 30))))

    @Test
    fun theWidget_looksAgain_atSlotsAndAtFour() {
        assertEquals(setOf(at(8), HealthDay.endMs(day, zone)), HealthPlan.widgetChangesMs(kept(morningPill), emptyList(), at(7), zone).toSet())
        assertEquals(emptyList<Long>(), HealthPlan.widgetChangesMs(null, emptyList(), at(7), zone))
    }

    // ---- the energy row -----------------------------------------------------------------------------------------

    @Test
    fun energyIsAsked_untilACheckInIsMade_hereOrAnywhere() {
        val asking = kept(askEnergy = true)

        assertTrue(HealthPlan.asksEnergy(asking, emptyList(), at(9), zone))
        assertFalse(HealthPlan.asksEnergy(asking, listOf(at(8)), at(9), zone))
        assertTrue("yesterday's, still waiting", HealthPlan.asksEnergy(asking, listOf(at(8) - 24 * 3_600_000L), at(9), zone))
        assertFalse(HealthPlan.asksEnergy(kept(), emptyList(), at(9), zone))
        assertFalse(HealthPlan.asksEnergy(null, emptyList(), at(9), zone))
    }

    // ---- what the server just took ------------------------------------------------------------------------------

    @Test
    fun aLoggedDose_isLaidOverTheKeptDay() {
        val inSlot = kept(morningPill, asNeeded).withDose(1, 11, at(8, 12))
        val extra = kept(morningPill).withDose(1, null, at(14))

        assertEquals(KeptSlot(11, 480, KeptSlot.TAKEN, at(8, 12)), inSlot.medications[0].slots.single())
        assertEquals(asNeeded, inSlot.medications[1])
        assertEquals(MedsFace(true, MedsWords.Taken(at(14))), face(extra, at(15)))
        assertFalse(kept(askEnergy = true).withCheckIn().askEnergy)
    }
}
