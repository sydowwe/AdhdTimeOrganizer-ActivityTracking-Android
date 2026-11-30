package com.timeorganizer.usagetracker.blockend

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.timeorganizer.usagetracker.diag.Decisions
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.util.holdBroadcastFor

/**
 * The heads-up's **OK**, **Note where I stopped** (its inline reply), the swipe and the wake before a block's end, handed
 * to [BlockEndMonitor]. Not exported: only our own PendingIntents reach it.
 */
class BlockEndActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action?.takeIf { it in ACTIONS } ?: return
        val blockId = intent.getLongExtra(BlockEndNotifier.EXTRA_BLOCK_ID, 0L)
        if (action == ACTION_WAKE) {
            // The wake is inexact; how late it came is what the diagnostics are for (prompt 24).
            val plannedMs = intent.getLongExtra(BlockEndNotifier.EXTRA_PLANNED_MS, 0L)
            if (plannedMs > 0L) DiagLog.record(context, DiagSource.BLOCK_END, Decisions.alarm(System.currentTimeMillis() - plannedMs))
        }
        // The user's own words: handed on, never logged.
        val note = if (action == ACTION_NOTE) RemoteInput.getResultsFromIntent(intent)?.getCharSequence(BlockEndNotifier.KEY_NOTE) else null
        holdBroadcastFor(BlockEndMonitor.onAction(context, action, blockId, note))
    }

    companion object {
        const val ACTION_OK = "com.timeorganizer.usagetracker.blockend.OK"
        const val ACTION_NOTE = "com.timeorganizer.usagetracker.blockend.NOTE"
        const val ACTION_DISMISSED = "com.timeorganizer.usagetracker.blockend.DISMISSED"
        const val ACTION_WAKE = "com.timeorganizer.usagetracker.blockend.WAKE"
        val ACTIONS = listOf(ACTION_OK, ACTION_NOTE, ACTION_DISMISSED, ACTION_WAKE)
    }
}
