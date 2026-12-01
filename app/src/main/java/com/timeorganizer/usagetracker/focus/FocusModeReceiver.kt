package com.timeorganizer.usagetracker.focus

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.timeorganizer.usagetracker.diag.Decisions
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.util.holdBroadcastFor

/**
 * The focus mode's wake (its own alarm), and what Android tells the app that owns a mode: the mode turned on or off, enabled,
 * disabled or removed in settings (`ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED`, sent to an app with Do Not Disturb access),
 * and the access itself changing. Each is one evaluation by [FocusModeMonitor]. Not exported: Android's own broadcasts
 * still reach it.
 */
class FocusModeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action?.takeIf { it in ACTIONS } ?: return
        if (action == ACTION_WAKE) {
            // The wake is inexact; how late it came is what the diagnostics are for (prompt 24).
            val plannedMs = intent.getLongExtra(EXTRA_PLANNED_MS, 0L)
            if (plannedMs > 0L) DiagLog.record(context, DiagSource.FOCUS, Decisions.alarm(System.currentTimeMillis() - plannedMs))
        } else if (FocusRules.isEcho(System.currentTimeMillis(), FocusModeController.lastWriteMs)) {
            // Android's answer to the app's own change: looking again would change nothing, or loop.
            return
        }
        // A burst of broadcasts is one look: one already waiting covers this one too.
        FocusModeMonitor.onBroadcast(context)?.let { holdBroadcastFor(it) }
    }

    companion object {
        const val ACTION_WAKE = "com.timeorganizer.usagetracker.focus.WAKE"
        const val EXTRA_PLANNED_MS = "plannedMs"

        // The status broadcast is Android 11's: on 10 it never comes, and the wake and the sync notice a change instead.
        @SuppressLint("InlinedApi")
        val ACTIONS = listOf(
            ACTION_WAKE,
            NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED,
            NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED
        )
    }
}
