package com.timeorganizer.usagetracker.now

import com.timeorganizer.usagetracker.data.api.dto.HoursMinutesDto
import com.timeorganizer.usagetracker.data.api.dto.TrackerNowNextActionDto
import com.timeorganizer.usagetracker.data.api.dto.TrackerNowNextActionsDto
import com.timeorganizer.usagetracker.review.ReviewText
import com.timeorganizer.usagetracker.util.WebAppLink
import java.time.LocalTime

/** How much a to-do takes, in the server's wire names. */
enum class NextEffort(val wire: String) {
    LOW("Low"), MEDIUM("Medium"), HIGH("High")
}

/** Why a to-do is suggested: the server's tokens (its `NextActionReason`). One the phone doesn't know is skipped, never shown raw. */
enum class NextReason(val token: String) {
    DUE_PASSED("duePassed"),
    DUE_TODAY("dueToday"),
    DUE_TOMORROW("dueTomorrow"),
    DUE_THIS_WEEK("dueThisWeek"),
    HORIZON("horizon"),
    MATCHES_ENERGY("matchesEnergy"),
    FITS_TIME("fitsTime"),
    QUICK_WIN("quickWin"),
    ALREADY_STARTED("alreadyStarted")
}

/** One to-do the server suggests for the time free now. */
data class NextAction(
    val todoListItemId: Long,
    val todoListId: Long,
    /** On one line. User-authored: never log it. */
    val title: String,
    /** Where it is done instead of with a timer, as the server sent it; read through [openUrl]. */
    val link: String? = null,
    val estimateMinutes: Int? = null,
    val effort: NextEffort? = null,
    /** The server guessed [effort]; the user never said it. */
    val effortGuessed: Boolean = false,
    /** At most two, strongest first. */
    val reasons: List<NextReason> = emptyList(),
    /** With [NextReason.DUE_TODAY] only. */
    val dueTime: LocalTime? = null,
    /** Its priority in the user's words, with [NextReason.HORIZON] only. User-authored: never log it. */
    val horizonText: String? = null
) {
    /**
     * Where a tap goes: the item's own page when it has one, else its list with the one link that starts a to-do (the web
     * starts the timer, the phone starts nothing). A [link] that isn't a plain path on the web app falls back to the list's.
     */
    fun openUrl(webAppRoot: String): String =
        WebAppLink.of(webAppRoot, link) ?: "${webAppRoot}todo-list/$todoListId?item=$todoListItemId&start=1"
}

/**
 * "Do this next" from `/now` (prompt 43) — pure. `null` from [from] means say nothing. An item without an id, a list or a title is
 * left out, never guessed. An unreadable end makes the whole answer absent: read as "open-ended" it would stay up until midnight.
 */
data class NextActions(
    /** When the free time ends; `null` when it is open-ended. */
    val freeUntilMs: Long?,
    /** Best first, never empty. */
    val items: List<NextAction>
) {
    companion object {
        const val MAX_ITEMS = 3
        const val MAX_REASONS = 2

        fun from(dto: TrackerNowNextActionsDto?): NextActions? {
            if (dto == null) return null
            val freeUntilMs = dto.freeUntil?.let { ReviewText.instantMs(it) ?: return null }
            val items = dto.items.orEmpty().mapNotNull { it?.let(::item) }.take(MAX_ITEMS)
            return if (items.isEmpty()) null else NextActions(freeUntilMs, items)
        }

        /** Gson leaves a missing id at `0`. */
        private fun item(dto: TrackerNowNextActionDto): NextAction? {
            if (dto.todoListItemId <= 0 || dto.todoListId <= 0) return null
            val title = oneLine(dto.title) ?: return null
            val horizonText = oneLine(dto.horizon?.text)
            return NextAction(
                todoListItemId = dto.todoListItemId,
                todoListId = dto.todoListId,
                title = title,
                link = dto.link,
                estimateMinutes = dto.estimate?.let { it.hours * 60 + it.minutes }?.takeIf { it > 0 },
                effort = NextEffort.entries.firstOrNull { it.wire == dto.effort },
                effortGuessed = dto.effortGuessed,
                reasons = dto.reasons.orEmpty()
                    .mapNotNull { token -> NextReason.entries.firstOrNull { it.token == token } }
                    // A priority with no words has nothing to say.
                    .filter { it != NextReason.HORIZON || horizonText != null }
                    .take(MAX_REASONS),
                dueTime = dto.dueTime?.let(::timeOfDay),
                horizonText = horizonText
            )
        }

        private fun timeOfDay(dto: HoursMinutesDto): LocalTime? =
            if (dto.hours in 0..23 && dto.minutes in 0..59) LocalTime.of(dto.hours, dto.minutes) else null

        /** A text typed over several lines would break the widget's one line; a blank one is none. */
        private fun oneLine(text: String?): String? = text?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }
    }
}
