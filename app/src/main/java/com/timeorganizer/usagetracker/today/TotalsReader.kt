package com.timeorganizer.usagetracker.today

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import com.timeorganizer.usagetracker.ignore.IgnoreStore
import com.timeorganizer.usagetracker.pause.Pauses
import com.timeorganizer.usagetracker.usagestats.UsageStatsCollector
import com.timeorganizer.usagetracker.util.InstalledApps
import com.timeorganizer.usagetracker.util.PermissionHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * Reads both sides of [TotalsComparison] (prompt 20): Android's current daily bucket, and our sittings over the same stretch
 * from the usage log, as the widget reads them (decision 19-1 — the outbox keeps only about the last run). Never throws into
 * its callers and logs nothing: package names are personal.
 */
object TotalsReader {

    /** `null` with usage access off, with no bucket from Android, or when the log can't be read. */
    suspend fun compare(context: Context, nowMs: Long = System.currentTimeMillis()): TotalsComparison? {
        val app = context.applicationContext
        if (!PermissionHelper.hasUsageStatsPermission(app)) return null
        return try {
            withContext(Dispatchers.IO) { read(app, nowMs) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun read(app: Context, nowMs: Long): TotalsComparison? {
        val manager = app.getSystemService(UsageStatsManager::class.java) ?: return null
        val dayStartMs = TodaySummary.dayStartMs(nowMs, ZoneId.systemDefault())
        val buckets = manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, dayStartMs, nowMs).orEmpty()
            .map { AndroidUsage(it.packageName, it.firstTimeStamp, it.totalTimeInForeground) }
        val android = AndroidDay.current(buckets, nowMs) ?: return null

        val installedApps = InstalledApps(app)
        val home = installedApps.homePackages
        val ignored = IgnoreStore.get(app).state().ignored(nowMs)
        // A sitting that began before the stretch and runs into it is seen only from its resume, as the widget's read is.
        val readFromMs = android.startMs - TodaySummary.LOOKBACK_MS
        val pauses = Pauses.over(app, readFromMs, nowMs)
        val sittings = TodaySummary.clip(
            TodaySummary.sittings(UsageStatsCollector(app).events(readFromMs, nowMs), nowMs, home, ignored, pauses),
            android.startMs, nowMs
        )
        return TotalsComparison.compare(
            android,
            TodaySummary.perApp(sittings),
            TodaySummary.unionMs(sittings),
            home,
            ignored,
            openPackages = sittings.filter { it.endMs == nowMs }.map { it.packageName }.toSet(),
            paused = pauses.any { it.overlaps(android.startMs, nowMs) }
        )
    }
}

/**
 * "Open Digital Wellbeing", where its app timers are: they *block* an app, our daily limits only nudge. Samsung's own first
 * (the owner's everyday phone), then Google's; the manifest's `<queries>` names both. `null` when neither has an entry this app
 * can start, and the button is hidden. Not yet seen on a device.
 */
object WellbeingShortcut {

    val PACKAGES = listOf("com.samsung.android.forest", "com.google.android.apps.wellbeing")

    fun intent(context: Context): Intent? {
        val packageManager = context.packageManager
        return PACKAGES.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
    }
}
