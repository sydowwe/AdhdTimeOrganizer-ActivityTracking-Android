package com.timeorganizer.usagetracker.capture

import android.app.Activity

/** What voice capture can listen for: the capture window's SK / EN switch. [tag] is what the speech window is sent. */
enum class VoiceLanguage(val tag: String) {
    SLOVAK("sk-SK"),
    ENGLISH("en-US")
}

/** How a dictation ended, so what the capture window does next. */
enum class VoiceOutcome {
    /** There are words: they go into the field, and the keyboard stays down so Save is in reach. */
    HEARD,

    /** Nothing was recognized, or the speech app reported an error: one line says so, and the keyboard comes up. */
    NOTHING,

    /** The user backed out: no line, the keyboard comes up. */
    CANCELLED
}

/** **Pure** (`Activity`'s two result codes are constants). Voice capture's rules (prompt 44); the text's own are in [CaptureRules]. */
object VoiceRules {

    /** The language chosen last on this phone, else the phone's own when it is one of the two, else Slovak. */
    fun language(chosenTag: String?, phoneLanguage: String?): VoiceLanguage =
        VoiceLanguage.entries.firstOrNull { it.tag == chosenTag }
            ?: VoiceLanguage.entries.firstOrNull { it.tag.substringBefore('-') == phoneLanguage }
            ?: VoiceLanguage.SLOVAK

    /** [heard] is the speech app's best guess, which comes only with `RESULT_OK`. Codes 1 to 5 are its errors. */
    fun outcome(resultCode: Int, heard: String?): VoiceOutcome = when (resultCode) {
        Activity.RESULT_OK -> if (heard.isNullOrBlank()) VoiceOutcome.NOTHING else VoiceOutcome.HEARD
        Activity.RESULT_CANCELED -> VoiceOutcome.CANCELLED
        else -> VoiceOutcome.NOTHING
    }
}
