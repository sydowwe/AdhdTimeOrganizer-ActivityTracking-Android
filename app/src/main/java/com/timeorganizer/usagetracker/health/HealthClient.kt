package com.timeorganizer.usagetracker.health

import android.content.Context
import com.timeorganizer.usagetracker.auth.JwtSubject
import com.timeorganizer.usagetracker.data.api.RetrofitClient
import com.timeorganizer.usagetracker.data.api.dto.HealthTodayResponse
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The one reader of `GET tracker/android/health/today`. What it hears is kept without the names ([HealthPreferences]); the names
 * are only ever in the answer [withNames] hands to the picker. One read at a time, so an older answer never lands on a newer one.
 *
 * A server from before the routes answers 404, one whose migration is missing 500: nothing is kept then, so nothing is shown. The
 * same answers later leave what is kept as it was; it goes stale by itself at 04:00.
 */
object HealthClient {

    private val mutex = Mutex()
    private var askedAtMs = 0L

    /**
     * Reads Today unless it was asked less than [maxAgeMs] ago; `304` keeps the last answer. True when what is kept changed. Never
     * throws.
     */
    suspend fun refresh(context: Context, maxAgeMs: Long = 0L, nowMs: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        if (nowMs - askedAtMs in 0 until maxAgeMs) return false
        val prefs = HealthPreferences(context)
        val before = prefs.kept
        ask(context, prefs, etag = prefs.etag.takeIf { before != null }, nowMs)
        prefs.kept != before
    }

    /** Today with the medications' names, for the picker: read whole, never from what is kept. `null` when it couldn't be read. */
    suspend fun withNames(context: Context, nowMs: Long = System.currentTimeMillis()): HealthTodayResponse? = mutex.withLock {
        ask(context, HealthPreferences(context), etag = null, nowMs)
    }

    private suspend fun ask(context: Context, prefs: HealthPreferences, etag: String?, nowMs: Long): HealthTodayResponse? {
        val account = account(context) ?: return null
        askedAtMs = nowMs
        val response = try {
            RetrofitClient.apiService.healthToday(etag)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val body = response.body().takeIf { response.isSuccessful } ?: return null
        // Signed out, or into another account, while it was on its way: it is nobody's to keep.
        if (account(context) != account) return null
        KeptHealth.from(body)?.let { prefs.keep(it, response.headers()["ETag"]) }
        return body
    }

    private fun account(context: Context): String? = AuthPreferences.get(context).token?.let(JwtSubject::of)
}
