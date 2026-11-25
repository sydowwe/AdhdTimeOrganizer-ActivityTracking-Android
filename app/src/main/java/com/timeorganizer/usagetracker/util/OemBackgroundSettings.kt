package com.timeorganizer.usagetracker.util

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.timeorganizer.usagetracker.R

/**
 * The settings card for this phone maker's background killer (prompt 24): which vendor, its words, and opening its
 * screen — the first of [OemVendor.screens] that resolves, else the app's own details page, which every ROM has.
 */
object OemBackgroundSettings {

    val vendor: OemVendor? get() = OemVendor.of(Build.MANUFACTURER)

    fun title(vendor: OemVendor): Int = when (vendor) {
        OemVendor.XIAOMI -> R.string.oem_title_xiaomi
        OemVendor.SAMSUNG -> R.string.oem_title_samsung
        OemVendor.HUAWEI -> R.string.oem_title_huawei
        OemVendor.ONEPLUS -> R.string.oem_title_oneplus
        OemVendor.OPPO -> R.string.oem_title_oppo
    }

    fun text(vendor: OemVendor): Int = when (vendor) {
        OemVendor.XIAOMI -> R.string.oem_text_xiaomi
        OemVendor.SAMSUNG -> R.string.oem_text_samsung
        OemVendor.HUAWEI -> R.string.oem_text_huawei
        OemVendor.ONEPLUS -> R.string.oem_text_oneplus
        OemVendor.OPPO -> R.string.oem_text_oppo
    }

    fun open(context: Context, vendor: OemVendor) {
        for (screen in vendor.screens) {
            val intent = Intent().setComponent(ComponentName(screen.packageName, screen.className))
            if (intent.resolveActivity(context.packageManager) == null) continue
            try {
                context.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Listed but gone: try the next.
            } catch (_: SecurityException) {
                // Not exported on this ROM version: try the next.
            }
        }
        PermissionHelper.openAppDetails(context)
    }
}
