package com.timeorganizer.usagetracker.receipt

import com.google.gson.Gson
import com.timeorganizer.usagetracker.data.api.dto.EkasaLookup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * eKasa's own lookup, the one the tax office's public check calls (RC0 §1). **The phone calls it, never our server**
 * (owner, 2026-11-08; RI05). One call per scan: no retry, no loop, no timer; a retry is the user's.
 *
 * Its **own** OkHttp client, never `RetrofitClient`'s: that one's auth interceptor would hand the user's bearer token to the
 * tax office, its authenticator would refresh on eKasa's answers, and its logging prints request lines. This one has no
 * interceptor, no cookie jar and sends only `Content-Type: application/json` ([request] is what the tests check).
 */
object EkasaClient {

    const val FIND_URL = "https://ekasa.financnasprava.sk/mdu/api/v1/opd/receipt/find"

    /** Long enough for a slow phone connection in a shop; eKasa itself answers in well under a second. */
    private const val TIMEOUT_SECONDS = 20L

    private val JSON = "application/json".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /**
     * The request for [body]. A byte body, so OkHttp adds no `; charset=utf-8` to the content type: exactly what the
     * browser sends, the only shape seen working.
     */
    fun request(body: EkasaLookup): Request =
        Request.Builder()
            .url(FIND_URL)
            .post(Gson().toJson(body).toByteArray(Charsets.UTF_8).toRequestBody(JSON))
            .build()

    /** Asks eKasa once. Whatever it answered, a `702` included, is its body as text; no answer at all is [EkasaReply.Unreachable]. */
    suspend fun find(body: EkasaLookup): EkasaReply = withContext(Dispatchers.IO) {
        try {
            client.newCall(request(body)).execute().use { response ->
                EkasaReply.Answer(response.code, response.body?.string().orEmpty())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Never log the exception: its message can carry the request.
            EkasaReply.Unreachable
        }
    }
}
