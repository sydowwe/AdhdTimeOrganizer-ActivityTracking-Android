package com.timeorganizer.usagetracker.health

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.timeorganizer.usagetracker.util.holdBroadcastFor

/** One of the five energy buttons, on the widget or in the morning question. Not exported: only our own PendingIntents reach it. */
class HealthActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CHECK_IN) return
        val energy = intent.getIntExtra(EXTRA_ENERGY, 0).takeIf { it in 1..5 } ?: return
        val source = HealthSource.of(intent.getStringExtra(EXTRA_SOURCE))
        if (source == HealthSource.QUESTION) EnergyQuestion.cancel(context)
        // Stored within milliseconds; the broadcast is held for the sending too, within its budget.
        holdBroadcastFor(HealthSender.checkIn(context, energy, mood = null, source).sent)
    }

    companion object {
        private const val ACTION_CHECK_IN = "com.timeorganizer.usagetracker.health.CHECK_IN"
        private const val EXTRA_ENERGY = "energy"
        private const val EXTRA_SOURCE = "source"

        fun checkIn(context: Context, energy: Int, source: HealthSource): Intent =
            Intent(context, HealthActionReceiver::class.java)
                .setAction(ACTION_CHECK_IN)
                .putExtra(EXTRA_ENERGY, energy)
                .putExtra(EXTRA_SOURCE, source.wire)
    }
}
