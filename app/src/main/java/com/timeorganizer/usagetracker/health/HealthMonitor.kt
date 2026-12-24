package com.timeorganizer.usagetracker.health

import android.content.Context
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.diag.Decisions
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.loops.LoopPreferences
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.now.NowClient
import com.timeorganizer.usagetracker.today.TodayWidget
import com.timeorganizer.usagetracker.usagestats.UsageStatsCollector
import com.timeorganizer.usagetracker.util.InstalledApps
import com.timeorganizer.usagetracker.util.PermissionHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * Health's one meeting point on the phone: what stands now ([standing]), who is told when it changes ([changes] for an open tile,
 * the widget and the morning question), and the step after every sync. Never throws into its callers, and logs no health data.
 */
object HealthMonitor {

    /** A tile looks again when the shade opens, but not at every opening: the last read is good for a minute. */
    private const val LOOK_AGAIN_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val changeCount = MutableStateFlow(0L)

    /** Counts up whenever the tile may say something else. */
    val changes: StateFlow<Long> = changeCount.asStateFlow()

    /** Today and the taps still waiting, at one moment; empty while signed out. */
    class Standing(
        val today: KeptHealth?,
        private val doses: List<PendingDose>,
        private val checkInsMs: List<Long>,
        private val nowMs: Long,
        private val zone: ZoneId
    ) {
        fun face(): MedsFace = HealthPlan.face(today, doses, nowMs, zone)
        fun tap(): MedsTap = HealthPlan.tap(today, doses, nowMs, zone)
        fun widget(): MedsWords = HealthPlan.widget(today, doses, nowMs, zone)
        fun widgetChangesMs(): List<Long> = HealthPlan.widgetChangesMs(today, doses, nowMs, zone)
        fun asksEnergy(): Boolean = HealthPlan.asksEnergy(today, checkInsMs, nowMs, zone)
        fun checkInPending(): Boolean = HealthPlan.checkedInHere(checkInsMs, nowMs, zone)
    }

    suspend fun standing(context: Context, nowMs: Long = System.currentTimeMillis()): Standing = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        if (!AuthPreferences.get(context).isLoggedIn) return@withContext Standing(null, emptyList(), emptyList(), nowMs, zone)
        val dao = HealthDatabase.get(context).queueDao()
        Standing(
            today = HealthPlan.today(HealthPreferences(context).kept, nowMs, zone),
            doses = dao.doses().map { PendingDose(it.medicationId, it.atMs) },
            checkInsMs = dao.checkIns().map { it.atMs },
            nowMs = nowMs,
            zone = zone
        )
    }

    /** Something changed here: an open tile and the widget draw again, and an answered question goes. */
    suspend fun redraw(context: Context) {
        settle(context)
        TodayWidget.refresh(context)
    }

    private suspend fun settle(context: Context) {
        quietly {
            changeCount.update { it + 1 }
            val signedIn = AuthPreferences.get(context).isLoggedIn
            val now = standing(context)
            val answered = now.checkInPending() || now.today?.let { !it.askEnergy || !it.firstUnlockCheckIn } == true
            // On a stale day it is left alone: it ends by itself at 04:00.
            if (!signedIn || answered) EnergyQuestion.cancel(context)
        }
    }

    /** The shade opened on the tile: what is kept is drawn at once, and the server is asked behind it. */
    fun look(context: Context) {
        val app = context.applicationContext
        scope.launch {
            quietly { if (HealthClient.refresh(app, maxAgeMs = LOOK_AGAIN_MS)) redraw(app) }
        }
    }

    /** A button on one of Health's pushes was carried out (Done on a dose): the server's Today has moved. */
    suspend fun afterPushAction(context: Context) = quietly {
        HealthClient.refresh(context)
        redraw(context)
    }

    /** [HealthSendWorker]'s run: a network is there again. */
    suspend fun sendWaiting(context: Context) = quietly {
        if (HealthSender.sendAll(context)) HealthClient.refresh(context)
        redraw(context)
    }

    /**
     * After a sync run: the queue, then Today, then the morning question. The widget isn't drawn here: `TodayWidget.afterSync`
     * comes last in the run and reads what this kept.
     */
    suspend fun afterSync(context: Context, nowMs: Long = System.currentTimeMillis()) = quietly {
        HealthSender.sendAll(context, nowMs)
        if (AuthPreferences.get(context).isLoggedIn) {
            HealthClient.refresh(context)
            settle(context)
            askInTheMorning(context, nowMs)
        } else {
            // A session that ended by itself: what was kept goes, the taps wait a day for the same person to sign in again.
            HealthPreferences(context).clear()
            settle(context)
        }
    }

    private suspend fun askInTheMorning(context: Context, nowMs: Long) {
        val prefs = HealthPreferences(context)
        if (prefs.kept?.firstUnlockCheckIn != true) return
        val zone = ZoneId.systemDefault()
        // Heard at every sync, because tomorrow's is only known today (see MorningQuestion).
        prefs.wakeUps = MorningQuestion.keepWakeUps(prefs.wakeUps, NowClient.get(nowMs)?.nextWakeUpMs, nowMs, zone)

        val standing = standing(context, nowMs)
        val today = standing.today
        if (today == null || !MorningQuestion.mayAsk(today, standing.checkInPending(), prefs.askedDay)) return
        val morningMs = MorningQuestion.morningMs(prefs.wakeUps, nowMs, zone)
        if (nowMs < morningMs || !PermissionHelper.hasUsageStatsPermission(context)) return
        val unlockMs = MorningQuestion.firstUnlockMs(
            UsageStatsCollector(context).events(morningMs, nowMs), morningMs,
            LoopPreferences(context).sawUnlock, InstalledApps(context).homePackages + context.packageName
        )
        if (!MorningQuestion.due(unlockMs, nowMs)) return
        if (!Notifications.canPost(context, Notifications.CHANNEL_ENERGY_QUESTION)) {
            Decisions.off(switchOn = true, signedIn = true, canPost = false)?.let { DiagLog.record(context, DiagSource.HEALTH, it, nowMs) }
            return
        }
        // Before it is shown: a process killed in between costs the question, never brings it twice.
        prefs.askedDay = today.day
        EnergyQuestion.post(context, HealthDay.endMs(HealthDay.of(nowMs, zone), zone) - nowMs)
        DiagLog.record(context, DiagSource.HEALTH, Decisions.POSTED, nowMs)
    }

    /** Sign-out by hand: everything goes, the waiting taps too. */
    fun signedOut(context: Context): Job {
        val app = context.applicationContext
        return scope.launch { reset(app) }
    }

    /** An account switch (`SyncEngine.onSignedIn`), or a sign-out: the previous person's day. */
    suspend fun reset(context: Context) = quietly {
        HealthPreferences(context).clear()
        EnergyQuestion.cancel(context)
        HealthSender.clear(context)
        redraw(context)
    }

    private suspend fun quietly(work: suspend () -> Unit) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next sync catches up.
        }
    }
}
