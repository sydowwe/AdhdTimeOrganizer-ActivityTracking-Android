package com.timeorganizer.usagetracker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.timeorganizer.usagetracker.focus.FocusModeController
import com.timeorganizer.usagetracker.focus.FocusModeMonitor
import com.timeorganizer.usagetracker.focus.FocusPreferences
import com.timeorganizer.usagetracker.notify.Notifications
import com.timeorganizer.usagetracker.util.AppHibernation
import com.timeorganizer.usagetracker.util.HibernationState
import com.timeorganizer.usagetracker.util.OemBackgroundSettings
import com.timeorganizer.usagetracker.util.PermissionHelper
import kotlinx.coroutines.launch
import com.timeorganizer.usagetracker.util.applySystemBarInsets

/**
 * The things set once: usage access, the battery-optimization exemption, app hibernation (prompt 24, shown only where
 * Android can pause an unused app), the phone maker's own background limits (prompt 24, on the makers [OemVendor] knows;
 * no check, since Android can't tell an app whether they are lifted) and the notification permission. Opened by the gear on the status screen, and by
 * itself the first time the status screen opens after install. The status screen shows a red banner while usage access
 * is off and an amber one while any of the others is missing.
 *
 * A granted card shows a check and "Manage", which opens the system's page for it: an app cannot give any of these
 * up itself, so there is no "revoke" here.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var usageAccess: PermissionCard
    private lateinit var battery: PermissionCard
    private lateinit var notifications: PermissionCard
    private lateinit var hibernation: PermissionCard
    private lateinit var focusAccess: PermissionCard

    // The backport's page (Android 11) answers through a result; every page is read again on resume anyway.
    private val manageHibernation = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { updateCards() }

    // Once the system has stopped showing its dialog, a denial answers at once; settings are the only way left.
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            Notifications.openSettings(this)
        }
        updateCards()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        applySystemBarInsets(findViewById(R.id.root))

        usageAccess = PermissionCard(
            findViewById(R.id.ivUsageAccessCheck), findViewById(R.id.tvUsageAccessStatus),
            findViewById(R.id.btnGrantUsageAccess), findViewById(R.id.btnManageUsageAccess)
        )
        battery = PermissionCard(
            findViewById(R.id.ivBatteryCheck), findViewById(R.id.tvBatteryStatus),
            findViewById(R.id.btnExcludeBattery), findViewById(R.id.btnManageBattery)
        )
        notifications = PermissionCard(
            findViewById(R.id.ivNotificationCheck), findViewById(R.id.tvNotificationStatus),
            findViewById(R.id.btnAllowNotifications), findViewById(R.id.btnManageNotifications)
        )

        usageAccess.grant.setOnClickListener { PermissionHelper.openUsageAccessSettings(this) }
        usageAccess.manage.setOnClickListener { PermissionHelper.openUsageAccessSettings(this) }

        battery.grant.setOnClickListener { PermissionHelper.openBatteryOptimizationSettings(this) }
        battery.manage.setOnClickListener { PermissionHelper.openBatteryOptimizationList(this) }

        notifications.grant.setOnClickListener {
            if (Notifications.hasPermission(this)) {
                // Granted, but the app's notifications were turned off in settings.
                Notifications.openSettings(this)
            } else {
                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        notifications.manage.setOnClickListener { Notifications.openSettings(this) }

        hibernation = PermissionCard(
            findViewById(R.id.ivHibernationCheck), findViewById(R.id.tvHibernationStatus),
            findViewById(R.id.btnTurnOffHibernation), findViewById(R.id.btnManageHibernation)
        )
        hibernation.grant.setOnClickListener { openHibernationPage() }
        hibernation.manage.setOnClickListener { openHibernationPage() }

        OemBackgroundSettings.vendor?.let { vendor ->
            findViewById<View>(R.id.cardOemBackground).visibility = View.VISIBLE
            findViewById<TextView>(R.id.tvOemTitle).setText(OemBackgroundSettings.title(vendor))
            findViewById<TextView>(R.id.tvOemText).setText(OemBackgroundSettings.text(vendor))
            findViewById<View>(R.id.btnOpenOemSettings).setOnClickListener { OemBackgroundSettings.open(this, vendor) }
        }

        focusAccess = PermissionCard(
            findViewById(R.id.ivFocusAccessCheck), findViewById(R.id.tvFocusAccessStatus),
            findViewById(R.id.btnAllowFocusAccess), findViewById(R.id.btnManageFocusAccess)
        )
        focusAccess.grant.setOnClickListener { openFocusAccess() }
        focusAccess.manage.setOnClickListener { openFocusAccess() }

        findViewById<View>(R.id.btnSettingsDone).setOnClickListener { finish() }
    }

    private fun openFocusAccess() {
        try {
            startActivity(FocusModeController.accessIntent())
        } catch (_: Exception) {
            PermissionHelper.openAppDetails(this)
        }
    }

    override fun onResume() {
        super.onResume()
        updateCards()
    }

    private fun updateCards() {
        usageAccess.show(
            PermissionHelper.hasUsageStatsPermission(this),
            getString(R.string.usage_access_on), getString(R.string.usage_access_off)
        )
        battery.show(
            PermissionHelper.isIgnoringBatteryOptimizations(this),
            getString(R.string.battery_not_optimized), getString(R.string.battery_optimized)
        )
        notifications.show(
            Notifications.canPost(this, Notifications.CHANNEL_SYNC_PROBLEMS),
            getString(R.string.notifications_on), getString(R.string.notifications_off)
        )
        // Prompt 30: only while the focus mode is on; it is in no banner, since nothing else needs it.
        val focusOn = FocusPreferences(this).enabled
        findViewById<View>(R.id.cardFocusAccess).visibility = if (focusOn) View.VISIBLE else View.GONE
        if (focusOn) {
            focusAccess.show(
                FocusModeController.hasAccess(this),
                getString(R.string.focus_access_on), getString(R.string.focus_access_off)
            )
            // A grant made on the system's page is acted on at once, not at the next sync.
            FocusModeMonitor.kick(this)
        }
        lifecycleScope.launch {
            val state = AppHibernation.state(this@SettingsActivity)
            findViewById<View>(R.id.cardHibernation).visibility = if (state.shown) View.VISIBLE else View.GONE
            if (state.shown) {
                hibernation.show(
                    state == HibernationState.EXEMPT,
                    getString(R.string.hibernation_exempt), getString(R.string.hibernation_restricted)
                )
            }
        }
    }

    private fun openHibernationPage() {
        try {
            manageHibernation.launch(AppHibernation.manageIntent(this))
        } catch (_: Exception) {
            // The feature went away under us (the backport uninstalled): the app's own details page instead.
            PermissionHelper.openAppDetails(this)
        }
    }

    private class PermissionCard(val check: View, val status: TextView, val grant: View, val manage: View) {
        fun show(granted: Boolean, grantedText: String, missingText: String) {
            check.visibility = if (granted) View.VISIBLE else View.GONE
            status.text = if (granted) grantedText else missingText
            grant.visibility = if (granted) View.GONE else View.VISIBLE
            manage.visibility = if (granted) View.VISIBLE else View.GONE
        }
    }

    companion object {
        private const val PREFS = "settings_prefs"
        private const val KEY_SHOWN = "first_run_shown"

        /** True once per install: the first time it is asked, which the status screen does on its first open. */
        fun takeFirstRun(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_SHOWN, false)) return false
            prefs.edit().putBoolean(KEY_SHOWN, true).apply()
            return true
        }

        fun intent(context: Context) = Intent(context, SettingsActivity::class.java)
    }
}
