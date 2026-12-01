package com.timeorganizer.usagetracker.loops

import com.timeorganizer.usagetracker.data.api.dto.InsteadResponse

/** The card the "Phone away" notification offers. [name] is user-authored: never log it; [key] may be logged. */
data class InsteadCard(val key: String, val name: String, val minutes: Int?)

/**
 * **Pure.** "Instead: Walk round the block (15 min)" on the "Phone away" notification (prompt 34): one thing from the user's
 * own leisure list, drawn by the server (`POST tracker/android/instead`) when **Put it away** starts the away timer.
 *
 * - **No answer, no card**: the server is asked once, for at most [TIMEOUT_MS]. A timeout, an error, a server from before
 *   the route (404) or nothing that fits all read as `null`, and the notification says only "Phone away until 14:30".
 * - **The name is shown, never logged.** It is put on one line (a name typed with a line break would split the shade's
 *   row), and a blank one is no card.
 * - **Minutes only when the list states them**: a backlog row with no duration filled in comes without "(15 min)".
 */
object InsteadText {

    /** How long **Put it away** waits for the card before the notification goes up without one. */
    const val TIMEOUT_MS = 3_000L

    /** The card to show from the server's answer; `null` for no answer, no card or a blank name. */
    fun card(response: InsteadResponse?): InsteadCard? {
        val dto = response?.card ?: return null
        val name = dto.name?.let { oneLine(it) }?.takeIf { it.isNotEmpty() } ?: return null
        return InsteadCard(dto.key.orEmpty(), name, dto.minutes?.takeIf { it > 0 })
    }

    /**
     * The notification's line for [card]: [withMinutes] (`Instead: %1$s (%2$d min)`) or [withoutMinutes] (`Instead: %1$s`),
     * the string resources' templates.
     */
    fun line(card: InsteadCard, withMinutes: String, withoutMinutes: String): String =
        if (card.minutes != null) withMinutes.format(card.name, card.minutes) else withoutMinutes.format(card.name)

    private fun oneLine(text: String): String = text.trim().replace(Regex("\\s+"), " ")
}
