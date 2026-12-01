package com.timeorganizer.usagetracker.focus

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * The grey screen where the phone has no Modes API (decision 30-7, the S23's One UI 7): Android's own color correction set to
 * grayscale for the block, the user's own values put back after ([GreyRules]).
 *
 * **Needs `WRITE_SECURE_SETTINGS`**, which no app can ask for: it is granted once from a computer,
 * `adb shell pm grant com.timeorganizer.usagetracker android.permission.WRITE_SECURE_SETTINGS`, and survives updates (not an
 * uninstall). Without it the switch is hidden and the card shows that line. Checked on the S23: color correction on, mode `0`,
 * turns SurfaceFlinger's color matrix into grayscale.
 *
 * **What is left behind if the app goes:** uninstalled (or its data cleared) while a block is grey, the screen stays grey until
 * color correction is turned off in Accessibility. Killed meanwhile, the next look (the block's end alarm, a sync, opening the
 * app) puts it back. Nothing here throws.
 */
object Grayscale {

    private const val KEY_ENABLED = "accessibility_display_daltonizer_enabled"
    private const val KEY_MODE = "accessibility_display_daltonizer"

    const val GRANT_COMMAND = "adb shell pm grant com.timeorganizer.usagetracker android.permission.WRITE_SECURE_SETTINGS"

    fun canWrite(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /**
     * Brings the screen in line with [wantForBlock] (the block it should be grey for, or `null`), through [GreyRules]. Without
     * the permission any claim is let go: nothing could be put back anyway.
     */
    fun reconcile(context: Context, prefs: FocusPreferences, wantForBlock: Long?) {
        try {
            if (!canWrite(context)) {
                if (prefs.greyState.appliedForBlock != null) prefs.greyState = GreyState.NONE
                return
            }
            val resolver = context.contentResolver
            val now = GreyNow(Settings.Secure.getString(resolver, KEY_ENABLED), Settings.Secure.getString(resolver, KEY_MODE))
            val step = GreyRules.decide(prefs.greyState, now, wantForBlock)
            // State first: a write that half-happens is put back from it next time rather than forgotten.
            prefs.greyState = step.state
            when (val write = step.write) {
                GreyWrite.Grey -> {
                    Settings.Secure.putString(resolver, KEY_MODE, GreyRules.MODE_GRAYSCALE)
                    Settings.Secure.putString(resolver, KEY_ENABLED, "1")
                }
                is GreyWrite.Restore -> {
                    Settings.Secure.putString(resolver, KEY_ENABLED, write.enabledRaw ?: "0")
                    Settings.Secure.putString(resolver, KEY_MODE, write.modeRaw)
                }
                null -> Unit
            }
        } catch (_: Exception) {
            // Permission revoked between the check and the write, or a maker's oddity: the next look tries again.
        } catch (_: LinkageError) {
            // Never crash over the grey screen.
        }
    }
}
