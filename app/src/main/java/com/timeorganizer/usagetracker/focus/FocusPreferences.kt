package com.timeorganizer.usagetracker.focus

import android.annotation.SuppressLint
import android.content.Context
import com.timeorganizer.usagetracker.ramp.RampBlocks
import com.timeorganizer.usagetracker.ramp.StartRampPreferences

/**
 * The focus mode's switch, block filter and grey screen, Android's id for the mode, and its [FocusState]. Ids, instants and
 * importance flags only — no names. Blocks are kept as `id:start:end:flags`, the ended ones as `id:end` pairs (the ramp's
 * format).
 */
class FocusPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("focus_mode", Context.MODE_PRIVATE)

    /** Off by default: it changes what the whole phone does (prompt 30). */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    /** All but Optional by default, its own choice beside the ramp's and the heads-up's (decision 30-1). */
    var blocks: RampBlocks
        get() = prefs.getString(KEY_BLOCKS, null)
            ?.let { name -> RampBlocks.entries.firstOrNull { it.name == name } }
            ?: RampBlocks.NOT_OPTIONAL
        set(value) {
            prefs.edit().putString(KEY_BLOCKS, value.name).apply()
        }

    /** The grey screen during a block (Android 15+, decision 30-4); off by default. */
    var grey: Boolean
        get() = prefs.getBoolean(KEY_GREY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_GREY, value).apply()
        }

    /** Android's id for the app's mode, once made. */
    var ruleId: String?
        get() = prefs.getString(KEY_RULE_ID, null)
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_RULE_ID) else putString(KEY_RULE_ID, value) }.apply()
        }

    var state: FocusState
        get() = FocusState(
            onForBlockId = if (prefs.contains(KEY_ON_FOR)) prefs.getLong(KEY_ON_FOR, 0L) else null,
            onUntilMs = prefs.getLong(KEY_ON_UNTIL, 0L),
            ended = StartRampPreferences.settledFrom(prefs.getString(KEY_ENDED, null)),
            kept = blocksFrom(prefs.getString(KEY_KEPT, null))
        )
        set(value) {
            prefs.edit().apply {
                remove(KEY_ON_FOR)
                value.onForBlockId?.let { putLong(KEY_ON_FOR, it) }
                putLong(KEY_ON_UNTIL, value.onUntilMs)
                putString(KEY_ENDED, value.ended.entries.joinToString(",") { (id, endMs) -> "$id:$endMs" })
                putString(KEY_KEPT, value.kept.joinToString(",") { "${it.plannerTaskId}:${it.startMs}:${it.endMs}:${flags(it)}" })
            }.apply()
        }

    /** The grey screen the app set through color correction (decision 30-7), and the user's own values to put back. */
    var greyState: GreyState
        get() = GreyState(
            appliedForBlock = if (prefs.contains(KEY_GREY_APPLIED)) prefs.getLong(KEY_GREY_APPLIED, 0L) else null,
            previousEnabled = prefs.getString(KEY_GREY_PREV_ENABLED, null),
            previousMode = prefs.getString(KEY_GREY_PREV_MODE, null),
            userOffForBlock = if (prefs.contains(KEY_GREY_USER_OFF)) prefs.getLong(KEY_GREY_USER_OFF, 0L) else null
        )
        @SuppressLint("ApplySharedPref")
        set(value) {
            // commit(): the user's own values must survive a kill right after the write that replaced them.
            prefs.edit().apply {
                remove(KEY_GREY_APPLIED)
                remove(KEY_GREY_PREV_ENABLED)
                remove(KEY_GREY_PREV_MODE)
                remove(KEY_GREY_USER_OFF)
                value.appliedForBlock?.let { putLong(KEY_GREY_APPLIED, it) }
                value.previousEnabled?.let { putString(KEY_GREY_PREV_ENABLED, it) }
                value.previousMode?.let { putString(KEY_GREY_PREV_MODE, it) }
                value.userOffForBlock?.let { putLong(KEY_GREY_USER_OFF, it) }
            }.commit()
        }

    private fun flags(block: FocusBlock): Int = (if (block.isOptional) 1 else 0) or (if (block.isCritical) 2 else 0)

    private fun blocksFrom(text: String?): List<FocusBlock> =
        text.orEmpty().split(',').mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 4) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            val start = parts[1].toLongOrNull() ?: return@mapNotNull null
            val end = parts[2].toLongOrNull() ?: return@mapNotNull null
            val flags = parts[3].toIntOrNull() ?: return@mapNotNull null
            FocusBlock(id, start, end, isOptional = flags and 1 != 0, isCritical = flags and 2 != 0)
        }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_BLOCKS = "blocks"
        const val KEY_GREY = "grey"
        const val KEY_RULE_ID = "rule_id"
        const val KEY_ON_FOR = "on_for"
        const val KEY_ON_UNTIL = "on_until"
        const val KEY_ENDED = "ended"
        const val KEY_KEPT = "kept"
        const val KEY_GREY_APPLIED = "grey_applied_block"
        const val KEY_GREY_PREV_ENABLED = "grey_prev_enabled"
        const val KEY_GREY_PREV_MODE = "grey_prev_mode"
        const val KEY_GREY_USER_OFF = "grey_user_off_block"
    }
}
