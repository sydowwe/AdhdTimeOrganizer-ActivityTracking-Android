package com.timeorganizer.usagetracker.today

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import com.timeorganizer.usagetracker.MainActivity
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.health.EnergyButtons
import com.timeorganizer.usagetracker.health.HealthMonitor
import com.timeorganizer.usagetracker.health.HealthSource
import com.timeorganizer.usagetracker.health.MedsActivity
import com.timeorganizer.usagetracker.ignore.IgnoreStore
import com.timeorganizer.usagetracker.now.NowClient
import com.timeorganizer.usagetracker.pause.PauseNotifier
import com.timeorganizer.usagetracker.pause.Pauses
import com.timeorganizer.usagetracker.review.ReviewText
import com.timeorganizer.usagetracker.sync.SyncLimits
import com.timeorganizer.usagetracker.usagestats.UsageStatsCollector
import com.timeorganizer.usagetracker.util.InstalledApps
import com.timeorganizer.usagetracker.util.PermissionHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Date

/**
 * Draws the "Phone today" widget (prompt 19): [TodaySummary] from the usage log, and [WidgetPlan]'s line: the pause going now,
 * the block planned now, or the to-do that fits now (prompt 43). A tap opens the status screen, on that line too. Under it, only
 * while there is something to say, Health's two rows ([showHealth]), which take their own taps.
 *
 * **When it draws.** After every sync run, which alone asks `/now` ([afterSync]); on a pause starting or ending; when a dose or a
 * check-in is logged here; and at the next moment the text would be wrong (a block's start or end, the to-do no longer fitting, a
 * pause's end, midnight, a dose's time, 04:00), on one
 * inexact alarm. The alarm is `RTC`, not a wake-up: it comes when the phone is next awake, which is when the widget can be seen.
 * So the total can be up to a sync old, but a block, a to-do or a day never outlives its end.
 *
 * With no widget on the home screen it does nothing at all: no read, no `/now`, no alarm. It never throws into its callers and
 * logs nothing: package names, activity names and titles are personal.
 */
object TodayWidget {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    /** After a sync run: the worker keeps the process for it, so this is the one place that asks `/now`. */
    suspend fun afterSync(context: Context) = draw(context.applicationContext, ask = true)

    /** From what is kept: no network, so a receiver's short life is enough. */
    suspend fun refresh(context: Context) = draw(context.applicationContext, ask = false)

    /** [refresh] off the caller's thread: a sign-out, the last widget going. */
    fun kick(context: Context) {
        val app = context.applicationContext
        scope.launch { refresh(app) }
    }

    /** An account switch: the blocks and the to-do were the previous person's. */
    suspend fun reset(context: Context) {
        val app = context.applicationContext
        mutex.withLock { TodayPreferences(app).clear() }
        refresh(app)
    }

    private suspend fun draw(app: Context, ask: Boolean) {
        try {
            withContext(Dispatchers.IO) { mutex.withLock { update(app, ask) } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next sync draws it again.
        }
    }

    private suspend fun update(app: Context, ask: Boolean) {
        val prefs = TodayPreferences(app)
        val manager = AppWidgetManager.getInstance(app) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(app, TodayWidgetProvider::class.java))
        if (ids.isEmpty()) {
            prefs.clear()
            lookAgainAt(app, null)
            return
        }

        val nowMs = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val nextDayStartMs = TodaySummary.nextDayStartMs(nowMs, zone)
        // Signed out, a plan is nobody's. Offline, the last one heard stands: its blocks and its to-do end by themselves.
        if (!AuthPreferences.get(app).isLoggedIn) prefs.clear()
        else if (ask) NowClient.get(nowMs)?.let {
            prefs.blocks = WidgetPlan.keep(it)
            prefs.next = WidgetPlan.keepNext(it, nextDayStartMs)
        }

        val blocks = prefs.blocks
        val next = prefs.next
        val pause = Pauses.active(app, nowMs)
        val summary = summary(app, nowMs, zone)
        val line = WidgetPlan.line(hasUsageAccess = summary != null, pause, blocks, next, nowMs)
        val health = HealthMonitor.standing(app, nowMs)
        manager.updateAppWidget(ids, views(app, summary, line).also { showHealth(app, it, health) })
        DiagLog.record(app, DiagSource.WIDGET, if (ask) "drawn:after-sync" else "drawn", nowMs)
        lookAgainAt(app, WidgetPlan.nextRefreshMs(blocks, next, pause, nextDayStartMs, nowMs, health.widgetChangesMs()))
    }

