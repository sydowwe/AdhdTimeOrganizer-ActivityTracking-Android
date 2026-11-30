package com.timeorganizer.usagetracker.notify

import android.app.NotificationManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import com.timeorganizer.usagetracker.focus.FocusModeController

/** The phone's own reasons for a nudge to stay quiet, which the server can't see. Shared by every nudge. */
object PhoneSilence {

    /**
     * In a call (or ringing), or the user's own Do Not Disturb in any form. Neither needs a permission. **The app's own focus
     * mode is not silence** (prompt 30, [DndRules]): it runs during the blocks the nudges speak in.
     */
    fun now(context: Context): Boolean {
        val mode = context.getSystemService(AudioManager::class.java)?.mode
        val inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mode == AudioManager.MODE_CALL_SCREENING)
        val filter = dndFilter(context)
        val dnd = filter != DndFilter.OFF && DndRules.silences(filter, FocusModeController.ownModeOn(context))
        return inCall || dnd
    }

    fun dndFilter(context: Context): DndFilter =
        when (context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> DndFilter.PRIORITY
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> DndFilter.ALARMS
            NotificationManager.INTERRUPTION_FILTER_NONE -> DndFilter.NONE
            else -> DndFilter.OFF
        }

    /**
     * Car mode: Android Auto, or a car dock, turns it on. No permission, and no guess from motion (Activity Recognition
     * would need Play services and a permission). Only the drift nudge asks today (decision 08-7); the others may follow.
     */
    fun driving(context: Context): Boolean =
        context.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_CAR
}
