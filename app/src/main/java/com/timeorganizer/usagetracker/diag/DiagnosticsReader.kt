package com.timeorganizer.usagetracker.diag

import android.content.Context
import android.os.Build
import com.timeorganizer.usagetracker.BuildConfig
import com.timeorganizer.usagetracker.capture.CaptureDatabase
import com.timeorganizer.usagetracker.data.api.ClientVersion
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.data.local.SyncPreferences
import com.timeorganizer.usagetracker.data.local.outbox.OutboxDatabase
import com.timeorganizer.usagetracker.loops.LoopDatabase
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.pause.Pauses
import com.timeorganizer.usagetracker.today.TotalsReader
import com.timeorganizer.usagetracker.util.AppHibernation
import com.timeorganizer.usagetracker.util.Constants
import com.timeorganizer.usagetracker.util.OemBackgroundSettings
import com.timeorganizer.usagetracker.util.PermissionHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Gathers [DiagFacts] for the diagnostics screen (prompt 24). Off the main thread; a part that fails reads as `null`. */
object DiagnosticsReader {

    suspend fun read(context: Context, nowMs: Long = System.currentTimeMillis()): DiagFacts = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val auth = AuthPreferences.get(app)
        val outbox = OutboxDatabase.get(app).outboxDao()
        DiagFacts(
            nowMs = nowMs,
            zone = ZoneId.systemDefault(),
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            buildType = BuildConfig.BUILD_TYPE,
            serverHost = ClientVersion.host(Constants.SERVER_ROOT),
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            deviceId = SyncPreferences(app).deviceId,
            signedIn = auth.isLoggedIn,
            signOutReason = auth.signOutReason,
            usageAccess = PermissionHelper.hasUsageStatsPermission(app),
            batteryExempt = PermissionHelper.isIgnoringBatteryOptimizations(app),
            notifications = Notifications.canPost(app, Notifications.CHANNEL_SYNC_PROBLEMS),
            hibernation = AppHibernation.state(app),
            oemVendor = OemBackgroundSettings.vendor,
            paused = orNull { Pauses.active(app, nowMs) } != null,
            usageLogFromMs = orNull { UsageLogReach.read(app, nowMs) },
            firstRunBackfillMs = Constants.FIRST_RUN_BACKFILL_MS,
            outbox = orNull { outbox.counts() },
            loopsUnsent = orNull { LoopDatabase.get(app).loopDao().unsentCount() },
            capturesWaiting = orNull { CaptureDatabase.get(app).captureDao().count() },
            sessionCursorMs = orNull { outbox.cursorMs() },
            pickupCursorMs = orNull { outbox.pickupCursorMs() },
            derailmentCursorMs = orNull { outbox.derailmentCursorMs() },
            comparison = orNull { TotalsReader.compare(app, nowMs) },
            reports = DiagLog.reports(app),
            events = DiagLog.events(app)
        )
    }

    private suspend fun <T> orNull(read: suspend () -> T?): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