    /** The two Health rows, from what is kept: the doses ("Meds · 08:00", a tap logs one) and the energy's five buttons. */
    private fun showHealth(app: Context, views: RemoteViews, health: HealthMonitor.Standing) {
        val meds = health.widget().text(app.getString(R.string.health_waiting)) { DateFormat.getTimeFormat(app).format(Date(it)) }
        views.show(R.id.widgetMeds, meds?.let { app.getString(R.string.widget_meds, it) })
        views.setOnClickPendingIntent(
            R.id.widgetMeds,
            PendingIntent.getActivity(
                app, 0, MedsActivity.tapIntent(app, HealthSource.WIDGET).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
        views.setViewVisibility(R.id.widgetEnergy, if (health.asksEnergy()) View.VISIBLE else View.GONE)
        EnergyButtons.bind(app, views, HealthSource.WIDGET)
    }

    /** `null` with usage access off: nothing can be read, and "0 m" would be a lie. */
    private suspend fun summary(app: Context, nowMs: Long, zone: ZoneId): TodaySummary? {
        if (!PermissionHelper.hasUsageStatsPermission(app)) return null
        return try {
            val fromMs = TodaySummary.readFromMs(nowMs, zone)
            TodaySummary.from(
                UsageStatsCollector(app).events(fromMs, nowMs), nowMs, zone,
                InstalledApps(app).homePackages, IgnoreStore.get(app).state().ignored(nowMs), Pauses.over(app, fromMs, nowMs)
            )
        } catch (_: SecurityException) {
            null
        }
    }

    private fun views(app: Context, summary: TodaySummary?, line: WidgetLine?): RemoteViews {
        val views = RemoteViews(app.packageName, R.layout.widget_today)
        views.setOnClickPendingIntent(R.id.widgetRoot, openApp(app))
        views.setTextViewText(
            R.id.widgetTotal,
            summary?.let { ReviewText.duration(it.totalMs / 1000) } ?: app.getString(R.string.widget_total_unknown)
        )

        // The duration first: a long app name is what gets cut.
        val installedApps = InstalledApps(app)
        APP_ROWS.forEachIndexed { index, row ->
            val text = summary?.top?.getOrNull(index)?.let {
                val label = SyncLimits.fitLabel(installedApps.label(it.packageName), it.packageName)
                app.getString(R.string.widget_app_row, ReviewText.duration(it.ms / 1000), label)
            }
            views.show(row, text)
        }

        views.show(
            R.id.widgetLine,
            when (line) {
                WidgetLine.NoUsageAccess -> app.getString(R.string.widget_no_usage_access)
                is WidgetLine.Paused -> app.getString(R.string.widget_paused, PauseNotifier.until(app, line.pause))
                is WidgetLine.BlockNow -> app.getString(
                    R.string.widget_block_now, line.block.name, DateFormat.getTimeFormat(app).format(Date(line.block.endMs))
                )
                is WidgetLine.FitsNow -> app.getString(R.string.widget_fits_now, line.title)
                null -> null
            }
        )
        return views
    }

    private fun RemoteViews.show(viewId: Int, text: String?) {
        setViewVisibility(viewId, if (text == null) View.GONE else View.VISIBLE)
        setTextViewText(viewId, text.orEmpty())
    }

    private fun openApp(app: Context): PendingIntent = PendingIntent.getActivity(
        app,
        0,
        Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun lookAgainAt(app: Context, atMs: Long?) {
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val lookAgain = PendingIntent.getBroadcast(
            app,
            0,
            Intent(app, TodayWidgetProvider::class.java).setAction(TodayWidgetProvider.ACTION_LOOK_AGAIN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (atMs == null) alarms.cancel(lookAgain) else alarms.setAndAllowWhileIdle(AlarmManager.RTC, atMs, lookAgain)
    }

    private val APP_ROWS = listOf(R.id.widgetApp1, R.id.widgetApp2, R.id.widgetApp3)
}
