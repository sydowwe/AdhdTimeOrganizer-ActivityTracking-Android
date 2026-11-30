package com.timeorganizer.usagetracker.notify

/** Android's interruption filter as the nudges care about it. */
enum class DndFilter {
    /** Everything gets through (`INTERRUPTION_FILTER_ALL`, or unknown). */
    OFF,

    /** Priority only: what the app's own focus mode sets. */
    PRIORITY,

    /** Alarms only. */
    ALARMS,

    /** Total silence. */
    NONE
}

/**
 * **Pure.** Whether Do Not Disturb keeps the app's nudges quiet (prompt 30).
 *
 * The user's own Do Not Disturb holds every nudge, as before. **The app's own focus mode doesn't**: it is on exactly while a
 * planned block runs, which is when the drift nudge, the start ramp and the break nudge are meant to speak, and its nudge
 * channels are let through it (decision 30-3). Android reports one filter for every mode at once, so:
 * - priority-only while the app's mode is on reads as the app's own — the user's own priority-only Do Not Disturb turned on
 *   during a block can't be told from it and lets the nudges speak until the block ends (accepted, decision 30-3);
 * - anything stricter than the app's mode (alarms only, total silence) is someone else's, and holds them.
 */
object DndRules {

    fun silences(filter: DndFilter, ownModeOn: Boolean): Boolean = when (filter) {
        DndFilter.OFF -> false
        DndFilter.PRIORITY -> !ownModeOn
        DndFilter.ALARMS, DndFilter.NONE -> true
    }
}
