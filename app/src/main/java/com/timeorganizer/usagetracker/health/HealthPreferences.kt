package com.timeorganizer.usagetracker.health

import android.content.Context

/**
 * What Health keeps between reads: the server's Today without any name ([KeptHealth]) and its `ETag`, the wake-ups heard for the
 * morning question, and the day it was last asked. One person's: [clear]ed on sign-out and an account switch. Not backed up, and
 * never in a log.
 */
class HealthPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("health", Context.MODE_PRIVATE)

    val kept: KeptHealth?
        get() = prefs.getString(KEY_TODAY, null)?.let(KeptHealth::read)

    val etag: String? get() = prefs.getString(KEY_ETAG, null)

    /**
     * The two go together. An answer changed here ([KeptHealth.withDose], [KeptHealth.withCheckIn]) is kept with **no**
     * [etag]: a `304` against the old one would confirm what the server never said.
     */
    fun keep(today: KeptHealth, etag: String?) {
        prefs.edit().putString(KEY_TODAY, KeptHealth.write(today)).putString(KEY_ETAG, etag).apply()
    }

    var wakeUps: List<Long>
        get() = prefs.getString(KEY_WAKE_UPS, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }
        set(value) {
            prefs.edit().putString(KEY_WAKE_UPS, value.joinToString(",")).apply()
        }

    var askedDay: String?
        get() = prefs.getString(KEY_ASKED_DAY, null)
        set(value) {
            prefs.edit().putString(KEY_ASKED_DAY, value).apply()
        }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_TODAY = "today"
        const val KEY_ETAG = "etag"
        const val KEY_WAKE_UPS = "wake_ups"
        const val KEY_ASKED_DAY = "asked_day"
    }
}
