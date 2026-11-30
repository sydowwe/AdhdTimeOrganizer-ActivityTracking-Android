package com.timeorganizer.usagetracker.ramp

import android.content.Context
import com.timeorganizer.usagetracker.data.api.RetrofitClient
import com.timeorganizer.usagetracker.data.api.dto.SkipBlockRequest
import com.timeorganizer.usagetracker.data.api.dto.StartBlockRequest
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.diag.Decisions
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.drift.DriftMonitor
import com.timeorganizer.usagetracker.focus.FocusModeMonitor
import com.timeorganizer.usagetracker.loops.LoopPreferences
import com.timeorganizer.usagetracker.notify.NudgeFamily
import com.timeorganizer.usagetracker.notify.NudgeGap
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.notify.PhoneSilence
import com.timeorganizer.usagetracker.now.NowClient
import com.timeorganizer.usagetracker.nudge.NudgeAnswer
import com.timeorganizer.usagetracker.nudge.NudgeKind
import com.timeorganizer.usagetracker.nudge.NudgeLog
import com.timeorganizer.usagetracker.watch.ForegroundChange
import com.timeorganizer.usagetracker.watch.ForegroundWatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Carries out [StartRampPolicy]: brings it `/now`, the phone's own silence and what holds a nudge back, posts or withdraws
 * the ramp, plans the wake at the next block's start, and keeps the watcher on while a due ramp is held.
 *
 * **When it runs.** At the wake (an alarm at the next block's start, or an "In 2 min" — see [StartRampNotifier]), when the
 * policy asks to look again (an in-process delay, so a phone in use hears the start on time even when the alarm comes
 * late), after every sync, on a pickup while a ramp is held (the watcher, reason [WATCH_REASON]), on a button, on a changed
 * setting, and once per process start. Evaluated before the drift nudge wherever both run (decision 10-8).
 *
 * **What holds a due ramp back** besides the server's silence, a running timer and `PhoneSilence` (call, DND, car mode):
 * another kind of nudge in the last 10 minutes ([NudgeGap]) and the loop check's "Phone away" timer, as for the drift nudge.
 *
 * Off — the alarm cancelled and the watcher let go — when the switch is off, signed out, or the ramp has nothing to be
 * posted with. It never throws into its callers and logs nothing: activity names are personal.
 */
object StartRampMonitor {

    /** The watcher's reason; see `ForegroundWatcher.watch`. */
    const val WATCH_REASON = "ramp"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    /** A due ramp is held: the next app to the front (a pickup) is worth a look. */
    @Volatile
    private var held = false

    /** The pending look-again; replaced on every evaluation. Guarded by [mutex]. */
    private var recheck: Job? = null

    /** From `TimeOrganizerApp.onCreate`, before the drift nudge's, so a restarted process looks at the start first. */
    fun install(context: Context) {
        val app = context.applicationContext
        appContext = app
        ForegroundWatcher.addListener { change ->
            if (change is ForegroundChange.CameToFront && held) kick(app)
        }
        kick(app)
    }

    /** Decides again soon, off the caller's thread — a pickup, a changed setting. */
    fun kick(context: Context? = null) {
        val app = context?.applicationContext ?: appContext ?: return
        scope.launch { evaluateSafely(app) }
    }

    /** After a sync run, inline: the worker keeps the process for it. */
    suspend fun afterSync(context: Context) = evaluateSafely(context.applicationContext)

    /**
     * One of [StartRampActionReceiver.ACTIONS] or the activity's Start now, for [blockId]. The returned job ends once the
     * state is written, for Start now and Not this one the planner told, and the evaluation after it (which asks `/now`)
     * has run; the receiver holds its broadcast for that only within `BROADCAST_BUDGET_MS`.
     */
    fun onAction(context: Context, action: String, blockId: Long): Job {
        val app = context.applicationContext
        return scope.launch {
            if (action != StartRampActionReceiver.ACTION_WAKE) {
                try {
                    mutex.withLock {
                        val prefs = StartRampPreferences(app)
                        prefs.state = when (action) {
                            StartRampActionReceiver.ACTION_LATER ->
                                StartRampPolicy.later(prefs.state, blockId, System.currentTimeMillis())
                            StartRampActionReceiver.ACTION_DISMISSED -> StartRampPolicy.dismissed(prefs.state)
                            else -> StartRampPolicy.answered(prefs.state) // Start now, Not this one
                        }
                        if (action != StartRampActionReceiver.ACTION_DISMISSED) StartRampNotifier.cancel(app)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A button that couldn't be saved changes nothing; the block was settled when it was posted.
                }
                NudgeLog.answered(
                    app, NudgeKind.RAMP,
                    when (action) {
                        StartRampActionReceiver.ACTION_LATER -> NudgeAnswer.IN_TWO_MIN
                        StartRampActionReceiver.ACTION_DISMISSED -> NudgeAnswer.SWIPED
                        StartRampActionReceiver.ACTION_NOT_THIS_ONE -> NudgeAnswer.NOT_THIS_ONE
                        else -> NudgeAnswer.START_NOW
                    }
                )
                when (action) {
                    StartRampActionActivity.ACTION_START -> startInPlanner(blockId)
                    StartRampActionReceiver.ACTION_NOT_THIS_ONE -> {
                        DriftMonitor.quietBlock(app, blockId).join()
                        // No silence for a block the user isn't doing (prompt 30): the focus mode ends for it.
                        FocusModeMonitor.endBlock(app, blockId).join()
                        skipInPlanner(blockId)
                    }
                }
            }
            evaluateSafely(app)
        }
    }

    /**
     * The block-end heads-up named [blockId] as next (prompt 33): the ramp doesn't ask at its start, waits a few minutes into
     * it, and asks only if the user hasn't moved on. Another place one nudge writes another's state, as 10-6. The returned
     * job ends once the state is written.
     */
    fun announce(context: Context, blockId: Long, nowMs: Long): Job {
        val app = context.applicationContext
        return scope.launch {
            try {
                mutex.withLock {
                    val prefs = StartRampPreferences(app)
                    prefs.state = StartRampPolicy.announce(prefs.state, blockId, nowMs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not saved: the ramp asks at the block's start, as it would without the heads-up.
            }
        }
    }

    /** An account switch: the blocks and the answers were the previous person's. */
    suspend fun reset(context: Context) {
        val app = context.applicationContext
        mutex.withLock {
            StartRampPreferences(app).state = StartRampState.NONE
            StartRampNotifier.cancel(app)
            StartRampNotifier.scheduleWake(app, null)
            ForegroundWatcher.stop(app, WATCH_REASON)
            held = false
        }
    }

    /**
     * **Start now**'s server half: the block goes in progress. One try: a 409 (finished, skipped meanwhile) and a failure
     * both leave it to the web app, whose own start marks the block too.
     */
    private suspend fun startInPlanner(blockId: Long) {
        try {
            RetrofitClient.apiService.startBlock(StartBlockRequest(blockId))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline: the web app's timer starts the block when it opens.
        }
    }

    /**
     * **Not this one**'s server half: the block is cancelled, so the planner doesn't announce it as missed and the desk doesn't
     * ask about it again. One try: a 409 (started or finished meanwhile) leaves the block as it is, and offline the phone's own
     * half still stands, the block settled and drift quiet.
     */
    private suspend fun skipInPlanner(blockId: Long) {
        try {
            RetrofitClient.apiService.skipBlock(SkipBlockRequest(blockId))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline: the block stays open on the server, as if this button had not reached it.
        }
    }

    private suspend fun evaluateSafely(app: Context) {
        try {
            evaluate(app)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next wake, look or sync tries again.
        }
    }

    private suspend fun evaluate(app: Context) = mutex.withLock {
        val prefs = StartRampPreferences(app)
        val now = System.currentTimeMillis()

        val signedIn = AuthPreferences.get(app).isLoggedIn
        val canPost = Notifications.canPost(app, Notifications.CHANNEL_START_RAMP)
        val enabled = prefs.enabled && signedIn && canPost
        val facts = if (enabled) NowClient.get(now) else null

        val callOrDnd = PhoneSilence.now(app)
        val car = PhoneSilence.driving(app)
        val gapUntil = NudgeGap.heldUntil(app, NudgeFamily.RAMP, now)
        val awayUntil = LoopPreferences(app).state.awayUntilMs?.takeIf { it > now }
        val input = StartRampInput(
            nowMs = now,
            enabled = enabled,
            blocks = prefs.blocks,
            facts = facts,
            locallySilent = callOrDnd || car,
            heldUntilMs = listOfNotNull(gapUntil, awayUntil).maxOrNull()
        )
        val step = StartRampPolicy.decide(prefs.state, input)
        prefs.state = step.state
        if (step.cancel) {
            StartRampNotifier.cancel(app)
            NudgeLog.takenDown(app, NudgeKind.RAMP, now)
        }
        step.post?.let {
            StartRampNotifier.post(app, it)
            NudgeGap.posted(app, NudgeFamily.RAMP, now)
            // Prompt 29: started, skipped or neither is settled by the block's end.
            NudgeLog.posted(app, NudgeKind.RAMP, now, plannerTaskId = it.block.plannerTaskId, blockEndMs = it.block.endMs)
        }
        // Prompt 24's decision log. The policy watches only while a due ramp is held, so that is exact here.
        val decision = when {
            !enabled -> Decisions.off(prefs.enabled, signedIn, canPost)
            facts == null -> Decisions.NO_ANSWER
            step.post != null -> if (step.post.lateByMs >= StartRampPolicy.MINUTE_MS) "posted:late" else Decisions.POSTED
            step.cancel -> Decisions.WITHDRAWN
            step.watchUntilMs != null -> Decisions.held(
                server = facts.silent, callOrDnd = callOrDnd, car = car, gap = gapUntil != null, away = awayUntil != null,
                desk = !facts.deskIdle, timer = facts.timerRunning == true
            )
            else -> null
        }
        decision?.let { DiagLog.record(app, DiagSource.RAMP, it, now) }

        // Without an answer the wake and the watch are left as they were: a flaky network must not lose a block's start.
        if (!enabled || facts != null) {
            StartRampNotifier.scheduleWake(app, step.wakeAtMs)
            held = step.watchUntilMs != null
            val until = step.watchUntilMs
            if (until != null) ForegroundWatcher.watch(app, WATCH_REASON, until) else ForegroundWatcher.stop(app, WATCH_REASON)
        }

        val self = currentCoroutineContext()[Job]
        val previous = recheck
        recheck = step.recheckAtMs?.takeIf { enabled }?.let { atMs ->
            scope.launch {
                delay((atMs - System.currentTimeMillis()).coerceAtLeast(1_000L))
                evaluateSafely(app)
            }
        }
        if (previous !== self) previous?.cancel()
    }
}
