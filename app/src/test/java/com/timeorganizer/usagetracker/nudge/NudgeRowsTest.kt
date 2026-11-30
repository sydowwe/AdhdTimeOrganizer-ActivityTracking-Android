package com.timeorganizer.usagetracker.nudge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NudgeRowsTest {

    private val minute = 60_000L
    private val post = 1_000 * minute

    private fun row(
        kind: NudgeKind = NudgeKind.DRIFT,
        answer: NudgeAnswer? = null,
        plannerTaskId: Long? = 7,
        settled: Boolean = false
    ) = NudgeEntity(
        kind = kind.name, postedMs = post, answer = answer?.name, untilMs = post + 3 * minute, settled = settled,
        plannerTaskId = plannerTaskId
    )

    @Test
    fun aPostWithinTheHourAfterFiveMore_ofTheSameBlock_isARepeat() {
        val previous = row(answer = NudgeAnswer.FIVE_MORE)
        assertTrue(NudgeRows.isRepeat(previous, NudgeKind.DRIFT, 7, post + 5 * minute))
        assertTrue(NudgeRows.isRepeat(previous, NudgeKind.DRIFT, 7, post + NudgeRows.REPEAT_WITHIN_MS))
        assertFalse("past the hour", NudgeRows.isRepeat(previous, NudgeKind.DRIFT, 7, post + NudgeRows.REPEAT_WITHIN_MS + 1))
        assertFalse("another block", NudgeRows.isRepeat(previous, NudgeKind.DRIFT, 8, post + 5 * minute))
        assertFalse("another kind", NudgeRows.isRepeat(previous, NudgeKind.BREAK, 7, post + 5 * minute))
    }

    @Test
    fun theRampsInTwoMin_asksAgainToo_aBreakHasNoBlock() {
        assertTrue(NudgeRows.isRepeat(row(NudgeKind.RAMP, NudgeAnswer.IN_TWO_MIN), NudgeKind.RAMP, 7, post + 2 * minute))
        assertTrue(NudgeRows.isRepeat(row(NudgeKind.BREAK, NudgeAnswer.FIVE_MORE, null), NudgeKind.BREAK, null, post + 5 * minute))
    }

    @Test
    fun anyOtherAnswer_orNoneYet_orNoPreviousRow_isNotARepeat() {
        assertFalse(NudgeRows.isRepeat(row(answer = NudgeAnswer.BACK_TO_IT), NudgeKind.DRIFT, 7, post + minute))
        assertFalse(NudgeRows.isRepeat(row(answer = NudgeAnswer.SWIPED), NudgeKind.DRIFT, 7, post + minute))
        assertFalse(NudgeRows.isRepeat(row(answer = null), NudgeKind.DRIFT, 7, post + minute))
        assertFalse(NudgeRows.isRepeat(null, NudgeKind.DRIFT, 7, post + minute))
    }

    @Test
    fun theFirstAnswerStands() {
        val answered = NudgeRows.answered(row(), NudgeAnswer.FIVE_MORE, post + minute)!!
        assertEquals(NudgeAnswer.FIVE_MORE.name, answered.answer)
        assertEquals(post + minute, answered.answeredMs)

        assertNull("a swipe after it changes nothing", NudgeRows.answered(answered, NudgeAnswer.SWIPED, post + 2 * minute))
    }

    @Test
    fun aRowIsReady_onlyAnsweredSettledAndUnsent() {
        assertTrue(NudgeRows.ready(row(answer = NudgeAnswer.BACK_TO_IT, settled = true)))
        assertFalse(NudgeRows.ready(row(answer = NudgeAnswer.BACK_TO_IT, settled = false)))
        assertFalse(NudgeRows.ready(row(answer = null, settled = true)))
        assertFalse(NudgeRows.ready(row(answer = NudgeAnswer.BACK_TO_IT, settled = true).copy(sentAtMs = post)))
    }

    @Test
    fun aRowNothingWasHeardAbout_isLetGoAfter36Hours_withNoneAndNoOutcome() {
        val open = row()
        assertNull(NudgeRows.lapsed(open, post + NudgeRows.MAX_OPEN_MS))

        val lapsed = NudgeRows.lapsed(open, post + NudgeRows.MAX_OPEN_MS + 1)!!
        assertEquals(NudgeAnswer.NONE.name, lapsed.answer)
        assertTrue(lapsed.settled)
        assertNull(lapsed.outcome)
        assertTrue(NudgeRows.ready(lapsed))
    }

    @Test
    fun aLapsedRow_keepsTheAnswerItHad() {
        val lapsed = NudgeRows.lapsed(row(answer = NudgeAnswer.BACK_TO_IT), post + NudgeRows.MAX_OPEN_MS + 1)!!
        assertEquals(NudgeAnswer.BACK_TO_IT.name, lapsed.answer)
    }

    @Test
    fun theCountedApps_roundTrip_sortedOnce_withoutBlanksOrCommas() {
        val joined = NudgeRows.joinPackages(listOf("com.b", "com.a", "com.b", " ", "bad,name"))
        assertEquals("com.a,com.b", joined)
        assertEquals(setOf("com.a", "com.b"), NudgeRows.splitPackages(joined))
        assertNull(NudgeRows.joinPackages(emptyList()))
        assertEquals(emptySet<String>(), NudgeRows.splitPackages(null))
    }

    @Test
    fun aNameThisBuildDoesntKnow_readsAsNull() {
        assertNull(NudgeRows.kindOf(row().copy(kind = "NAG")))
        assertNull(NudgeRows.answerOf(row().copy(answer = "SHRUG")))
        assertNull(NudgeRows.resultOf(row().copy(outcome = "WANDERED")))
    }
}
