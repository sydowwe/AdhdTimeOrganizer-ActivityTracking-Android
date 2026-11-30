package com.timeorganizer.usagetracker.nudge

import android.content.Context
import com.timeorganizer.usagetracker.chime.ChimeSchedule
import com.timeorganizer.usagetracker.now.NowClient
import com.timeorganizer.usagetracker.usagestats.Pickups
import com.timeorganizer.usagetracker.usagestats.UsageStatsCollector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/**
 * Where the nudges record what they posted and what became of it (prompt 29), and where the sync settles what followed
 * ([settle], before it sends). Every call is best-effort: a nudge that couldn't be recorded is a gap in the user's numbers,
 * never a reason for the nudge itself to fail, so nothing here throws.
 *
 * The rules are [NudgeRows] and [NudgeOutcome] (pure); this reads the usage log and `/now` for them and keeps the rows in
 * `nudges.db`.
 */
object NudgeLog {

    private val mutex = Mutex()

    /**
     * A nudge went up. [plannerTaskId] for drift, the ramp and the heads-up; [blockEndMs] for the ramp and the heads-up;
     * [packageName] for drift and the chime; [countedPackages] the apps a drift, chime or limit outcome is read over.
     */
    suspend fun posted(
        context: Context,
        kind: NudgeKind,
        atMs: Long,
        plannerTaskId: Long? = null,
        blockEndMs: Long? = null,
        packageName: String? = null,
        budgetId: Long? = null,
        countedPackages: Collection<String> = emptyList()
    ) = safely {
        val dao = NudgeDatabase.get(context).nudgeDao()
        val repeat = NudgeRows.isRepeat(dao.latest(kind.name), kind, plannerTaskId, atMs)
        val until = when (kind) {
            NudgeKind.BLOCK_END -> blockEndMs ?: atMs
            else -> NudgeOutcome.settlesAtMs(kind, atMs, blockEndMs, ZoneId.systemDefault())
        }
        // What is known at the post: the chime clears itself in 6 s, the limit has no way to answer; the break and the
        // heads-up settle nothing on the phone.
        val answer = when (kind) {
            NudgeKind.CHIME -> NudgeAnswer.EXPIRED
            NudgeKind.LIMIT -> NudgeAnswer.NONE
            else -> null
        }
        dao.insert(
            NudgeEntity(
                kind = kind.name,
                postedMs = atMs,
                repeat = repeat,
                answer = answer?.name,
                answeredMs = if (kind == NudgeKind.CHIME) atMs + CHIME_SHOWN_MS else null,
                untilMs = until,
                settled = kind == NudgeKind.BREAK || kind == NudgeKind.BLOCK_END,
                packageName = packageName,
                plannerTaskId = plannerTaskId,
                budgetId = budgetId,
                countedPackages = NudgeRows.joinPackages(countedPackages)
            )
        )
    }

    /** A button or a swipe on the latest [kind] still up. The first answer stands. */
    suspend fun answered(context: Context, kind: NudgeKind, answer: NudgeAnswer, atMs: Long = System.currentTimeMillis()) = safely {
        val dao = NudgeDatabase.get(context).nudgeDao()
        val row = dao.open(kind.name) ?: return@safely
        NudgeRows.answered(row, answer, atMs)?.let { dao.update(it) }
    }

    /** The app took [kind]'s notification down: withdrawn, or gone with its block ([NudgeOutcome.takenDown]). */
    suspend fun takenDown(context: Context, kind: NudgeKind, atMs: Long = System.currentTimeMillis()) = safely {
        val dao = NudgeDatabase.get(context).nudgeDao()
        val row = dao.open(kind.name) ?: return@safely
        NudgeRows.answered(row, NudgeOutcome.takenDown(kind, row.untilMs, atMs), atMs)?.let { dao.update(it) }
    }

    /** An account switch: the rows were the previous person's. */
    suspend fun reset(context: Context) = safely { NudgeDatabase.get(context).nudgeDao().clear() }

