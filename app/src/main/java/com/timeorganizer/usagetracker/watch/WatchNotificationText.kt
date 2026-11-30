package com.timeorganizer.usagetracker.watch

import com.timeorganizer.usagetracker.now.NowFacts

/**
 * A planner block the watcher's notification keeps between syncs (prompt 32): the blocks covering now and the next one, so a
 * block's start or end shows on time with no network. Stored as JSON in prefs (`proguard-rules.pro` keeps its names).
 */
data class CountdownBlock(
    val plannerTaskId: Long,
    /** User-authored: never log it. Blank when the wire had none. */
    val name: String,
    val startMs: Long,
    val endMs: Long,
    /** Started on the planner when the sync heard it; the one counted down when blocks overlap. */
    val inProgress: Boolean
)

/** What the watcher's notification says. */
sealed interface WatchLine {

    /** A block covers now: "Thesis · until 11:30" with a countdown to [endMs]. [name] `null`: "Planned block". */
    data class Block(val plannerTaskId: Long, val name: String?, val endMs: Long) : WatchLine

    /** No block covers now: "Focus watch on until …", or plain "Focus watch on" for [ForegroundWatcher.INDEFINITELY]. */
    data class Watch(val untilMs: Long) : WatchLine
}

/**
 * **Pure.** What the watcher's ongoing notification says (prompt 32): while a block covers now, its name and a countdown to its
 * end, which the system ticks (a chronometer), so nothing redraws it; otherwise when the watch ends, as before. It shows only
 * while the watcher runs for some other reason (decision 32-1) and for every block covering now, started or not (32-2).
 */
object WatchNotificationText {

    /** What to keep from `/now`: nothing while the server says to be silent (an away day, quiet hours, absent). */
    fun keep(facts: NowFacts): List<CountdownBlock> =
        if (facts.silent) emptyList()
        else (facts.current + listOfNotNull(facts.next)).map {
            CountdownBlock(it.plannerTaskId, it.activityName, it.startMs, it.endMs, it.inProgress)
        }

    /** The line for [nowMs], the watcher running until [watchEndsAtMs]. */
    fun line(blocks: List<CountdownBlock>, watchEndsAtMs: Long, nowMs: Long): WatchLine {
        val block = covering(blocks, nowMs) ?: return WatchLine.Watch(watchEndsAtMs)
        return WatchLine.Block(block.plannerTaskId, block.name.trim().ifEmpty { null }, block.endMs)
    }

    /**
     * The block counted down: of those covering [nowMs] (one past its end never), a started one first, then the one ending
     * first — the nearest end is the one that runs out on the user.
     */
    fun covering(blocks: List<CountdownBlock>, nowMs: Long): CountdownBlock? =
        blocks.filter { nowMs >= it.startMs && nowMs < it.endMs }
            .minWithOrNull(compareBy<CountdownBlock>({ !it.inProgress }, { it.endMs }, { it.startMs }))

    /** The next moment the line changes by the clock alone: a kept block's start or end. `null` with none ahead. */
    fun nextChangeMs(blocks: List<CountdownBlock>, nowMs: Long): Long? =
        blocks.flatMap { listOf(it.startMs, it.endMs) }.filter { it > nowMs }.minOrNull()

    /**
     * Whether to post [next], [shown] being the line last posted and [stillShowing] whether it is still in the shade. The
     * notification isn't ongoing, so a swipe hides it while the watcher runs on (since 1.2.1):
     * - an unchanged line is never posted again (a moved end of some reason must not bring back a swiped notification);
     * - a changed line updates one still showing, in place and silently;
     * - a swiped countdown stays gone for the rest of **that block**, even when it is extended or renamed in the planner; the
     *   next block brings it back (decision 32-4). Anything else changed is posted, as before 32 (a new end time).
     */
    fun shouldPost(shown: WatchLine?, next: WatchLine, stillShowing: Boolean): Boolean = when {
        shown == null -> true
        next == shown -> false
        stillShowing -> true
        else -> !(shown is WatchLine.Block && next is WatchLine.Block && shown.plannerTaskId == next.plannerTaskId)
    }
}
