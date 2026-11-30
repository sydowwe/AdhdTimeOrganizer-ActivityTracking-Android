package com.timeorganizer.usagetracker.watch

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.timeorganizer.usagetracker.MainActivity
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.usagestats.SessionBuilder
import com.timeorganizer.usagetracker.usagestats.UsageStatsCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Date

/**
 * Runs [ForegroundTracker] over the usage log every [POLL_INTERVAL_MS] while the screen is on and some reason
 * in [ForegroundWatcher] is active; stops itself when none is left.
 *
 * - Type `specialUse` (Android 14+): no other type fits. `dataSync` is wrong and capped at 6 h a day on
 *   Android 15; `shortService` ends after 3 minutes.
 * - **Screen off stops the polling.** Nothing is in front then, and the next read after unlock carries the whole
 *   dark stretch from the log, so no change is lost.
 * - Each read starts exactly where the last one ended and stops [SETTLE_MS] short of now: a repeated event would
 *   keep an app open forever, and the margin lets an event logged a moment late land in the next read.
 */
class ForegroundWatchService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val screenOn = MutableStateFlow(true)
    private var watching = false

    /**
     * The line last posted, across changes of the reasons and blocks, not per change: a moved end of one reason that leaves
     * the line as it was must not post it again — that would bring back a notification the user swiped away.
     */
    @Volatile
    private var shownLine: WatchLine? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn.value = intent.action != Intent.ACTION_SCREEN_OFF
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val now = System.currentTimeMillis()
        val reasons = ForegroundWatcher.reasonsFlow(this).value
        val line = reasons.endsAtMs(now)?.let {
            WatchNotificationText.line(CountdownBlocks.flow(this).value, it, now, CountdownChip.isOn(this))
        }
        // startForeground first, always: a service started this way that stops without it crashes the app.
        if (!goForeground(line) || !reasons.isActive(now)) {
            finish()
            return START_NOT_STICKY
        }
        if (!watching) begin()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (watching) unregisterReceiver(screenReceiver)
        ForegroundWatcher.running = false
        ForegroundWatcher.inFront = emptySet()
        super.onDestroy()
    }

    private fun begin() {
        watching = true
        ForegroundWatcher.running = true
        screenOn.value = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        scope.launch { followReasons() }
        scope.launch { poll() }
    }

    /**
     * Keeps the notification's line current — the block covering now and its countdown (prompt 32), else the watch's end — and
     * stops once the last reason has ended or been stopped. Looks again when the reasons or the kept blocks change (each sync),
     * at a reason's end or a block's start or end, and when the screen comes on.
     */
    private suspend fun followReasons() {
        combine(
            ForegroundWatcher.reasonsFlow(this), CountdownBlocks.flow(this), CountdownChip.flow(this), screenOn
        ) { reasons, blocks, chip, _ -> Triple(reasons, blocks, chip && CountdownChip.supported()) }
            .collectLatest { (reasons, blocks, promote) ->
                while (true) {
                    val now = System.currentTimeMillis()
                    val endsAtMs = reasons.endsAtMs(now)
                    if (endsAtMs == null) {
                        finish()
                        return@collectLatest
                    }
                    show(WatchNotificationText.line(blocks, endsAtMs, now, promote))
                    // In deep sleep this may run late; the screen is off then, and turning it on looks again, so a countdown
                    // never sits past zero on the lock screen.
                    val next = listOfNotNull(reasons.nextEndMs(now), WatchNotificationText.nextChangeMs(blocks, now)).min()
                    delay(next - now)
                }
            }
    }

    /**
     * Posts [line] if [WatchNotificationText.shouldPost] says so. Only lines that could be posted count as shown, so one the
     * channel or the permission held back is posted once they allow it.
     */
    private fun show(line: WatchLine) {
        if (!WatchNotificationText.shouldPost(shownLine, line, stillShowing())) return
        if (!Notifications.canPost(this, Notifications.CHANNEL_FOREGROUND_WATCH)) return
        val before = shownLine
        Notifications.post(this, Notifications.ID_FOREGROUND_WATCH, notification(line))
        shownLine = line
        if (line is WatchLine.Block && line.promoted &&
            !(before is WatchLine.Block && before.promoted && before.plannerTaskId == line.plannerTaskId)
        ) scope.launch { recordPromotion() }
    }

    /**
     * Whether Android made the chip, once per block (decision 32-5): the decision log is where the device pass reads it, as no
     * one can tell from the code which skins show it. `notify` is asynchronous, so it looks a moment later. Codes only.
     */
    private suspend fun recordPromotion() {
        delay(PROMOTION_CHECK_DELAY_MS)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
        val code = try {
            val posted = getSystemService(NotificationManager::class.java).activeNotifications
                .firstOrNull { it.id == Notifications.ID_FOREGROUND_WATCH }?.notification
            when {
                posted == null -> "chip:not-showing"
                posted.flags and Notification.FLAG_PROMOTED_ONGOING != 0 -> "chip:promoted"
                !CountdownChip.allowedBySystem(this) -> "chip:off-in-settings"
                !NotificationCompat.hasPromotableCharacteristics(posted) -> "chip:not-promotable"
                else -> "chip:not-promoted"
            }
        } catch (_: Exception) {
            "chip:unreadable"
        }
        DiagLog.record(this, DiagSource.WATCH, code)
    }

    /** Whether the notification is still in the shade; `false` once the user swiped it away. */
    private fun stillShowing(): Boolean = try {
        getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == Notifications.ID_FOREGROUND_WATCH }
    } catch (_: Exception) {
        false
    }

    private suspend fun poll() {
        val collector = UsageStatsCollector(this)
        // `null` until primed, and again after a failed read.
        var tracker: ForegroundTracker? = null
        var readToMs = 0L

        // A throw here would be uncaught on Dispatchers.Default and take the process down, and a sticky restart from the
        // background may then be refused. A failed read instead drops the tracker and the next read primes a fresh one
        // from PRIME_LOOKBACK_MS back: retrying the same window on the old tracker could feed it an event twice, and a
        // repeated resume leaves an app open for good. A fresh prime may report the app in front again; a nudge's kick
        // is idempotent.
        fun read() {
            val endMs = System.currentTimeMillis() - SETTLE_MS
            try {
                val current = tracker
                if (current == null) {
                    val fresh = ForegroundTracker()
                    publish(fresh, fresh.prime(collector.events(endMs - PRIME_LOOKBACK_MS, endMs)))
                    tracker = fresh
                } else {
                    if (endMs <= readToMs) return // the clock moved backwards; read again once it has caught up
                    publish(current, current.advance(collector.events(readToMs, endMs), endMs))
                }
                readToMs = endMs
            } catch (_: Exception) {
                tracker = null
            }
        }

        read()
        while (true) {
            if (!screenOn.value) {
                // One read once the screen-off is in the log and past the merge gap, so nothing looks in front
                // while the screen is dark; then wait for it to come back on.
                delay(SETTLE_MS + SessionBuilder.MERGE_GAP_MS + 100)
                read()
                screenOn.first { it }
            }
            delay(POLL_INTERVAL_MS)
            read()
        }
    }

    private fun publish(tracker: ForegroundTracker, changes: List<ForegroundChange>) {
        ForegroundWatcher.inFront = tracker.current()
        ForegroundWatcher.dispatch(changes)
    }

    private fun goForeground(line: WatchLine?): Boolean = try {
        val notification = notification(line)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(Notifications.ID_FOREGROUND_WATCH, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notifications.ID_FOREGROUND_WATCH, notification)
        }
        if (line != null && Notifications.canPost(this, Notifications.CHANNEL_FOREGROUND_WATCH)) shownLine = line
        true
    } catch (_: IllegalStateException) {
        // A sticky restart from the background that Android no longer allows.
        false
    }

    private fun finish() {
        // Before the service is gone, so a watch asked for meanwhile starts it again rather than relying on it.
        ForegroundWatcher.running = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** `null` only on a start with no reason left, which [finish]es at once; it reads "Focus watch on". */
    private fun notification(line: WatchLine?): Notification = when (line) {
        is WatchLine.Block -> {
            val until = time(line.endMs)
            val unnamed = getString(R.string.watch_notification_block_unnamed)
            builder(getString(R.string.watch_notification_block_title, line.name ?: unnamed, until))
                .countdownTo(line.endMs)
                // The status-bar chip (decision 32-5, opt-in): Android 16 promotes only an ongoing notification that asks.
                // Ongoing only for this block; the plain watch line goes back to swipeable.
                .setOngoing(line.promoted)
                .setRequestPromotedOngoing(line.promoted)
                // The block's name is the user's own. Decision 32-3, as 33-3: Android's "sensitive content" setting decides
                // whether the lock screen shows it; where it hides it, the countdown still shows, under a neutral title.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(builder(getString(R.string.watch_notification_block_title, unnamed, until)).countdownTo(line.endMs).build())
                .build()
        }
        is WatchLine.Watch -> builder(
            if (line.untilMs == ForegroundWatcher.INDEFINITELY) getString(R.string.watch_notification_title)
            else getString(R.string.watch_notification_title_until, time(line.untilMs))
        ).build()
        null -> builder(getString(R.string.watch_notification_title)).build()
    }

    private fun builder(title: String): NotificationCompat.Builder {
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return NotificationCompat.Builder(this, Notifications.CHANNEL_FOREGROUND_WATCH)
            .setSmallIcon(R.drawable.ic_stat_focus_watch)
            .setContentTitle(title)
            .setContentText(getString(R.string.watch_notification_text))
            // Not ongoing: since Android 13 a swipe hides it and the service runs on. It comes back only when its line
            // changes (WatchNotificationText.shouldPost): a new end time or the next block, never the same block again.
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /** The system ticks it down in the header ("23:12"); nothing here redraws it. */
    private fun NotificationCompat.Builder.countdownTo(endMs: Long): NotificationCompat.Builder =
        setWhen(endMs).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)

    private fun time(ms: Long): String = DateFormat.getTimeFormat(this).format(Date(ms))

    private companion object {
        /** Up to ~6 s to notice a switch, chosen 2026-10-19. See CLAUDE.md for the battery estimate. */
        const val POLL_INTERVAL_MS = 5_000L
        const val SETTLE_MS = 1_000L

        /** How long after a post the status-bar chip is looked for; `notify` lands asynchronously. */
        const val PROMOTION_CHECK_DELAY_MS = 2_000L

        /** How far back the first read looks for the app already in front; the screen is never on that long. */
        const val PRIME_LOOKBACK_MS = 6 * 60 * 60 * 1000L
    }
}
