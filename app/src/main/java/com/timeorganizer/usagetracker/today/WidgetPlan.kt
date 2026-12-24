package com.timeorganizer.usagetracker.today

import com.timeorganizer.usagetracker.now.NowFacts
import com.timeorganizer.usagetracker.pause.PauseRange

/** A planner block the widget keeps between syncs. Stored as JSON in prefs (`proguard-rules.pro` keeps its names). */
data class KeptBlock(
    /** User-authored: never log it. */
    val name: String,
    val startMs: Long,
    val endMs: Long
)

/** The to-do the widget offers between syncs (prompt 43). Stored as JSON in prefs (`proguard-rules.pro` keeps its names). */
data class KeptNextAction(
    /** User-authored: never log it. */
    val title: String,
    /** The moment it stops fitting, so never shown from then on. */
    val untilMs: Long
)

/** What the widget's one line says. */
sealed interface WidgetLine {
    data object NoUsageAccess : WidgetLine
    data class Paused(val pause: PauseRange) : WidgetLine
    data class BlockNow(val block: KeptBlock) : WidgetLine
    data class FitsNow(val title: String) : WidgetLine
}

/**
 * **Pure.** What the widget keeps from `/now`, what its line says, and when it goes stale. `NowClient`'s answer lives
 * in memory for 30 s, so the widget keeps its own: the blocks covering now and the next one, which lets a block's start or end
 * show on time with no network (decision 19-5), and the first to-do that fits now.
 */
object WidgetPlan {

    /** An unnamed block says nothing on a widget. */
    fun keep(facts: NowFacts): List<KeptBlock> =
        (facts.current + listOfNotNull(facts.next))
            .filter { it.activityName.isNotBlank() }
            .map { KeptBlock(it.activityName, it.startMs, it.endMs) }

    /**
     * The first suggestion, until it stops fitting (decision 43-1): its estimate before the free time ends, as the server itself
     * drops it then; without an estimate the free time's end; in open-ended time [nextDayStartMs], the midnight after it was heard.
     */
    fun keepNext(facts: NowFacts, nextDayStartMs: Long): KeptNextAction? {
        val suggested = facts.suggested ?: return null
        val first = suggested.items.first()
        val untilMs = suggested.freeUntilMs?.let { it - (first.estimateMinutes ?: 0) * 60_000L } ?: nextDayStartMs
        return KeptNextAction(first.title, untilMs)
    }

    /** The earliest kept block covering [nowMs], as `/now` orders them; one past its end is never shown. */
    fun current(blocks: List<KeptBlock>, nowMs: Long): KeptBlock? =
        blocks.filter { nowMs >= it.startMs && nowMs < it.endMs }.minByOrNull { it.startMs }

    /** The line, first match wins; `null` says nothing. */
    fun line(hasUsageAccess: Boolean, pause: PauseRange?, blocks: List<KeptBlock>, next: KeptNextAction?, nowMs: Long): WidgetLine? {
        if (!hasUsageAccess) return WidgetLine.NoUsageAccess
        if (pause != null) return WidgetLine.Paused(pause)
        current(blocks, nowMs)?.let { return WidgetLine.BlockNow(it) }
        return next?.takeIf { nowMs < it.untilMs }?.let { WidgetLine.FitsNow(it.title) }
    }

    /**
     * The next moment the widget's text is wrong: a block's start or end, the suggestion's end, the pause's end, one of
     * [healthMs] (the Health rows' own moments, `HealthPlan.widgetChangesMs`), or [nextDayStartMs].
     */
    fun nextRefreshMs(
        blocks: List<KeptBlock>, next: KeptNextAction?, pause: PauseRange?, nextDayStartMs: Long, nowMs: Long,
        healthMs: List<Long> = emptyList()
    ): Long {
        val pauseEnd = pause?.takeUnless { it.untilResumed }?.endMs
        return (blocks.flatMap { listOf(it.startMs, it.endMs) } + healthMs + listOfNotNull(next?.untilMs, pauseEnd, nextDayStartMs))
            .filter { it > nowMs }
            .min()
    }
}
