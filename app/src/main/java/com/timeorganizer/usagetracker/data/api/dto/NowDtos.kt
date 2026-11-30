package com.timeorganizer.usagetracker.data.api.dto

/**
 * `GET tracker/android/now`: the server's view of right now, which every nudge asks before it speaks. Instants and
 * flags only, no "now" and no ages, so an unchanged answer is a `304` and the phone measures ages on its own clock.
 * Read through `now/NowFacts`, never field by field.
 */
data class TrackerNowResponse(
    /** `null`: nudging is fine. Anything else (away day, quiet hours, absent): stay silent, whatever the rest says. */
    val silentReason: String?,
    val plan: TrackerNowPlanDto?,
    val desktop: TrackerNowDesktopDto?,
    /** Exact package names the user's rules call distractions. */
    val distractionPackages: List<String>?,
    /** A countdown or pomodoro is running. `null` from a server before prompt 10: unknown, never "no timer". */
    val timerRunning: Boolean? = null,
    /** The user's next wake-up, UTC (prompt 17): the planner day's own, else their default. `null` from an older server. */
    val nextWakeUpAt: String? = null
)

data class TrackerNowPlanDto(
    /** The open foreground blocks covering now, earliest first. */
    val current: List<TrackerNowBlockDto>?,
    /** The first open one starting later today. */
    val next: TrackerNowBlockDto?
)

data class TrackerNowBlockDto(
    val plannerTaskId: Long,
    val activityId: Long,
    /** User-authored: never log it. */
    val activityName: String?,
    val startsAt: String?,
    val endsAt: String?,
    val inProgress: Boolean,
    /** The block's importance is Optional. Missing (an older server) reads as `false`: a block of no importance. */
    val isOptional: Boolean = false,
    /** Critical, or a level the user ranked above it. */
    val isCritical: Boolean = false,
    /**
     * "Where I stopped" last time on this activity (desktop prompt 27), already chosen by the server: the newest of the same
     * activity's blocks in 14 days, the to-do item's first, never the block's own. `null` with none, and from an older server.
     * User-authored: never log it.
     */
    val lastStopNote: String? = null
)

/** `POST tracker/stop-note` (prompt 33, desktop prompt 27): "where I stopped" on [plannerTaskId], one line. */
data class StopNoteRequest(val plannerTaskId: Long, val text: String)

/** `POST tracker/android/start-block`: the start ramp's **Start now**. */
data class StartBlockRequest(val plannerTaskId: Long)

/** `POST tracker/android/skip-block`: the start ramp's **Not this one**. */
data class SkipBlockRequest(val plannerTaskId: Long)

data class TrackerNowDesktopDto(
    /** When the desk's newest active minute ended (UTC); `null` with none in the last six hours. */
    val lastActiveAt: String?,
    val isIdle: Boolean,
    /** What the last five desk minutes resolved to, busiest first. */
    val recent: List<DesktopSliceDto>?,
    /**
     * The break the user last started on the desktop ("Taking a break", desktop prompt 10), until two hours past its planned
     * end. `null` with none, and from a server or desktop tracker from before it: the phone then guesses the length.
     */
    val plannedBreak: TrackerNowDesktopBreakDto? = null
)

/** A break started on the desktop: when, until when its timer runs, and whether the desk said it ended. */
data class TrackerNowDesktopBreakDto(
    val startedAt: String?,
    val plannedEndAt: String?,
    /** The desk said it is over: the user came back to it, or answered its toast. A passed end is not "over". */
    val isOver: Boolean
)

/** One slice of the desk's recent minutes: the seconds that resolved to one target. */
data class DesktopSliceDto(
    /** `Activity`, `RoleOrCategory`, `Ignored`, or `null` for unmapped time. */
    val target: String?,
    val activityId: Long?,
    /** The activity's name, or the role / category; `null` for ignored and unmapped time. User-authored. */
    val name: String?,
    val activeSeconds: Int,
    /** Fits the block covering that last desk minute; `null` when nothing was planned or it can't tell. */
    val onPlan: Boolean?
)
