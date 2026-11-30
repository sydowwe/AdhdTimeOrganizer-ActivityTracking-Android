package com.timeorganizer.usagetracker.watch

import com.timeorganizer.usagetracker.now.NowBlock
import com.timeorganizer.usagetracker.now.NowFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchNotificationTextTest {

    private val min = 60_000L
    private val now = 1_000 * min
    private val watchUntil = now + 30 * min

    private fun block(id: Long, start: Long, end: Long, inProgress: Boolean = false, name: String = "Block $id") =
        CountdownBlock(id, name, start, end, inProgress)

    // --- the line ---

    @Test
    fun noBlock_saysTheWatchAsBefore() {
        assertEquals(WatchLine.Watch(watchUntil), WatchNotificationText.line(emptyList(), watchUntil, now))
        assertEquals(
            WatchLine.Watch(ForegroundWatcher.INDEFINITELY),
            WatchNotificationText.line(emptyList(), ForegroundWatcher.INDEFINITELY, now)
        )
    }

    @Test
    fun oneBlockCoveringNow_isCountedDownToItsEnd_startedOrNot() {
        val thesis = block(7, now - 40 * min, now + 23 * min, name = "Thesis")

        assertEquals(WatchLine.Block(7, "Thesis", now + 23 * min), WatchNotificationText.line(listOf(thesis), watchUntil, now))
        assertEquals(
            WatchLine.Block(7, "Thesis", now + 23 * min),
            WatchNotificationText.line(listOf(thesis.copy(inProgress = true)), watchUntil, now)
        )
    }

    @Test
    fun aBlockNotYetStartedOrAlreadyOver_isNoBlock() {
        val later = block(1, now + 5 * min, now + 60 * min)
        val over = block(2, now - 60 * min, now)

        assertEquals(WatchLine.Watch(watchUntil), WatchNotificationText.line(listOf(later, over), watchUntil, now))
    }

    @Test
    fun twoOverlapping_theStartedOneWins_elseTheOneEndingFirst() {
        val long = block(1, now - 30 * min, now + 60 * min)
        val short = block(2, now - 10 * min, now + 20 * min)

        assertEquals(2L, (WatchNotificationText.line(listOf(long, short), watchUntil, now) as WatchLine.Block).plannerTaskId)
        assertEquals(
            1L,
            (WatchNotificationText.line(listOf(long.copy(inProgress = true), short), watchUntil, now) as WatchLine.Block).plannerTaskId
        )
    }

    @Test
    fun aBlankName_readsAsAPlannedBlock() {
        assertNull((WatchNotificationText.line(listOf(block(1, now, now + min, name = "  ")), watchUntil, now) as WatchLine.Block).name)
    }

    // --- when to look again ---

    @Test
    fun aBlockThatEndsWhileShown_isLookedAtAgainAtItsEnd_thenReadsAsTheWatch() {
        val blocks = listOf(block(1, now - 10 * min, now + 5 * min), block(2, now + 15 * min, now + 45 * min))

        assertEquals(now + 5 * min, WatchNotificationText.nextChangeMs(blocks, now))
        assertEquals(WatchLine.Watch(watchUntil), WatchNotificationText.line(blocks, watchUntil, now + 5 * min))
        // The next block's start is the next change, and it is counted down from there.
        assertEquals(now + 15 * min, WatchNotificationText.nextChangeMs(blocks, now + 5 * min))
        assertEquals(2L, (WatchNotificationText.line(blocks, watchUntil, now + 15 * min) as WatchLine.Block).plannerTaskId)
        assertNull(WatchNotificationText.nextChangeMs(blocks, now + 45 * min))
    }

    // --- what is kept from /now ---

    @Test
    fun keep_takesTheBlocksCoveringNowAndTheNext_butNothingWhileSilent() {
        val facts = NowFacts(
            silent = false,
            current = listOf(NowBlock(7, "Thesis", now - min, now + min, inProgress = true)),
            deskLastActiveMs = null,
            deskIdle = true,
            deskWork = null,
            distractionPackages = emptySet(),
            next = NowBlock(8, "Email", now + 2 * min, now + 3 * min, inProgress = false)
        )

        assertEquals(
            listOf(CountdownBlock(7, "Thesis", now - min, now + min, true), CountdownBlock(8, "Email", now + 2 * min, now + 3 * min, false)),
            WatchNotificationText.keep(facts)
        )
        assertEquals(emptyList<CountdownBlock>(), WatchNotificationText.keep(facts.copy(silent = true)))
    }

    // --- posting, and a swipe ---

    @Test
    fun theFirstLine_isPosted_andAnUnchangedOneNever() {
        val line = WatchLine.Block(7, "Thesis", now + 23 * min)

        assertTrue(WatchNotificationText.shouldPost(null, line, stillShowing = false))
        assertFalse(WatchNotificationText.shouldPost(line, line, stillShowing = true))
        assertFalse(WatchNotificationText.shouldPost(line, line, stillShowing = false))
    }

    @Test
    fun aBlockExtendedInThePlanner_updatesOneStillShowing_butDoesNotBringBackASwipedOne() {
        val shown = WatchLine.Block(7, "Thesis", now + 23 * min)
        val extended = WatchLine.Block(7, "Thesis", now + 53 * min)

        assertTrue(WatchNotificationText.shouldPost(shown, extended, stillShowing = true))
        assertFalse(WatchNotificationText.shouldPost(shown, extended, stillShowing = false))
        assertFalse(WatchNotificationText.shouldPost(shown, extended.copy(name = "Thesis, ch. 2"), stillShowing = false))
    }

    @Test
    fun theNextBlock_bringsASwipedCountdownBack() {
        val shown = WatchLine.Block(7, "Thesis", now + 23 * min)

        assertTrue(WatchNotificationText.shouldPost(shown, WatchLine.Block(8, "Email", now + 60 * min), stillShowing = false))
    }

    // --- the status-bar chip (32-5) ---

    @Test
    fun theChip_promotesOnlyABlocksLine_neverThePlainWatch() {
        val thesis = block(7, now - min, now + 23 * min, name = "Thesis")

        assertEquals(
            WatchLine.Block(7, "Thesis", now + 23 * min, promoted = true),
            WatchNotificationText.line(listOf(thesis), watchUntil, now, promote = true)
        )
        assertFalse((WatchNotificationText.line(listOf(thesis), watchUntil, now) as WatchLine.Block).promoted)
        assertEquals(WatchLine.Watch(watchUntil), WatchNotificationText.line(emptyList(), watchUntil, now, promote = true))
    }

    @Test
    fun turningTheChipOnMidBlock_bringsBackASwipedCountdown_turningItOffDoesNot() {
        val plain = WatchLine.Block(7, "Thesis", now + 23 * min)
        val promoted = plain.copy(promoted = true)

        assertTrue(WatchNotificationText.shouldPost(plain, promoted, stillShowing = false))
        assertFalse(WatchNotificationText.shouldPost(promoted, plain, stillShowing = false))
        // Shown: either way it is updated in place, so turning it off makes the notification swipeable again at once.
        assertTrue(WatchNotificationText.shouldPost(promoted, plain, stillShowing = true))
    }

    @Test
    fun theWatchLine_keepsItsOldRule_aNewEndTimeIsPosted() {
        val shown = WatchLine.Watch(watchUntil)

        assertTrue(WatchNotificationText.shouldPost(shown, WatchLine.Watch(watchUntil + 15 * min), stillShowing = false))
        assertTrue(WatchNotificationText.shouldPost(WatchLine.Block(7, "Thesis", now), WatchLine.Watch(watchUntil), stillShowing = false))
        assertTrue(WatchNotificationText.shouldPost(shown, WatchLine.Block(7, "Thesis", now + min), stillShowing = false))
    }
}
