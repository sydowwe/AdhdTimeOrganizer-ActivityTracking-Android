package com.timeorganizer.usagetracker.util

/**
 * **Pure.** The phone makers whose own background killer stops an app the battery-optimization exemption alone doesn't
 * protect (prompt 24; dontkillmyapp.com keeps the list), and the vendor screens where the user lets this app run. Matched
 * on `Build.MANUFACTURER`. The screens are private activities that move between ROM versions, so each vendor lists
 * every known one, most recent first; [OemBackgroundSettings] opens the first that resolves, else the app's own details.
 * Android can't tell an app whether autostart is allowed, so there is nothing to check off: the card only shows the way.
 */
enum class OemVendor(val screens: List<Screen>) {
    XIAOMI(
        listOf(
            Screen("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
    ),
    SAMSUNG(
        listOf(
            Screen("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            Screen("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
            Screen("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity")
        )
    ),
    HUAWEI(
        listOf(
            Screen("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            Screen("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            Screen("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
        )
    ),
    ONEPLUS(
        listOf(
            Screen("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
            // OxygenOS 12+ is ColorOS underneath.
            Screen("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")
        )
    ),
    OPPO(
        listOf(
            Screen("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            Screen("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            Screen("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
        )
    );

    data class Screen(val packageName: String, val className: String)

    companion object {
        /** Every package any vendor screen lives in: the manifest's `<queries>` must name each, or none resolves. */
        val packages: Set<String> get() = entries.flatMap { vendor -> vendor.screens.map { it.packageName } }.toSet()

        /** Sub-brands sell under their parent's ROM: Redmi and POCO are MIUI, Honor (before 2021) EMUI, realme ColorOS. */
        fun of(manufacturer: String?): OemVendor? = when (manufacturer?.trim()?.lowercase()) {
            "xiaomi", "redmi", "poco" -> XIAOMI
            "samsung" -> SAMSUNG
            "huawei", "honor" -> HUAWEI
            "oneplus" -> ONEPLUS
            "oppo", "realme" -> OPPO
            else -> null
        }
    }
}
