package com.timeorganizer.usagetracker.today

import com.timeorganizer.usagetracker.now.NextAction
import com.timeorganizer.usagetracker.now.NextActions
import com.timeorganizer.usagetracker.now.NowBlock
import com.timeorganizer.usagetracker.now.NowFacts
import com.timeorganizer.usagetracker.pause.PauseRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the widget keeps from `/now`, what its line says, and when it has to look again (prompts 19 and 43). */
class WidgetPlanTest {

    private val thesis = KeptBlock("Thesis", 100, 200)
    private val gym = KeptBlock("Gym", 300, 400)
    private val nextDay = 10_000L

    private fun facts(current: List<NowBlock>, next: NowBlock? = null) = NowFacts(
        silent = false,
        current = current,
        deskLastActiveMs = null,
        deskIdle = true,
        deskWork = null,
        distractionPackages = emptySet(),
        next = next
    )

    private fun block(name: String, startMs: Long, endMs: Long) = NowBlock(1, name, startMs, endMs, inProgress = false)

    // ---- keep ---------------------------------------------------------------------------------------------------

    @Test
    fun keep_takesTheCurrentBlocksAndTheNext() {
        val kept = WidgetPlan.keep(facts(listOf(block("Thesis", 100, 200)), next = block("Gym", 300, 400)))

        assertEquals(listOf(thesis, gym), kept)
    }

    @Test
    fun keep_withNoPlan_isEmpty() {
        assertEquals(emptyList<KeptBlock>(), WidgetPlan.keep(facts(emptyList())))
    }

    @Test
    fun keep_dropsABlockWithNoName() {
        assertEquals(listOf(gym), WidgetPlan.keep(facts(listOf(block(" ", 100, 200)), next = block("Gym", 300, 400))))
    }

    // ---- current ------------------------------------------------------------------------------------------------

    @Test
    fun current_isTheBlockCoveringNow() {
        assertEquals(thesis, WidgetPlan.current(listOf(thesis, gym), 150))
    }

    @Test
    fun current_startsAtTheBlocksStart() {
        assertEquals(gym, WidgetPlan.current(listOf(thesis, gym), 300))
    }

    @Test
    fun current_isGoneAtTheBlocksEnd() {
        assertNull(WidgetPlan.current(listOf(thesis, gym), 200))
    }

    @Test
    fun current_ofOverlappingBlocks_isTheEarliest() {
        val late = KeptBlock("Call", 150, 180)

        assertEquals(thesis, WidgetPlan.current(listOf(late, thesis), 160))
    }

    @Test
    fun current_ofNothingKept_isNull() {
        assertNull(WidgetPlan.current(emptyList(), 150))
    }

    // ---- the to-do that fits now (prompt 43) --------------------------------------------------------------------

    private val minute = 60_000L
    private val insurer = NextAction(1, 2, "Call the insurer", estimateMinutes = 15)
    private val shelf = NextAction(3, 2, "Fix the shelf")

    private fun suggesting(freeUntilMs: Long?, vararg items: NextAction, timerRunning: Boolean? = false) =
        facts(emptyList()).copy(nextActions = NextActions(freeUntilMs, items.toList()), timerRunning = timerRunning)

    @Test
    fun keepNext_isTheFirstOnly_untilItsEstimateNoLongerFits() {
        assertEquals(
            KeptNextAction("Call the insurer", 45 * minute),
            WidgetPlan.keepNext(suggesting(60 * minute, insurer, shelf), nextDayStartMs = 600 * minute)
        )
    }

    @Test
    fun keepNext_withoutAnEstimate_lastsUntilTheFreeTimeEnds() {
        assertEquals(
            KeptNextAction("Fix the shelf", 60 * minute),
            WidgetPlan.keepNext(suggesting(60 * minute, shelf), nextDayStartMs = 600 * minute)
        )
    }

