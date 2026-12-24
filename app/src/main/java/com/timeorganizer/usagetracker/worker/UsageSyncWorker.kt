package com.timeorganizer.usagetracker.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.timeorganizer.usagetracker.blockend.BlockEndMonitor
import com.timeorganizer.usagetracker.breaks.BreakMonitor
import com.timeorganizer.usagetracker.budget.BudgetMonitor
import com.timeorganizer.usagetracker.capture.CaptureSender
import com.timeorganizer.usagetracker.chime.ChimeMonitor
import com.timeorganizer.usagetracker.drift.DriftMonitor
import com.timeorganizer.usagetracker.focus.FocusModeMonitor
import com.timeorganizer.usagetracker.health.HealthMonitor
import com.timeorganizer.usagetracker.loops.LoopMonitor
import com.timeorganizer.usagetracker.pause.PauseNotifier
import com.timeorganizer.usagetracker.push.PushRegistrar
import com.timeorganizer.usagetracker.ramp.StartRampMonitor
import com.timeorganizer.usagetracker.review.EveningReviewRunner
import com.timeorganizer.usagetracker.sync.SyncEngine
import com.timeorganizer.usagetracker.today.TodayWidget
import com.timeorganizer.usagetracker.update.UpdateChecker
import com.timeorganizer.usagetracker.watch.CountdownBlocks
import kotlinx.coroutines.CancellationException

/**
 * Runs [SyncEngine]. A run that has to wait (offline, signed out, server busy) is still a success: its
 * sessions are in the outbox and the next period picks them up, so a retry with backoff would add nothing.
 * Only an unexpected failure asks WorkManager to retry.
 */
class UsageSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        // Budget stages said offline are claimed first, so the sync carrying their time finds them said (13-1). Never throws.
        BudgetMonitor.beforeSync(applicationContext)
        SyncEngine(applicationContext).run()
        // A pause "until I resume" is shown again once a day; an ended one's notification goes. Never throws.
        PauseNotifier.afterSync(applicationContext)
        // Quick capture's queue: anything the network-bound job hasn't sent yet (signed in again, back online). Never throws.
        CaptureSender.afterSync(applicationContext)
        // Push (prompt 22): the daily "still here" registration, or a first one the sign-in's job missed. Only enqueues.
        PushRegistrar.enqueue(applicationContext)
        askEveningReview()
        // Re-arms the watcher for a block or recent desk work, and ends a break the desk has come back from. Never throws.
        BreakMonitor.afterSync(applicationContext)
        // Refreshes the distraction list and re-arms the watcher after a reboot. Never throws.
        ChimeMonitor.afterSync(applicationContext)
        // Closes a loop that is over and re-arms the watcher after a reboot. Never throws.
        LoopMonitor.afterSync(applicationContext)
        // The focus mode (prompt 30): on for a block a missed wake left quiet, off for one that left the plan; before the
        // nudges, so they find it as it should be. Never throws.
        FocusModeMonitor.afterSync(applicationContext)
        // Plans the wake before the next block's end and warns about one ending; before the ramp, so a block it names is
        // announced before the ramp looks at it (prompt 33). Never throws.
        BlockEndMonitor.afterSync(applicationContext)
        // Plans the wake at the next block's start and says a start missed while asleep; before drift (10-8). Never throws.
        StartRampMonitor.afterSync(applicationContext)
        // Arms the watcher through a block (or one starting soon) and withdraws a nudge whose block is over. Never throws.
        DriftMonitor.afterSync(applicationContext)
        // Reads the budgets' figures again (the sync moved them) and says a limit the phone's time crossed. Never throws.
        BudgetMonitor.afterSync(applicationContext)
        // Release builds: once a day, is a newer production build published? One notification per version. Never throws.
        UpdateChecker.afterSync(applicationContext)
        // The blocks the watcher's notification counts down (prompt 32), from the `/now` answer the monitors just read. Never
        // throws.
        CountdownBlocks.afterSync(applicationContext)
        // Health: the waiting doses and check-ins, then today's from the server, then the morning's energy question; before the
        // widget, which draws what this kept. Never throws.
        HealthMonitor.afterSync(applicationContext)
        // The home-screen widget, last: today's total as this run read it, and the block from `/now`. Never throws.
        TodayWidget.afterSync(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }

    /**
     * After the sync, so the sessions the question is about were just sent. Never fails the run: a review that could
     * not be asked is tried again at the next one, inside its window.
     */
    private suspend fun askEveningReview() {
        try {
            EveningReviewRunner(applicationContext).run()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The sync succeeded; the review waits for the next run.
        }
    }
}
