package com.timeorganizer.usagetracker.today

import android.content.Context
import com.google.gson.Gson

/**
 * What the widget last heard from `/now`: the planner blocks and the to-do that fits now. They hold the user's own activity names
 * and titles, so like the daily limits' figures they stay here and never reach a log. Not backed up, like the rest.
 */
class TodayPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("today_widget", Context.MODE_PRIVATE)

    var blocks: List<KeptBlock>
        get() = prefs.getString(KEY_BLOCKS, null)?.let {
            try {
                gson.fromJson(it, Array<KeptBlock>::class.java).toList()
            } catch (_: Exception) {
                null
            }
        }.orEmpty()
        set(value) {
            prefs.edit().apply { if (value.isEmpty()) remove(KEY_BLOCKS) else putString(KEY_BLOCKS, gson.toJson(value)) }.apply()
        }

    var next: KeptNextAction?
        get() = prefs.getString(KEY_NEXT, null)?.let {
            try {
                gson.fromJson(it, KeptNextAction::class.java)
            } catch (_: Exception) {
                null
            }
        }
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_NEXT) else putString(KEY_NEXT, gson.toJson(value)) }.apply()
        }

    /** Everything heard from `/now`: it is one person's plan. */
    fun clear() {
        prefs.edit().remove(KEY_BLOCKS).remove(KEY_NEXT).apply()
    }

    private companion object {
        val gson = Gson()

        const val KEY_BLOCKS = "blocks"
        const val KEY_NEXT = "next"
    }
}
