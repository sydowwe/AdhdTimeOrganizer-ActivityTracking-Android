package com.timeorganizer.usagetracker.capture

import android.content.Context

/** The language voice capture listens for. It belongs to the phone, not the account, so an account switch leaves it. */
class CapturePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("capture", Context.MODE_PRIVATE)

    /** A [VoiceLanguage.tag]; `null` until the switch has been used. */
    var languageTag: String?
        get() = prefs.getString(KEY_LANGUAGE, null)
        set(value) {
            prefs.edit().putString(KEY_LANGUAGE, value).apply()
        }

    private companion object {
        const val KEY_LANGUAGE = "voice_language"
    }
}
