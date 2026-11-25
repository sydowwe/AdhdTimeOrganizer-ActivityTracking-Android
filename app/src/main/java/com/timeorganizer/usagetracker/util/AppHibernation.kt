package com.timeorganizer.usagetracker.util

import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat
import androidx.core.content.PackageManagerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * App hibernation (prompt 24): reads [HibernationState] and opens the system's page for it. On Android 11 the answer may
 * come from the Play Store's backport, through a bound service, so it is read off the main thread with a timeout.
 */
object AppHibernation {

    private const val TIMEOUT_SECONDS = 5L

    suspend fun state(context: Context): HibernationState = withContext(Dispatchers.IO) {
        try {
            HibernationState.of(
                PackageManagerCompat.getUnusedAppRestrictionsStatus(context.applicationContext).get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            HibernationState.UNKNOWN
        }
    }

    /**
     * The app's own "Pause app activity if unused" page. Only for a [HibernationState.shown] state: on a phone without the
     * feature the compat call throws. Started for a result, as the backport's page needs.
     */
    fun manageIntent(context: Context): Intent =
        IntentCompat.createManageUnusedAppRestrictionsIntent(context, context.packageName)
}
