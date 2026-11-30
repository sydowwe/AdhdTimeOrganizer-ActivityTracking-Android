package com.timeorganizer.usagetracker.blockend

import android.content.Context
import com.timeorganizer.usagetracker.ramp.RampBlocks
import com.timeorganizer.usagetracker.ramp.StartRampPreferences

/**
 * The heads-up's switch, which blocks it warns about, and its [BlockEndState]. Plain keys, no names: blocks are kept by their
 * ids only, the settled ones as `id:endMs` pairs joined by commas (the ramp's format).
 */
class BlockEndPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("block_end", Context.MODE_PRIVATE)

    /** On by default, as the desktop's (decision 33-1). */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    /** All but Optional by default, separate from the ramp's choice. An unknown stored name reads as the default. */
    var blocks: RampBlocks
        get() = prefs.getString(KEY_BLOCKS, null)
            ?.let { name -> RampBlocks.entries.firstOrNull { it.name == name } }
            ?: RampBlocks.NOT_OPTIONAL
        set(value) {
            prefs.edit().putString(KEY_BLOCKS, value.name).apply()
        }

    var state: BlockEndState
        get() = BlockEndState(
            settled = StartRampPreferences.settledFrom(prefs.getString(KEY_SETTLED, null)),
            showingBlockId = if (prefs.contains(KEY_SHOWING_BLOCK)) prefs.getLong(KEY_SHOWING_BLOCK, 0L) else null,
            showingEndMs = prefs.getLong(KEY_SHOWING_END, 0L)
        )
        set(value) {
            prefs.edit().apply {
                remove(KEY_SHOWING_BLOCK)
                putString(KEY_SETTLED, value.settled.entries.joinToString(",") { (id, endMs) -> "$id:$endMs" })
                value.showingBlockId?.let { putLong(KEY_SHOWING_BLOCK, it) }
                putLong(KEY_SHOWING_END, value.showingEndMs)
            }.apply()
        }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_BLOCKS = "blocks"
        const val KEY_SETTLED = "settled"
        const val KEY_SHOWING_BLOCK = "showing_block"
        const val KEY_SHOWING_END = "showing_end"
    }
}
