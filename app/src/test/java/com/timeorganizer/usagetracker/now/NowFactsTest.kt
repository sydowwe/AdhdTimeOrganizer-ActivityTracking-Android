package com.timeorganizer.usagetracker.now

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.timeorganizer.usagetracker.data.api.dto.TrackerNowResponse
import com.timeorganizer.usagetracker.review.ReviewText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `/now` through the app's DTOs and [NowFacts], from the `now` entry of the shared wire sample (the server's
 * `AndroidTrackerWireSampleTests` checks its live route against the same file). A renamed field reads as absent: a
 * desk that is never idle, a block that is never planned, and no break would ever start.
 */
class NowFactsTest {

    private val gson = Gson()

    private val samples: JsonObject by lazy {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("AndroidTrackerWire.samples.json")) {
            "AndroidTrackerWire.samples.json is missing from src/test/resources"
        }
        stream.reader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject }
    }

    private fun parse(json: String) = NowFacts.from(gson.fromJson(json, TrackerNowResponse::class.java))

    @Test
    fun theNowSample_readsEveryPartTheNudgesUse() {
        val facts = NowFacts.from(gson.fromJson(samples["now"], TrackerNowResponse::class.java))

        assertFalse(facts.silent)
        assertEquals(
            listOf(
                NowBlock(7, "Thesis", ms("2026-10-18T09:00:00Z"), ms("2026-10-18T11:30:00Z"), inProgress = true, activityId = 12,
                    isCritical = true, lastStopNote = "section 3.2")
            ),
            facts.current
        )
        assertEquals(
            NowBlock(8, "Email", ms("2026-10-18T11:30:00Z"), ms("2026-10-18T12:00:00Z"), inProgress = false, activityId = 15,
                isOptional = true),
            facts.next
        )
        assertEquals(ms("2026-10-18T10:04:00Z"), facts.deskLastActiveMs)
        assertTrue(facts.deskIdle)
        assertEquals(DeskWork("Thesis", onPlan = true), facts.deskWork)
        assertEquals(setOf("com.instagram.android", "com.reddit.frontpage"), facts.distractionPackages)
        assertEquals(false, facts.timerRunning)
        assertEquals(ms("2026-10-19T06:00:00Z"), facts.nextWakeUpMs)
        assertEquals(DeskBreak(ms("2026-10-18T10:04:30Z"), ms("2026-10-18T10:14:30Z"), isOver = false), facts.deskBreak)
    }

    /**
     * Desktop prompt 10: a server or desktop tracker from before it has no break to hand over, and an unreadable instant is no
     * break — the phone then guesses the length, as before.
     */
    @Test
    fun aDeskWithoutAStartedBreak_hasNone() {
        assertNull(parse("""{"desktop":{"lastActiveAt":null,"isIdle":true,"recent":[]}}""").deskBreak)
        assertNull(parse("""{"desktop":{"isIdle":true,"plannedBreak":{"startedAt":"soon","plannedEndAt":"2026-10-18T10:14:30Z","isOver":false}}}""").deskBreak)
        assertEquals(true, parse("""{"desktop":{"isIdle":true,"plannedBreak":{"startedAt":"2026-10-18T10:04:30Z","plannedEndAt":"2026-10-18T10:14:30Z","isOver":true}}}""").deskBreak?.isOver)
    }

    /** Prompt 17: a server from before it says no morning; "until morning" then falls back to the last heard, or 07:00. */
    @Test
    fun aServerFromBeforePause_hasNoMorning() {
        assertNull(parse("""{"timerRunning":false}""").nextWakeUpMs)
        assertNull(parse("""{"nextWakeUpAt":"tomorrow"}""").nextWakeUpMs)
    }

    /** Deploy order: the phone may meet a server from before prompt 10. Its blocks are of no importance, its timer unknown. */
    @Test
    fun aServerFromBeforeTheStartRamp_readsAsNoImportance_andATimerUnknown() {
        val facts = parse(
            """{"plan":{"current":[{"plannerTaskId":1,"activityId":2,"activityName":"X","startsAt":"2026-10-18T09:00:00Z","endsAt":"2026-10-18T10:00:00Z","inProgress":false}]}}"""
        )

        val block = facts.current.single()
        assertFalse(block.isOptional)
        assertFalse(block.isCritical)
        assertNull("absent is unknown, never \"no timer\"", facts.timerRunning)
        assertNull("a server from before the stop notes (2026-11-29) has none", block.lastStopNote)
    }

    /** Prompt 33: a blank note is no note, so the ramp never leads with "Last time: ". */
    @Test
    fun aBlankStopNote_isNone() {
        val facts = parse(
            """{"plan":{"current":[{"plannerTaskId":1,"activityId":2,"activityName":"X","startsAt":"2026-10-18T09:00:00Z","endsAt":"2026-10-18T10:00:00Z","inProgress":false,"lastStopNote":"  "}]}}"""
        )

        assertNull(facts.current.single().lastStopNote)
    }

    @Test
    fun aBlockWithoutAnActivity_hasNone_andAnUnreadableNextIsNoNext() {
        val facts = parse(
            """{"plan":{"current":[{"plannerTaskId":1,"activityName":"X","startsAt":"2026-10-18T09:00:00Z","endsAt":"2026-10-18T10:00:00Z","inProgress":false}],
              "next":{"plannerTaskId":2,"activityId":3,"activityName":"Y","startsAt":"later","endsAt":null,"inProgress":false}}}"""
        )

        assertNull("a missing id reads as 0 through Gson, and 0 is no activity", facts.current.single().activityId)
        assertNull(facts.next)
    }

    @Test
    fun anySilentReason_isSilence_oneThePhoneDoesNotKnowIncluded() {
        assertTrue(parse("""{"silentReason":"QuietHours"}""").silent)
        assertTrue(parse("""{"silentReason":"SomethingNew"}""").silent)
    }

    @Test
    fun ignoredAndUnmappedDeskTime_isNoWork_theBusiestNamedSliceIs() {
        val facts = parse(
            """{"desktop":{"lastActiveAt":"2026-10-18T10:04:00Z","isIdle":true,"recent":[
              {"target":"Ignored","name":null,"activeSeconds":200,"onPlan":null},
              {"target":null,"name":null,"activeSeconds":100,"onPlan":null},
              {"target":"RoleOrCategory","name":"Leisure · Video","activeSeconds":50,"onPlan":false}]}}"""
        )

        assertEquals(DeskWork("Leisure · Video", onPlan = false), facts.deskWork)
    }

    @Test
    fun whatCannotBeRead_isAbsent_neverAGuess() {
        val facts = parse("""{"plan":{"current":[{"plannerTaskId":1,"activityId":2,"activityName":"X","startsAt":"soon","endsAt":null,"inProgress":false}]}}""")

        assertTrue("an unreadable block is no plan", facts.current.isEmpty())
        assertNull(facts.deskLastActiveMs)
        assertTrue("no desk part is an idle desk with nothing to come back to", facts.deskIdle)
        assertNull(facts.deskWork)
    }

    private fun ms(instant: String) = ReviewText.instantMs(instant)!!
}
