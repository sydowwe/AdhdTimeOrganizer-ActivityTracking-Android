package com.timeorganizer.usagetracker.charge

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.pause.Pauses
import kotlinx.coroutines.CancellationException

/**
 * The phone on the charger (android prompt 37), [ChargeLog]'s Android side: when to look at the battery, where the state is
 * kept, and the job that sees a plug-in.
 *
 * **No receiver, no service, no permission.** `ACTION_POWER_CONNECTED` no longer reaches a manifest receiver (API 26), and a
 * runtime one only lives while the watcher does. Instead:
 * - a one-shot WorkManager job constrained to **charging**, armed whenever a look finds the phone off the charger; Android
 *   runs it once the phone charges, which [ChargeLog] takes as the plug-in. Re-armed only off the charger, or it would run
 *   again at once;
 * - the battery's sticky `ACTION_BATTERY_CHANGED`, read at every sync ([beforeSend]): free, and the fallback when the job is
 *   late or doesn't run (a charge held at 80 % may not count as "charging" to the job).
 *
 * The state is a few rows in prefs, like `CountdownBlocks`; nothing in it but instants. Not backed up.
 */
object ChargeMonitor {

    private const val PREFS = "charges"
    private const val KEY_STATE = "state"
    private const val WORK_NAME = "charge_plug_in"
    private val gson = Gson()

    /** At the app's start: arms the job if the phone is off the charger, so a first plug-in is seen. Never throws. */
    fun install(context: Context) {
        val app = context.applicationContext
        try {
            if (plugged(app) == false) arm(app)
        } catch (_: Exception) {
            // The first sync's look arms it.
        }
    }

    /** In each sync run, before the send, so a charge that just reached its minimum goes in this run. Never throws. */
    suspend fun beforeSend(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        look(app, ChargeSeen.SAMPLE, nowMs)
        update(app) { ChargeLog.prune(it, nowMs) }
    }

    fun unsent(context: Context): List<ChargeEntry> = ChargeLog.unsent(read(context.applicationContext))

    fun markSent(context: Context, startsMs: Set<Long>, nowMs: Long) =
        update(context.applicationContext) { ChargeLog.markSent(it, startsMs, nowMs) }

    /** A sign-in to another account: the charges were the previous person's nights. */
    fun reset(context: Context) = update(context.applicationContext) { ChargeState() }

    internal suspend fun look(app: Context, seen: ChargeSeen, nowMs: Long = System.currentTimeMillis()) {
        try {
            val plugged = plugged(app) ?: return
            val paused = plugged && Pauses.active(app, nowMs) != null
            var rearm = false
            update(app) { state ->
                val step = ChargeLog.observe(state, nowMs, plugged, seen, paused)
                rearm = step.rearm
                step.code?.let { DiagLog.record(app, DiagSource.CHARGE, it, nowMs) }
                step.state
            }
            if (rearm) arm(app)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A missed look costs at most this charge's start; the next sync looks again.
        }
    }

    /** `null` when the battery can't be read. Any power source counts: cable, wireless, dock. */
    private fun plugged(app: Context): Boolean? {
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        return battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    /** `KEEP`: armed once; a job still waiting for the charger is left alone. */
    private fun arm(app: Context) {
        val request = OneTimeWorkRequestBuilder<ChargeWorker>()
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** As kept: Gson leaves a missing field null whatever the Kotlin type says, so both are nullable here. */
    private data class Stored(val open: OpenCharge?, val entries: List<ChargeEntry>?)

    @Synchronized
    private fun update(app: Context, change: (ChargeState) -> ChargeState) {
        val next = change(read(app))
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_STATE, gson.toJson(Stored(next.open, next.entries)))
            .apply()
    }

    @Synchronized
    private fun read(app: Context): ChargeState =
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_STATE, null)?.let {
            try {
                gson.fromJson(it, Stored::class.java)?.let { s -> ChargeState(s.open, s.entries.orEmpty()) }
            } catch (_: Exception) {
                null
            }
        } ?: ChargeState()
}

/** Runs once the phone charges after [ChargeMonitor] armed it: the plug-in, as near as Android tells. */
class ChargeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ChargeMonitor.look(applicationContext, ChargeSeen.JOB)
        return Result.success()
    }
}
