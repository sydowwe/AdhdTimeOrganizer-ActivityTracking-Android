package com.timeorganizer.usagetracker.health

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.timeorganizer.usagetracker.auth.JwtSubject
import com.timeorganizer.usagetracker.data.api.RetrofitClient
import com.timeorganizer.usagetracker.data.api.dto.DoseSlot
import com.timeorganizer.usagetracker.data.api.dto.HealthCheckInRequest
import com.timeorganizer.usagetracker.data.api.dto.HealthDoseRequest
import com.timeorganizer.usagetracker.data.api.dto.HealthDoseResponse
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.data.local.SyncPreferences
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.review.ReviewText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Where a tap was made; the names are the server's. The morning question is only ever a check-in's. */
enum class HealthSource(val wire: String) {
    TILE("AndroidTile"),
    WIDGET("AndroidWidget"),
    QUESTION("AndroidPrompt");

    companion object {
        fun of(wire: String?): HealthSource = entries.firstOrNull { it.wire == wire } ?: TILE
    }
}

/** What became of one tapped dose, as far as the try right after the tap knows. */
sealed interface DoseAnswer {
    data object Logged : DoseAnswer

    /** A dose stood already, taken at [atMs], and nothing changed: "Log another?". */
    data class Already(val atMs: Long) : DoseAnswer

    /** Kept here; sent once the server can be reached. */
    data object Queued : DoseAnswer

    /** The server won't take it. */
    data object Refused : DoseAnswer

    /** It couldn't even be stored on the phone. */
    data object NotStored : DoseAnswer
}

/** What a tap on the tile or the widget's line came to. */
sealed interface TapResult {
    data object Pick : TapResult
    data class Answered(val medicationId: Long, val answer: DoseAnswer) : TapResult
}

/**
 * The doses' and check-ins' queue: a tap is stored in `health.db` first and sent after, at once, then whenever a network is there
 * ([HealthSendWorker]) and after every sync run. What each answer does to a row is [HealthSendRules]'.
 *
 * It all runs in this object's own scope: a tile's service and a dialog may be gone long before the server answers. Health data:
 * the decision log hears only "sent" and "refused", nothing else hears anything.
 */
object HealthSender {

    private const val WORK_NAME = "health_send"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    /** The taps someone is still waiting on, by `writeId`: whichever pass sends the row completes it. */
    private val awaited = ConcurrentHashMap<String, CompletableDeferred<DoseAnswer>>()

    /** A tap on the tile or the widget's line ([HealthPlan.tap]). [atMs] is when it was tapped, whatever comes before the store. */
    fun tap(context: Context, source: HealthSource, atMs: Long = System.currentTimeMillis()): Deferred<TapResult> {
        val app = context.applicationContext
        return scope.async {
            when (val tap = HealthMonitor.standing(app, atMs).tap()) {
                MedsTap.Pick -> TapResult.Pick
                is MedsTap.Log -> TapResult.Answered(tap.medicationId, logDose(app, tap.medicationId, another = false, source, atMs))
            }
        }
    }

    /** A dose of [medicationId]. [another] says "log another" on purpose; otherwise the server picks the slot. */
    fun dose(
        context: Context, medicationId: Long, another: Boolean, source: HealthSource, atMs: Long = System.currentTimeMillis()
    ): Deferred<DoseAnswer> {
        val app = context.applicationContext
        return scope.async { logDose(app, medicationId, another, source, atMs) }
    }

    /** [stored]: whether it is safe on the phone. [sent]: over once the try right after it is, for a receiver to hold on to. */
    class CheckIn(val stored: Deferred<Boolean>, val sent: Job)

    fun checkIn(context: Context, energy: Int, mood: Int?, source: HealthSource, atMs: Long = System.currentTimeMillis()): CheckIn {
        val app = context.applicationContext
        val row = PendingCheckInEntity(UUID.randomUUID().toString(), energy, mood, atMs, source.wire)
        val stored = scope.async { store { HealthDatabase.get(app).queueDao().insert(row) } }
        val sent = scope.launch {
            if (!stored.await()) return@launch
            HealthMonitor.redraw(app)
            sendNow(app)
        }
        return CheckIn(stored, sent)
    }

