package com.timeorganizer.usagetracker.blockend

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.capture.CaptureSender
import com.timeorganizer.usagetracker.data.api.dto.AndroidRuleTarget
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.diag.Decisions
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.drift.DriftPolicy
import com.timeorganizer.usagetracker.drift.DriftSitting
import com.timeorganizer.usagetracker.ignore.IgnoreStore
import com.timeorganizer.usagetracker.loops.LoopPreferences
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.notify.PhoneSilence
import com.timeorganizer.usagetracker.now.NowClient
import com.timeorganizer.usagetracker.now.NowFacts
import com.timeorganizer.usagetracker.nudge.NudgeAnswer
import com.timeorganizer.usagetracker.nudge.NudgeKind
import com.timeorganizer.usagetracker.nudge.NudgeLog
import com.timeorganizer.usagetracker.ramp.StartRampMonitor
import com.timeorganizer.usagetracker.usagestats.UsageStatsCollector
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
 * Carries out [BlockEndPolicy]: brings it `/now`, the phone's own use of the block's apps, its silence and the "Phone away"
 * timer, posts or withdraws the heads-up, tells the start ramp which block it named, and plans the wake before the next end.
 *
 * **When it runs.** At the wake (an alarm at `end − 5 min`, re-planned from every answer — [BlockEndNotifier]), when the
 * policy asks to look again (a hold, a block not yet known to be under way, the shown block's end — an in-process delay),
 * after every sync, on a button, on a changed setting, and once per process start. Before the start ramp wherever both run,
 * so a block the heads-up named is announced before the ramp looks at it.
 *
 * **Outside the 10-minute gap** (`NudgeGap`): it neither records nor asks, or it would hold back the next block's ramp. No
 * watcher: the hold lasts at most the four minutes left, looked at each minute.
 *
 * Off — the alarm cancelled — when the switch is off, signed out, or the heads-up has nothing to be posted with. It never
 * throws into its callers and logs no names: activity names and the note are personal.
 */
object BlockEndMonitor {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    /** The pending look-again; replaced on every evaluation. Guarded by [mutex]. */
    private var recheck: Job? = null

    /** From `TimeOrganizerApp.onCreate`, before the start ramp's. */
    fun install(context: Context) {
        appContext = context.applicationContext
        kick(context)
    }

    /** Decides again soon, off the caller's thread — a changed setting. */
    fun kick(context: Context? = null) {
        val app = context?.applicationContext ?: appContext ?: return
        scope.launch { evaluateSafely(app) }
    }

    /** After a sync run, inline: the worker keeps the process for it. */
    suspend fun afterSync(context: Context) = evaluateSafely(context.applicationContext)

    /**
     * One of [BlockEndActionReceiver.ACTIONS] for [blockId]; [note] is the inline reply's text. The returned job ends once
     * the state is written, a note queued and the evaluation after it has run; the receiver holds its broadcast for that only
     * within `BROADCAST_BUDGET_MS`.
     */
    fun onAction(context: Context, action: String, blockId: Long, note: CharSequence?): Job {
        val app = context.applicationContext
        return scope.launch {
            if (action != BlockEndActionReceiver.ACTION_WAKE) {
                try {
                    mutex.withLock {
                        val prefs = BlockEndPreferences(app)
                        prefs.state = BlockEndPolicy.answered(prefs.state)
                        // The reply's spinner stops only when the notification is updated or goes; it goes.
                        if (action != BlockEndActionReceiver.ACTION_DISMISSED) BlockEndNotifier.cancel(app)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A button that couldn't be saved changes nothing; the block was settled when it was posted.
                }
                NudgeLog.answered(
                    app, NudgeKind.BLOCK_END,
                    when (action) {
                        BlockEndActionReceiver.ACTION_NOTE -> NudgeAnswer.NOTE
                        BlockEndActionReceiver.ACTION_DISMISSED -> NudgeAnswer.SWIPED
                        else -> NudgeAnswer.OK
                    }
                )
                if (action == BlockEndActionReceiver.ACTION_NOTE) keepNote(app, blockId, note)
            }
            evaluateSafely(app)
        }
    }

    /** An account switch: the blocks were the previous person's. */
    suspend fun reset(context: Context) {
        val app = context.applicationContext
        mutex.withLock {
            BlockEndPreferences(app).state = BlockEndState.NONE
            BlockEndNotifier.cancel(app)
            BlockEndNotifier.scheduleWake(app, null)
        }
    }

    /** The note goes to the queue on disk first, then to the server; a blank reply keeps nothing. */
    private suspend fun keepNote(app: Context, blockId: Long, note: CharSequence?) {
        val kept = try {
            CaptureSender.stopNote(app, blockId, note)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        DiagLog.record(app, DiagSource.BLOCK_END, if (kept) "note-queued" else "note-empty")
        if (kept) {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, R.string.block_end_note_kept, Toast.LENGTH_SHORT).show()
            }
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
        val prefs = BlockEndPreferences(app)
        val now = System.currentTimeMillis()

        val signedIn = AuthPreferences.get(app).isLoggedIn
        val canPost = Notifications.canPost(app, Notifications.CHANNEL_BLOCK_END)
        val enabled = prefs.enabled && signedIn && canPost
        val facts = if (enabled) NowClient.get(now) else null

        val ruleActivities = if (facts != null && aWarningIsDue(facts, now)) ruleActivities(app) else emptyMap()
        val sittings = phoneSittings(app, ruleActivities.keys, now)

        val callOrDnd = PhoneSilence.now(app)
        val car = PhoneSilence.driving(app)
        val input = BlockEndInput(
            nowMs = now,
            enabled = enabled,
            blocks = prefs.blocks,
            facts = facts,
            sittings = sittings,
            ruleActivities = ruleActivities,
            locallySilent = callOrDnd || car,
            awayUntilMs = LoopPreferences(app).state.awayUntilMs
        )
        val step = BlockEndPolicy.decide(prefs.state, input)
        prefs.state = step.state
        if (step.cancel) {
            BlockEndNotifier.cancel(app)
            NudgeLog.takenDown(app, NudgeKind.BLOCK_END, now)
        }
        step.post?.let { nudge ->
            BlockEndNotifier.post(app, nudge)
            // Prompt 29: the heads-up has only its answer; taken down at the block's end it expired with it.
            NudgeLog.posted(app, NudgeKind.BLOCK_END, now, plannerTaskId = nudge.block.plannerTaskId, blockEndMs = nudge.block.endMs)
            // The next block's ramp waits a few minutes into it and asks only if the user hasn't moved on (decision 33-1).
            BlockEndPolicy.handsOverTo(nudge)?.let { StartRampMonitor.announce(app, it, now).join() }
        }

        // Prompt 24's decision log: codes only.
        val decision = when {
            !enabled -> Decisions.off(prefs.enabled, signedIn, canPost)
            facts == null -> Decisions.NO_ANSWER
            step.post != null -> Decisions.POSTED
            step.cancel -> Decisions.WITHDRAWN
            step.heldBy.isNotEmpty() -> Decisions.held(
                server = BlockEndHold.SERVER in step.heldBy,
                callOrDnd = BlockEndHold.LOCAL in step.heldBy && callOrDnd,
                car = BlockEndHold.LOCAL in step.heldBy && car,
                away = BlockEndHold.AWAY in step.heldBy,
                desk = BlockEndHold.DESK in step.heldBy
            )
            step.leftToDesk -> LEFT_TO_DESK
            else -> null
        }
        decision?.let { DiagLog.record(app, DiagSource.BLOCK_END, it, now) }

        // Without an answer the wake is left as it was: a flaky network must not lose a block's end.
        if (!enabled || facts != null) BlockEndNotifier.scheduleWake(app, step.wakeAtMs)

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

    /** A block covering now ends within the lead: only then is the usage log worth reading. */
    private fun aWarningIsDue(facts: NowFacts, nowMs: Long): Boolean =
        (facts.current + listOfNotNull(facts.next)).any { it.startMs <= nowMs && it.endMs - nowMs in 0..BlockEndPolicy.LEAD_MS }

    /** The mapped apps' sittings, through the drift nudge's reader: the same `SessionBuilder` the sessions come from. */
    private fun phoneSittings(app: Context, packages: Set<String>, nowMs: Long): List<DriftSitting> {
        if (packages.isEmpty()) return emptyList()
        return try {
            DriftPolicy.sittings(UsageStatsCollector(app).events(nowMs - DriftPolicy.LOOKBACK_MS, nowMs), nowMs, packages)
        } catch (_: SecurityException) {
            emptyList() // usage access is off; the status screen says so
        }
    }

    /** Package → activity, from the cached rules the sync keeps fresh, as the drift nudge reads them. */
    private fun ruleActivities(app: Context): Map<String, Long> =
        IgnoreStore.get(app).state().rules
            .filter { it.target == AndroidRuleTarget.ACTIVITY }
            .mapNotNull { rule -> rule.activityId?.let { rule.packageName to it } }
            .toMap()

    /** The desk was in use when the warning came due: its own heads-up spoke there (decision 33-2). */
    private const val LEFT_TO_DESK = "left-to-desk"
}
