package com.timeorganizer.usagetracker.watch

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * "Countdown in the status bar" (prompt 32, decision 32-5): an opt-in, off by default, for Android 16's promoted ongoing
 * notifications ("Live Updates"). While it is on and a block covers now, the watcher's notification asks to be promoted, and
 * Android shows it as a chip in the status bar and at the top of the shade. It has to be ongoing for that, which the watcher's
 * notification otherwise isn't (since 1.2.1); everyone who hasn't turned this on keeps the swipeable one.
 *
 * Android decides whether to promote: the user can turn it off per app (Settings → the app's notifications), and a maker's
 * skin may not show it. This phone's setting, not the account's: kept on an account switch.
 */
object CountdownChip {

    private const val PREFS = "watch_countdown_chip"
    private const val KEY_ON = "on"

    @Volatile
    private var on: MutableStateFlow<Boolean>? = null

    /** Android 16 (API 36) and later: older phones have no promoted notifications, and the card is hidden. */
    fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    /** The user's opt-in, on a phone that can show it. */
    fun isOn(context: Context): Boolean = supported() && state(context.applicationContext).value

    internal fun flow(context: Context): StateFlow<Boolean> = state(context.applicationContext)

    fun set(context: Context, value: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, value).apply()
        state(app).value = value
    }

    /** `false` when the user has turned "Live Updates" off for this app; always `false` before Android 16. */
    fun allowedBySystem(context: Context): Boolean =
        NotificationManagerCompat.from(context).canPostPromotedNotifications()

    /** The app's own page for promoted notifications (Android 16), where "Live Updates" are turned back on. */
    fun openSystemSettings(context: Context) {
        if (!supported()) return
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
    }

    private fun state(app: Context): MutableStateFlow<Boolean> =
        on ?: synchronized(this) {
            on ?: MutableStateFlow(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false))
                .also { on = it }
        }
}