    private suspend fun logDose(app: Context, medicationId: Long, another: Boolean, source: HealthSource, atMs: Long): DoseAnswer {
        val row = PendingDoseEntity(UUID.randomUUID().toString(), medicationId, another, atMs, source.wire)
        val answer = CompletableDeferred<DoseAnswer>()
        awaited[row.writeId] = answer
        if (!store { HealthDatabase.get(app).queueDao().insert(row) }) {
            awaited.remove(row.writeId)
            return DoseAnswer.NotStored
        }
        // Answered as soon as the server has, not after Today is read again; a try that ends without an answer left it queued.
        scope.launch {
            try {
                // "Saved, will send", for as long as the server takes.
                HealthMonitor.redraw(app)
                sendNow(app)
            } finally {
                awaited.remove(row.writeId)
                answer.complete(DoseAnswer.Queued)
            }
        }
        return answer.await()
    }

    private suspend fun store(insert: suspend () -> Unit): Boolean = try {
        insert()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** The try right after a tap: a pass over the queue, Today read again, everything redrawn; what is left waits for a network. */
    private suspend fun sendNow(app: Context) {
        try {
            if (sendAll(app)) HealthClient.refresh(app)
            HealthMonitor.redraw(app)
            if (hasWaiting(app)) enqueue(app)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The rows are kept; the next sync tries again.
        }
    }

    /** Sends as soon as a network is there. `KEEP`, as quick capture's: a waiting job reads the whole queue when it runs. */
    fun enqueue(context: Context) {
        val request = OneTimeWorkRequestBuilder<HealthSendWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    suspend fun hasWaiting(context: Context): Boolean {
        val dao = HealthDatabase.get(context).queueDao()
        return dao.doses().isNotEmpty() || dao.checkIns().isNotEmpty()
    }

    /**
     * One pass, the doses first and each queue oldest first; every row is tried once. True when the server answered for at least
     * one, so Today has changed. What is too old goes first, signed out too: a queue nobody signs in for must not be kept.
     */
    suspend fun sendAll(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val dao = HealthDatabase.get(context).queueDao()
            dao.doses().filter { HealthSendRules.tooOld(it.atMs, nowMs) }.forEach { dao.deleteDose(it.writeId) }
            dao.checkIns().filter { HealthSendRules.tooOld(it.atMs, nowMs) }.forEach { dao.deleteCheckIn(it.writeId) }
            if (!isTheirs(context)) return@withContext false

            var answered = false
            val tried = mutableSetOf<String>()
            while (true) {
                val next = dao.doses().firstOrNull { it.writeId !in tried } ?: break
                tried += next.writeId
                val outcome = send(context, next)
                if (outcome == HealthSendOutcome.STOP) return@withContext answered
                if (outcome.settles) {
                    dao.deleteDose(next.writeId)
                    answered = true
                }
            }
            while (true) {
                val next = dao.checkIns().firstOrNull { it.writeId !in tried } ?: break
                tried += next.writeId
                val outcome = send(context, next)
                if (outcome == HealthSendOutcome.STOP) return@withContext answered
                if (outcome.settles) {
                    dao.deleteCheckIn(next.writeId)
                    answered = true
                }
            }
            answered
        }
    }

    private val HealthSendOutcome.settles: Boolean get() = this == HealthSendOutcome.SENT || this == HealthSendOutcome.REFUSED

    /**
     * Whether the signed-in account is the one the queue belongs to. Between another account's sign-in and its reset
     * (`SyncEngine.onSignedIn`) a pass could otherwise send the previous person's check-in as the new one's.
     */
    private fun isTheirs(context: Context): Boolean {
        val account = AuthPreferences.get(context).token?.let(JwtSubject::of) ?: return false
        val recorded = SyncPreferences(context).accountId
        return recorded == null || recorded == account
    }

    private suspend fun send(context: Context, row: PendingDoseEntity): HealthSendOutcome {
        val response = try {
            RetrofitClient.apiService.healthDose(HealthWire.dose(row))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return HealthSendOutcome.STOP
        }
        val outcome = HealthSendRules.classify(response.code(), response.errorBody()?.string())
        record(context, outcome)
        when (outcome) {
            HealthSendOutcome.SENT -> {
                val taken = HealthWire.answered(response.body(), row)
                keep(context, taken.atMs) { it.withDose(row.medicationId, taken.slotId, taken.atMs) }
                awaited[row.writeId]?.complete(if (taken.already) DoseAnswer.Already(taken.atMs) else DoseAnswer.Logged)
            }
            HealthSendOutcome.REFUSED -> awaited[row.writeId]?.complete(DoseAnswer.Refused)
            HealthSendOutcome.WAIT, HealthSendOutcome.STOP -> Unit
        }
        return outcome
    }

    private suspend fun send(context: Context, row: PendingCheckInEntity): HealthSendOutcome {
        val response = try {
            RetrofitClient.apiService.healthCheckIn(HealthWire.checkIn(row))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return HealthSendOutcome.STOP
        }
        val outcome = HealthSendRules.classify(response.code(), response.errorBody()?.string())
        record(context, outcome)
        if (outcome == HealthSendOutcome.SENT) keep(context, row.atMs) { it.withCheckIn() }
        return outcome
    }

    /** What the server just took is laid over the kept Today at once; the read after it brings the server's own. */
    private fun keep(context: Context, atMs: Long, change: (KeptHealth) -> KeptHealth) {
        val prefs = HealthPreferences(context)
        val kept = prefs.kept ?: return
        if (kept.day == HealthDay.of(atMs, ZoneId.systemDefault()).toString()) prefs.keep(change(kept), etag = null)
    }

    private fun record(context: Context, outcome: HealthSendOutcome) {
        when (outcome) {
            HealthSendOutcome.SENT -> DiagLog.record(context, DiagSource.HEALTH, "sent")
            HealthSendOutcome.REFUSED -> DiagLog.record(context, DiagSource.HEALTH, "refused")
            HealthSendOutcome.WAIT, HealthSendOutcome.STOP -> Unit
        }
    }

    /** Sign-out or an account switch: the taps were the previous person's. Needs no lock: a row in flight is already sent. */
    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        val dao = HealthDatabase.get(context).queueDao()
        dao.clearDoses()
        dao.clearCheckIns()
    }
}

