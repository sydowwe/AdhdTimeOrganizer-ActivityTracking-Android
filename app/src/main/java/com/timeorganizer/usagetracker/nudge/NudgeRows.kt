package com.timeorganizer.usagetracker.nudge

/**
 * **Pure.** The nudge rows' life on the phone (prompt 29): when a post is the same nudge asked again, how an answer lands,
 * when a row is ready to send, and when an unfinished one is let go.
 */
object NudgeRows {

    private const val MINUTE_MS = 60_000L

    /** A post within this long of a "5 more minutes" / "In 2 min" of the same kind (and block) is that nudge asked again. */
    const val REPEAT_WITHIN_MS = 60 * MINUTE_MS

    /**
     * Nothing heard for this long — the process was killed with a nudge up, or the log can't be read — and the row goes as it
     * is: the answer [NudgeAnswer.NONE] if none came, no outcome if none settled. Past a limit's day end with room to spare.
     */
    const val MAX_OPEN_MS = 36 * 60 * MINUTE_MS

    /** Sent rows are kept a week (the diagnostics can count them), any row a month, like the loops. */
    const val KEEP_SENT_MS = 7 * 24 * 60 * MINUTE_MS
    const val KEEP_MS = 30 * 24 * 60 * MINUTE_MS

    /** [previous] is the latest row of [kind]; [plannerTaskId] the new post's block, when it has one. */
    fun isRepeat(previous: NudgeEntity?, kind: NudgeKind, plannerTaskId: Long?, nowMs: Long): Boolean {
        if (previous == null || previous.kind != kind.name) return false
        val answer = answerOf(previous) ?: return false
        return answer.asksAgain &&
            nowMs - previous.postedMs in 0..REPEAT_WITHIN_MS &&
            (plannerTaskId == null || previous.plannerTaskId == plannerTaskId)
    }

    /** The first answer stands: a swipe after "5 more minutes" (the next post is a row of its own) changes nothing. */
    fun answered(row: NudgeEntity, answer: NudgeAnswer, atMs: Long): NudgeEntity? =
        if (row.answer != null) null else row.copy(answer = answer.name, answeredMs = atMs)

    fun ready(row: NudgeEntity): Boolean = row.sentAtMs == null && row.answer != null && row.settled

    /** The row let go after [MAX_OPEN_MS], or `null` while it may still finish. */
    fun lapsed(row: NudgeEntity, nowMs: Long): NudgeEntity? =
        if (nowMs - row.postedMs <= MAX_OPEN_MS) null
        else row.copy(answer = row.answer ?: NudgeAnswer.NONE.name, settled = true)

    fun kindOf(row: NudgeEntity): NudgeKind? = NudgeKind.entries.firstOrNull { it.name == row.kind }

    fun answerOf(row: NudgeEntity): NudgeAnswer? = NudgeAnswer.entries.firstOrNull { it.name == row.answer }

    fun resultOf(row: NudgeEntity): NudgeResult? = NudgeResult.entries.firstOrNull { it.name == row.outcome }

    /** The counted apps, joined for the row ([NudgeEntity.countedPackages]) and read back. */
    fun joinPackages(packages: Collection<String>): String? = packages.filter { it.isNotBlank() && ',' !in it }
        .distinct().sorted().joinToString(",").ifEmpty { null }

    fun splitPackages(joined: String?): Set<String> = joined?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()
}
