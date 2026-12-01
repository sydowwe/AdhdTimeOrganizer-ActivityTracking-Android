package com.timeorganizer.usagetracker.focus

/**
 * What the phone's color correction says now: Android's own "Color correction" (`accessibility_display_daltonizer_enabled`)
 * and its mode (`accessibility_display_daltonizer`, `0` = grayscale), as the raw strings Settings keeps (`null` = never set).
 */
data class GreyNow(val enabledRaw: String?, val modeRaw: String?) {
    val isGrey: Boolean get() = enabledRaw == "1" && modeRaw == GreyRules.MODE_GRAYSCALE

    /** Any color correction on — grayscale or a color-blindness filter the user relies on. */
    val correcting: Boolean get() = enabledRaw == "1"
}

/** What the app remembers about the grey screen it set: ids and the user's own values, to put back. */
data class GreyState(
    /** The block the app turned the screen grey for; `null` when it didn't. */
    val appliedForBlock: Long? = null,
    /** The user's values before the app's write, put back after. */
    val previousEnabled: String? = null,
    val previousMode: String? = null,
    /** The user turned grey off themselves during this block: it isn't turned on again in it. */
    val userOffForBlock: Long? = null
) {
    companion object {
        val NONE = GreyState()
    }
}

sealed interface GreyWrite {
    /** Color correction on, mode grayscale. */
    data object Grey : GreyWrite

    /** The user's own values back. */
    data class Restore(val enabledRaw: String?, val modeRaw: String?) : GreyWrite
}

data class GreyStep(val state: GreyState, val write: GreyWrite?)

/**
 * **Pure.** The grey screen on a phone without Android's Modes API (the S23's One UI 7, decision 30-7): the app switches
 * Android's own color correction to grayscale for the block, through `WRITE_SECURE_SETTINGS` granted once over adb.
 *
 * - **Grey for a block, back after**: the user's own values are kept before the write and put back when the block's mode goes
 *   off (its end, the user's turn-off, the switch, sign-out).
 * - **Never over the user's own color correction**: grayscale already on, or a color-blindness filter, is left alone and not
 *   claimed, so nothing is "put back" over it.
 * - **Never fights the user**: grey turned off by hand during a block stays off for that block, and the app forgets it set it
 *   (nothing to put back).
 */
object GreyRules {

    /** `accessibility_display_daltonizer`'s grayscale (AOSP's `MONOCHROMACY`). */
    const val MODE_GRAYSCALE = "0"

    /** [wantForBlock]: the block the screen should be grey for now, or `null`. */
    fun decide(state: GreyState, now: GreyNow, wantForBlock: Long?): GreyStep {
        val applied = state.appliedForBlock
        if (applied != null) {
            // Not grey any more although the app made it so: the user's own doing. Forget it; don't set it again this block.
            if (!now.isGrey) return GreyStep(GreyState(userOffForBlock = applied), null)
            return when (wantForBlock) {
                applied -> GreyStep(state, null)
                null -> GreyStep(GreyState(userOffForBlock = state.userOffForBlock), GreyWrite.Restore(state.previousEnabled, state.previousMode))
                // Straight into the next block: stay grey, now for that one, with the same values to put back.
                else -> GreyStep(state.copy(appliedForBlock = wantForBlock), null)
            }
        }
        if (wantForBlock == null || wantForBlock == state.userOffForBlock || now.correcting) return GreyStep(state, null)
        return GreyStep(
            GreyState(appliedForBlock = wantForBlock, previousEnabled = now.enabledRaw, previousMode = now.modeRaw),
            GreyWrite.Grey
        )
    }
}
