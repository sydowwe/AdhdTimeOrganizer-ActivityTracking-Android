package com.timeorganizer.usagetracker.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.timeorganizer.usagetracker.BuildConfig
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.data.api.RetrofitClient
import com.timeorganizer.usagetracker.diag.DiagLog
import com.timeorganizer.usagetracker.diag.DiagSource
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.util.Constants
import kotlinx.coroutines.CancellationException

/**
 * Carries out [UpdatePolicy] after a sync run: at most once a day asks the server this build talks to for its newest
 * published build, and posts **one** notification per newer version. Both build types check (`BuildConfig.UPDATE_CHECK`),
 * each on its own server: production serves release builds (decision 21-1), the test server the debug builds
 * `test-release -Publish` uploads (decision 28-k), so a build is only ever offered one signed with its own key.
 *
 * Never throws and never blocks the sync: a failed call leaves the state as it was, and the next run asks again.
 */
object UpdateChecker {

    suspend fun afterSync(context: Context, nowMs: Long = System.currentTimeMillis()) {
        try {
            run(context.applicationContext, nowMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The sync succeeded; the check waits for the next run.
        }
    }

    /** The update to show on the status screen, or null. Reads only what the last check stored. */
    fun available(context: Context): AvailableUpdate? =
        if (BuildConfig.UPDATE_CHECK) UpdatePolicy.current(UpdatePreferences(context).state, BuildConfig.VERSION_CODE) else null

    /** Opens the download in the browser, which hands the APK to Android's installer. */
    fun downloadIntent(update: AvailableUpdate): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private suspend fun run(context: Context, nowMs: Long) {
        if (!BuildConfig.UPDATE_CHECK) return
        val prefs = UpdatePreferences(context)
        var state = prefs.state

        if (UpdatePolicy.isDue(state, nowMs)) {
            val response = RetrofitClient.authApiService.latestRelease()
            // 404: a server from before the route — the same as nothing published, asked again tomorrow.
            if (!response.isSuccessful && response.code() != 404) {
                DiagLog.record(context, DiagSource.UPDATE, "check-failed:${response.code()}")
                return
            }
            val body = if (response.code() == 200) response.body() else null
            val latest = body?.let { LatestRelease(it.versionCode, it.versionName, it.downloadPath) }
            state = UpdatePolicy.afterCheck(state, latest, BuildConfig.VERSION_CODE, Constants.SERVER_ROOT, nowMs)
            prefs.state = state
            val newer = UpdatePolicy.current(state, BuildConfig.VERSION_CODE)
            DiagLog.record(context, DiagSource.UPDATE, if (newer == null) "checked:none-newer" else "checked:newer-${newer.versionCode}")
        }

        // Without a way to show it, it isn't marked shown: it goes out once notifications are allowed.
        if (UpdatePolicy.shouldNotify(state, BuildConfig.VERSION_CODE) && Notifications.canPost(context, Notifications.CHANNEL_UPDATES)) {
            val update = UpdatePolicy.current(state, BuildConfig.VERSION_CODE) ?: return
            post(context, update)
            prefs.state = UpdatePolicy.notified(state, update)
            DiagLog.record(context, DiagSource.UPDATE, "notified-${update.versionCode}")
        }
    }

    private fun post(context: Context, update: AvailableUpdate) {
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(context.getString(R.string.notify_update_title, update.versionName))
            .setContentText(context.getString(R.string.notify_update_text, BuildConfig.VERSION_NAME))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    Notifications.ID_UPDATE,
                    downloadIntent(update),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .setAutoCancel(true)
            .build()

        Notifications.post(context, Notifications.ID_UPDATE, notification)
    }
}
