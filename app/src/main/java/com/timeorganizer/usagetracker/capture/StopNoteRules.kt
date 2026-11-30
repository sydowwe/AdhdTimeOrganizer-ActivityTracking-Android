package com.timeorganizer.usagetracker.capture

import com.google.gson.JsonParser

/**
 * **Pure.** "Where I stopped" (prompt 33, the desktop's prompt 27 `StopNote`): one line typed as a block ends — "section 3.2"
 * — kept on the server on that block (`POST tracker/stop-note`, shared by both trackers) and shown at the start of the next
 * block of the same activity ("Last time: section 3.2"). Which note a block carries is the server's choice (`/now`'s
 * `lastStopNote`); the phone only writes one and shows one.
 *
 * The note is the user's own words: queued in `capture.db` until the server has it, never logged.
 */
object StopNoteRules {

    /** The server's `StopNoteRules.MaxLength`, on the text folded to single spaces. Longer is a 400. */
    const val MAX_LENGTH = 200

    /** How much of a note the ramp shows; the rest is cut at a word with "…" (the desktop's `ShownLength`). */
    const val SHOWN_LENGTH = 60

    /** The 404 that means the block is gone or not the user's: the note is kept as refused and never sent again. */
    const val NO_BLOCK = "noBlock"

    private val WHITESPACE = Regex("""\s+""")

    /**
     * The typed text as it is queued: one line with single spaces (as the server stores it), `null` when nothing is left, cut
     * to [MAX_LENGTH] without splitting a surrogate pair.
     */
    fun prepare(typed: CharSequence?): String? {
        val text = typed?.toString()?.trim()?.replace(WHITESPACE, " ").orEmpty()
        if (text.isEmpty()) return null
        if (text.length <= MAX_LENGTH) return text
        val cut = if (Character.isHighSurrogate(text[MAX_LENGTH - 1])) MAX_LENGTH - 1 else MAX_LENGTH
        return text.substring(0, cut).trimEnd()
    }

    /** A note can be written only for a planner task. */
    fun canWrite(plannerTaskId: Long): Boolean = plannerTaskId > 0

    /**
     * A note as the ramp shows it: at most [max] characters, cut at the last space before that (or mid-word, when one word
     * fills more than half) and marked with "…". `null` for no note.
     */
    fun shorten(note: String?, max: Int = SHOWN_LENGTH): String? {
        val text = note?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.length <= max) return text

        var room = max - 1 // the ellipsis
        if (Character.isHighSurrogate(text[room - 1])) room--
        val space = text.lastIndexOf(' ', room)
        val cut = if (space > room / 2) space else room
        return text.substring(0, cut).trimEnd(' ', ',', ';', ':', '.', '-', '—') + "…"
    }

    /**
     * What one note's answer means for its row. As a capture's ([CaptureRules.classify]), except a 404 carrying
     * [NO_BLOCK]: the block is gone (deleted while the note waited), so the note is refused for good. A bare 404 is a
     * server from before the route, waited out like a capture's.
     */
    fun classify(status: Int?, problemReason: String?): CaptureSendOutcome =
        if (status == 404 && problemReason == NO_BLOCK) CaptureSendOutcome.REFUSED else CaptureRules.classify(status)

    /** The `reason` of a problem body (`{ "reason": "noBlock" }`), or `null` when there is none or it can't be read. */
    fun reasonOf(errorBody: String?): String? = try {
        errorBody?.takeIf { it.isNotBlank() }
            ?.let { JsonParser.parseString(it) }
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject?.get("reason")
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
    } catch (_: Exception) {
        null
    }
}
