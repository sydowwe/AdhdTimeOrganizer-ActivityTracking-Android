package com.timeorganizer.usagetracker.focus

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.now.NowClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Carries out [FocusModePolicy] (prompt 30): brings it `/now`'s blocks, the access, and what Android says the mode is; turns
 * the mode on or off through [FocusModeController]; marks the nudge channels to get through it while the feature runs; and
 * plans the next wake.
 *
 * **When it runs.** At its wake (an alarm at the running block's end or the next admitted block's start, `setAndAllowWhileIdle`:
 * inexact, a little late in Doze, never early, no permission), when Android says the mode changed or the access did
 * ([FocusModeReceiver]), after every sync, on the card, when the start ramp's **Not this one** skips a block, and once per
 * process start. No watcher and no look-again: nothing between those changes what the mode should be.
 *
 * Off — the mode taken out of Android's settings and the alarm cancelled — when the switch is off or signed out. Without
 * access it does nothing but say so (`no-access`): Android removes an app's modes with its access. It never throws into its
 * callers and logs codes only.
 */
object FocusModeMonitor {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    /** From `TimeOrganizerApp.onCreate`, before the nudges, so a block's mode is on before they look. */
    fun install(context: Context) {
        val app = context.applicationContext
        appContext = app
        listenForFilterChanges(app)
        kick(context)
    }