    /**
     * Settles what can be settled by [nowMs], lets go of rows nothing was heard about for [NudgeRows.MAX_OPEN_MS], and prunes.
     * Run by the sync before it sends. Usage access off leaves drift, chime, limit and loop rows waiting (until they lapse).
     */
    suspend fun settle(context: Context, nowMs: Long) = safely {
        val dao = NudgeDatabase.get(context).nudgeDao()
        val unfinished = dao.unfinished()
        if (unfinished.isNotEmpty()) {
            // The ramp's "started elsewhere": the blocks /now says are in progress (cached 30 s; null offline).
            val inProgress = if (unfinished.any { it.kind == NudgeKind.RAMP.name && !it.settled }) {
                NowClient.get(nowMs)?.current?.filter { it.inProgress }?.map { it.plannerTaskId }?.toSet().orEmpty()
            } else {
                emptySet()
            }
            val collector = UsageStatsCollector(context)
            for (row in unfinished) {
                val next = settled(row, nowMs, inProgress, collector) ?: row
                val final = NudgeRows.lapsed(next, nowMs) ?: next
                if (final != row) dao.update(final)
            }
        }
        dao.prune(nowMs - NudgeRows.KEEP_SENT_MS, nowMs - NudgeRows.KEEP_MS)
    }

    /** [row] with its outcome, when it can be decided now; `null` when nothing changed. */
    private fun settled(row: NudgeEntity, nowMs: Long, inProgress: Set<Long>, collector: UsageStatsCollector): NudgeEntity? {
        if (row.settled) return null
        val kind = NudgeRows.kindOf(row) ?: return row.copy(settled = true)
        if (kind == NudgeKind.RAMP) {
            val started = row.startedSeen || row.plannerTaskId in inProgress
            val result = NudgeOutcome.ramp(NudgeRows.answerOf(row), started, row.untilMs, nowMs)
            return when {
                result != null -> row.copy(startedSeen = started, settled = true, outcome = result.name)
                started != row.startedSeen -> row.copy(startedSeen = started)
                else -> null
            }
        }
        if (nowMs < row.untilMs) return null

        val outcome = try {
            when (kind) {
                NudgeKind.DRIFT, NudgeKind.CHIME -> {
                    val readUntil = minOf(nowMs, row.untilMs + NudgeOutcome.MINUTE_MS)
                    val inFront = inFront(collector, row, readUntil)
                    NudgeOutcome.left(inFront, row.postedMs, NudgeOutcome.windowMs(kind), NudgeOutcome.gapMs(kind), readUntil)
                        ?.let { Settled(it) }
                }
                NudgeKind.LIMIT -> Settled(NudgeResult.MINUTES, NudgeOutcome.minutesIn(inFront(collector, row, row.untilMs), row.postedMs, row.untilMs))
                NudgeKind.LOOP -> {
                    val events = collector.events(row.postedMs - NudgeOutcome.MINUTE_MS, row.untilMs)
                    val unlocks = Pickups.from(events).filter { it.unlocked }.map { it.startMs }
                    Settled(NudgeResult.UNLOCKS, NudgeOutcome.unlocksAfter(unlocks, row.postedMs))
                }
                else -> null
            }
        } catch (_: SecurityException) {
            return null // usage access is off: wait, and lapse if it stays off
        } ?: return null

        return row.copy(settled = true, outcome = outcome.result.name, outcomeValue = outcome.value)
    }

    private fun inFront(collector: UsageStatsCollector, row: NudgeEntity, untilMs: Long): List<InFront> {
        val packages = NudgeRows.splitPackages(row.countedPackages) + listOfNotNull(row.packageName)
        if (packages.isEmpty()) return emptyList()
        val events = collector.events(row.postedMs - NudgeOutcome.LOOKBACK_MS, untilMs)
        return ChimeSchedule.sittings(events, untilMs, packages).map { InFront(it.startMs, it.endMs) }
    }

    private suspend inline fun safely(crossinline block: suspend () -> Unit) {
        try {
            mutex.withLock { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A gap in the numbers, never a failed nudge or sync.
        }
    }

    /** The chime's own timeout (`ChimeNotifier.SHOWN_MS`). */
    private const val CHIME_SHOWN_MS = 6_000L
}