    @Test
    fun keepNext_inOpenEndedTime_lastsUntilMidnight() {
        assertEquals(
            KeptNextAction("Call the insurer", 600 * minute),
            WidgetPlan.keepNext(suggesting(null, insurer), nextDayStartMs = 600 * minute)
        )
    }

    @Test
    fun keepNext_withNothingToOffer_orATimerRunning_isNone() {
        assertNull(WidgetPlan.keepNext(facts(emptyList()), nextDay))
        assertNull(WidgetPlan.keepNext(suggesting(null, insurer, timerRunning = true), nextDay))
    }

    // ---- line ---------------------------------------------------------------------------------------------------

    private val fits = KeptNextAction("Call the insurer", 300)

    @Test
    fun line_firstMatchWins() {
        val pause = PauseRange(120, 170)

        assertEquals(WidgetLine.NoUsageAccess, WidgetPlan.line(false, pause, listOf(thesis), fits, 150))
        assertEquals(WidgetLine.Paused(pause), WidgetPlan.line(true, pause, listOf(thesis), fits, 150))
        assertEquals(WidgetLine.BlockNow(thesis), WidgetPlan.line(true, null, listOf(thesis), fits, 150))
        assertEquals(WidgetLine.FitsNow("Call the insurer"), WidgetPlan.line(true, null, listOf(thesis), fits, 250))
        assertNull(WidgetPlan.line(true, null, listOf(thesis), null, 250))
    }

    @Test
    fun line_theToDoIsGoneAtItsEnd_andAStartingBlockWinsOverIt() {
        assertNull(WidgetPlan.line(true, null, emptyList(), fits, 300))
        assertEquals(WidgetLine.BlockNow(gym), WidgetPlan.line(true, null, listOf(gym), fits.copy(untilMs = 900), 300))
    }

    // ---- next refresh -------------------------------------------------------------------------------------------

    private fun refresh(blocks: List<KeptBlock>, nowMs: Long, next: KeptNextAction? = null, pause: PauseRange? = null) =
        WidgetPlan.nextRefreshMs(blocks, next, pause, nextDay, nowMs)

    @Test
    fun nextRefresh_isTheBlocksEnd() {
        assertEquals(200L, refresh(listOf(thesis, gym), 150))
    }

    @Test
    fun nextRefresh_betweenBlocks_isTheNextStart() {
        assertEquals(300L, refresh(listOf(thesis, gym), 250))
    }

    @Test
    fun nextRefresh_atABoundary_isTheOneAfterIt() {
        assertEquals(300L, refresh(listOf(thesis, gym), 200))
    }

    @Test
    fun nextRefresh_afterEveryBlock_isMidnight() {
        assertEquals(nextDay, refresh(listOf(thesis, gym), 500))
    }

    @Test
    fun nextRefresh_withNothingKept_isMidnight() {
        assertEquals(nextDay, refresh(emptyList(), 500))
    }

    @Test
    fun nextRefresh_aPausesEndComesFirst() {
        assertEquals(170L, refresh(listOf(thesis), 150, pause = PauseRange(120, 170)))
    }

    @Test
    fun nextRefresh_aPauseUntilResumedHasNoEnd() {
        assertEquals(nextDay, refresh(emptyList(), 150, pause = PauseRange(120, PauseRange.UNTIL_RESUMED)))
    }

    @Test
    fun nextRefresh_isTheMomentTheToDoStopsFitting() {
        assertEquals(280L, refresh(listOf(gym), 250, next = fits.copy(untilMs = 280)))
        assertEquals("one past its end asks for nothing", 300L, refresh(listOf(gym), 285, next = fits.copy(untilMs = 280)))
    }

    @Test
    fun nextRefresh_isAHealthRowsMoment_whenThatComesFirst() {
        fun withHealth(nowMs: Long) = WidgetPlan.nextRefreshMs(listOf(gym), null, null, nextDay, nowMs, healthMs = listOf(260, 500))

        assertEquals(260L, withHealth(250))
        assertEquals("one that has passed asks for nothing", 300L, withHealth(260))
    }
}
