package com.timeorganizer.usagetracker.watch

import android.content.Context
import com.google.gson.Gson
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.now.NowClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The blocks the watcher's notification counts down (prompt 32), as the last sync heard them from `/now`. `NowClient` keeps its
 * answer in memory for 30 s and the widget keeps its blocks only while a widget is placed, so these are kept here: in prefs, so
 * a restarted service still has them, and as a flow the running service follows. They hold the user's own activity names, so
 * they never reach a log. Not backed up, like the rest.
 */
object CountdownBlocks {

    private const val PREFS = "watch_countdown"
    private const val KEY_BLOCKS = "blocks"
    private val gson = Gson()

    @Volatile
    private var blocks: MutableStateFlow<List<CountdownBlock>>? = null

    internal fun flow(context: Context): StateFlow<List<CountdownBlock>> = state(context.applicationContext)

    /**
     * After a sync run, from `NowClient`'s answer (the monitors before it have usually just asked, so it is reused). Offline,
     * the last blocks heard stand: they end by themselves. Signed out, none. Never throws.
     */
    suspend fun afterSync(context: Context) {
        val app = context.applicationContext
        try {
            if (!AuthPreferences.get(app).isLoggedIn) set(app, emptyList())
            else NowClient.get()?.let { set(app, WatchNotificationText.keep(it)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next sync tries again; the countdown is a convenience.
        }
    }

    /** A sign-out or an account switch: the blocks were that person's plan. */
    fun reset(context: Context) = set(context.applicationContext, emptyList())

    @Synchronized
    private fun set(app: Context, value: List<CountdownBlock>) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (value.isEmpty()) remove(KEY_BLOCKS) else putString(KEY_BLOCKS, gson.toJson(value))
        }.apply()
        state(app).value = value
    }

    private fun state(app: Context): MutableStateFlow<List<CountdownBlock>> =
        blocks ?: synchronized(this) {
            blocks ?: MutableStateFlow(read(app)).also { blocks = it }
        }

    private fun read(app: Context): List<CountdownBlock> =
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BLOCKS, null)?.let {
            try {
                gson.fromJson(it, Array<CountdownBlock>::class.java).toList()
            } catch (_: Exception) {
                null
            }
        }.orEmpty()
}
