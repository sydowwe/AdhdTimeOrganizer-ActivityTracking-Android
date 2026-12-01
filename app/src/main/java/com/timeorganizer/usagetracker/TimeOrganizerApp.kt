package com.timeorganizer.usagetracker

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.BackoffPolicy
import androidx.work.OutOfQuotaPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import com.timeorganizer.usagetracker.blockend.BlockEndMonitor
import com.timeorganizer.usagetracker.breaks.BreakMonitor
import com.timeorganizer.usagetracker.budget.BudgetMonitor
import com.timeorganizer.usagetracker.charge.ChargeMonitor
import com.timeorganizer.usagetracker.chime.ChimeMonitor
import com.timeorganizer.usagetracker.data.api.RetrofitClient
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.drift.DriftMonitor
import com.timeorganizer.usagetracker.focus.FocusModeMonitor
import com.timeorganizer.usagetracker.loops.LoopMonitor
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.push.PushRegistrar
import com.timeorganizer.usagetracker.push.PushSetup
import com.timeorganizer.usagetracker.ramp.StartRampMonitor
import com.timeorganizer.usagetracker.util.Constants
import com.timeorganizer.usagetracker.worker.UsageSyncWorker
import java.util.concurrent.TimeUnit

class TimeOrganizerApp : Application() {

    override fun onCreate() {
        super.onCreate()
        RetrofitClient.init(this)
        // Firebase by hand, before anything can ask it for a token (prompt 22); nothing at all on a build without its settings.
        PushSetup.init(this)
        Notifications.createChannels(this)
        // Right after the channels: it puts back their "override Do Not Disturb" while the focus mode runs (prompt 30).
        FocusModeMonitor.install(this)
        BreakMonitor.install(this)
        ChimeMonitor.install(this)
        LoopMonitor.install(this)
        // Before the ramp: a block the heads-up names is announced before the ramp looks at it (prompt 33).
        BlockEndMonitor.install(this)
        // Before the drift nudge: a block's start doesn't come again (decision 10-8).
        StartRampMonitor.install(this)
        DriftMonitor.install(this)
        BudgetMonitor.install(this)
        // Prompt 37: arms the plug-in job if the phone is off the charger.
        ChargeMonitor.install(this)
        enqueuePeriodicSync(this)
        PushRegistrar.enqueue(this)
        syncOnLeavingTheApp()
    }

    /**
     * When the app's last screen goes to the background (prompt 24), a sync, so what the user just saw counted is on the
     * server within a minute rather than at the next period. The process's stop, not the status screen's: that one also
     * stops each time it opens one of the app's own screens. Signed out there is nothing to send.
     */
    private fun syncOnLeavingTheApp() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                if (AuthPreferences.get(this@TimeOrganizerApp).isLoggedIn) enqueueSyncOnLeave(this@TimeOrganizerApp)
            }
        })
    }

    companion object {
        /**
         * Every 15 minutes, with no network or battery constraint: recording into the outbox needs neither, and
         * an offline run just leaves its sessions queued. WorkManager reschedules itself after a reboot or an
         * update; a force-stop cancels it until the app is opened again, which this call then restores.
         * `UPDATE` so an install that scheduled the old, network-constrained request gets this one.
         */
        fun enqueuePeriodicSync(context: Context) {
            val request = PeriodicWorkRequestBuilder<UsageSyncWorker>(15, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                Constants.SYNC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        /** "Sync Now": one at a time — a second tap while one is queued or running does nothing. */
        fun enqueueSyncNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                Constants.SYNC_NOW_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<UsageSyncWorker>().build()
            )
        }

        /**
         * The sync on leaving the app: "Sync Now"'s unique name and `KEEP`, so one already queued or running covers it.
         * Expedited on Android 12+ only, falling back to ordinary work once the quota is spent. Below 12 WorkManager runs
         * expedited work as a foreground service, which needs a notification (`getForegroundInfo`) this worker doesn't
         * have, so there it is an ordinary one-off — still minutes sooner than the next period.
         */
        fun enqueueSyncOnLeave(context: Context) {
            val request = OneTimeWorkRequestBuilder<UsageSyncWorker>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            WorkManager.getInstance(context).enqueueUniqueWork(
                Constants.SYNC_NOW_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request.build()
            )
        }
    }
}