    /**
     * Android's Do Not Disturb filter changed (`ACTION_INTERRUPTION_FILTER_CHANGED`, delivered only to a receiver registered
     * at run time, so it lives while the process does — the watcher keeps it through most blocks). Without the Modes API it
     * is how the user's turn-off from the tile is heard at once, and the grey screen goes with it rather than at the next sync.
     * The app's own changes come back here too and are ignored ([FocusRules.isEcho]).
     */
    private fun listenForFilterChanges(app: Context) {
        try {
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (!FocusPreferences(context).enabled) return
                        if (FocusRules.isEcho(System.currentTimeMillis(), FocusModeController.lastWriteMs)) return
                        onBroadcast(context)
                    }
                },
                IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
            // The sync, the wake and opening the app still notice a change.
        }
    }

    /** Decides again soon, off the caller's thread: a changed setting, the card shown. */
    fun kick(context: Context? = null) {
        val app = context?.applicationContext ?: appContext ?: return
        scope.launch { evaluateSafely(app) }
    }

    /** After a sync run, inline: the worker keeps the process for it. */
    suspend fun afterSync(context: Context) = evaluateSafely(context.applicationContext)

    /** A broadcast's evaluation is queued and hasn't started yet. */
    private val broadcastPending = AtomicBoolean(false)

    /**
     * The wake, or Android saying the mode or the access changed. The job ends once the evaluation has run; `null` when one
     * queued by an earlier broadcast hasn't started yet and covers this one.
     */
    fun onBroadcast(context: Context): Job? {
        if (!broadcastPending.compareAndSet(false, true)) return null
        val app = context.applicationContext
        return scope.launch {
            broadcastPending.set(false)
            evaluateSafely(app)
        }
    }

    /** The card's "End for this block": the mode goes off and stays off until the next block (decision 30-5). */
    fun endThisBlock(context: Context): Job = endWith(context) { state, nowMs ->
        state.onForBlockId?.let { FocusModePolicy.end(state, it, nowMs) } ?: state
    }

    /** The start ramp's **Not this one** skipped [blockId]: no silence for a block the user isn't doing. */
    fun endBlock(context: Context, blockId: Long): Job = endWith(context) { state, nowMs -> FocusModePolicy.end(state, blockId, nowMs) }

    /** An account switch: the blocks were the previous person's. The switch and the mode stay; the mode goes off for now. */
    suspend fun reset(context: Context) {
        val app = context.applicationContext
        mutex.withLock {
            val prefs = FocusPreferences(app)
            prefs.state = FocusState.NONE
            prefs.ruleId?.let { FocusModeController.set(app, it, on = false) }
            Grayscale.reconcile(app, prefs, wantForBlock = null)
            scheduleWake(app, null)
        }
    }

    /** What the card shows: why the mode isn't running, or until when it is on. Cheap: prefs and two system reads. */
    fun status(context: Context): FocusStatus {
        val prefs = FocusPreferences(context)
        val access = FocusModeController.hasAccess(context)
        val off = when {
            !prefs.enabled -> FocusOff.SWITCH
            !AuthPreferences.get(context).isLoggedIn -> FocusOff.SIGNED_OUT
            !access -> FocusOff.NO_ACCESS
            prefs.ruleId?.let { FocusModeController.ruleEnabled(context, it) } == false -> FocusOff.RULE_DISABLED
            else -> null
        }
        val state = prefs.state
        val onUntil = if (off == null && state.onForBlockId != null) state.onUntilMs else null
        val unbypassed = if (off == null) Notifications.focusChannelsNotThrough(context) else 0
        return FocusStatus(off, onUntil, unbypassed)
    }

    private fun endWith(context: Context, change: (FocusState, Long) -> FocusState): Job {
        val app = context.applicationContext
        return scope.launch {
            try {
                mutex.withLock {
                    val prefs = FocusPreferences(app)
                    prefs.state = change(prefs.state, System.currentTimeMillis())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Nothing saved: the mode follows the plan as before.
            }
            evaluateSafely(app)
        }
    }

    private suspend fun evaluateSafely(app: Context) {
        try {
            evaluate(app)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next wake, broadcast or sync tries again.
        } catch (_: LinkageError) {
            // An Android API the phone's maker left out (1.9.0's NoSuchMethodError on One UI 7): never crash the app over the
            // focus mode — it starts on every launch, so one missing method made the app unopenable.
            DiagLog.record(app, DiagSource.FOCUS, "missing-api")
        }
    }

    private suspend fun evaluate(app: Context) = mutex.withLock {
        val prefs = FocusPreferences(app)
        val now = System.currentTimeMillis()

        val switchOn = prefs.enabled
        val signedIn = AuthPreferences.get(app).isLoggedIn
        val access = FocusModeController.hasAccess(app)
        val running = switchOn && signedIn && access

        val ruleId = if (running) FocusModeController.ensure(app, prefs, prefs.grey) else prefs.ruleId
        val ruleEnabled = ruleId != null && FocusModeController.ruleEnabled(app, ruleId)
        val readsOn = if (access) ruleId?.let { FocusModeController.readsOn(app, it) } else null
        val heard = if (running && ruleEnabled) NowClient.get(now)?.let(FocusBlock::fromFacts) else null

        val step = FocusModePolicy.decide(
            prefs.state,
            FocusInput(now, switchOn, signedIn, access, ruleEnabled, prefs.blocks, heard, readsOn)
        )
        prefs.state = step.state

        when (step.action) {
            FocusAction.TURN_ON -> ruleId?.let { FocusModeController.set(app, it, on = true) }
            FocusAction.TURN_OFF -> ruleId?.let { FocusModeController.set(app, it, on = false) }
            FocusAction.NONE -> Unit
        }
        val removed = step.removeRule && prefs.ruleId != null
        if (step.removeRule) FocusModeController.remove(app, prefs)

        // The nudges and the server's timer and Health pushes get through only while it runs (decision 30-3); otherwise as before.
        Notifications.applyFocusBypass(app, running)

        // The grey screen without the Modes API (decision 30-7): color correction, for the block the mode runs for. Where the
        // Modes API exists the mode's own device effect does it (`FocusModeController.ensure`).
        val greyFor = step.state.onForBlockId.takeIf { running && prefs.grey && !FocusModeController.supportsGrey }
        Grayscale.reconcile(app, prefs, greyFor)

        // Prompt 24's decision log: codes only, as the prompt names them (`focus on` / `focus off` / `focus no-access`).
        val decision = when {
            step.off == FocusOff.NO_ACCESS -> NO_ACCESS
            step.off == FocusOff.RULE_DISABLED -> RULE_DISABLED
            removed -> if (step.off == FocusOff.SWITCH) "off:switch" else "off:signed-out"
            step.endedByUser -> ENDED_BY_USER
            step.action == FocusAction.TURN_ON -> ON
            step.action == FocusAction.TURN_OFF -> OFF
            else -> null
        }
        decision?.let { DiagLog.record(app, DiagSource.FOCUS, it, now) }

        scheduleWake(app, step.wakeAtMs)
    }

    /** Replaces the planned wake; `null` cancels it. */
    private fun scheduleWake(context: Context, atMs: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        // When it was planned rides along for the diagnostics; extras don't change which PendingIntent this is.
        val wake = PendingIntent.getBroadcast(
            context,
            REQUEST_WAKE,
            Intent(context, FocusModeReceiver::class.java)
                .setAction(FocusModeReceiver.ACTION_WAKE)
                .putExtra(FocusModeReceiver.EXTRA_PLANNED_MS, atMs ?: 0L),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (atMs == null) alarms.cancel(wake) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, wake)
    }

    private const val REQUEST_WAKE = 300

    private const val ON = "on"
    private const val OFF = "off"
    private const val NO_ACCESS = "no-access"
    private const val RULE_DISABLED = "rule-disabled"
    private const val ENDED_BY_USER = "ended-by-user"
}

/** The card's line: why the mode isn't running ([off]), until when it is on, how many nudge channels can't get through. */
data class FocusStatus(val off: FocusOff?, val onUntilMs: Long?, val channelsNotThrough: Int)