/** **Pure.** The queue's rows on the wire, and the dose route's answer read back. */
object HealthWire {

    /** The dose that stands, from the answer; what it leaves out is the row's own. */
    data class Answered(val already: Boolean, val slotId: Long?, val atMs: Long)

    fun dose(row: PendingDoseEntity) = HealthDoseRequest(
        writeId = row.writeId,
        medicationId = row.medicationId,
        slot = if (row.another) DoseSlot.Another else DoseSlot.ServerPicks,
        at = instant(row.atMs),
        status = HealthDoseRequest.TAKEN,
        source = row.source
    )

    fun checkIn(row: PendingCheckInEntity) = HealthCheckInRequest(row.writeId, row.energy, row.mood, instant(row.atMs), row.source)

    /** An outcome the app doesn't know is a 2xx all the same: the dose is on the server. */
    fun answered(response: HealthDoseResponse?, row: PendingDoseEntity): Answered = Answered(
        already = response?.outcome == HealthDoseResponse.ALREADY_LOGGED,
        slotId = response?.slotId,
        atMs = ReviewText.instantMs(response?.alreadyAt) ?: ReviewText.instantMs(response?.at) ?: row.atMs
    )

    fun instant(ms: Long): String = Instant.ofEpochMilli(ms).toString()
}

/** A pass over the queue once a network is there. What has to wait stays queued; the next sync tries again. */
class HealthSendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        HealthMonitor.sendWaiting(applicationContext)
        return Result.success()
    }
}
