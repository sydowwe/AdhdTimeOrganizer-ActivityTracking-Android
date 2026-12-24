package com.timeorganizer.usagetracker.focus

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import com.timeorganizer.usagetracker.MainActivity
import com.timeorganizer.usagetracker.R

/**
 * Owns the app's mode in Android: one automatic Do Not Disturb rule (`AutomaticZenRule`, prompt 30), made on first use and
 * switched on and off by [FocusModeMonitor]. Every call needs Do Not Disturb access (`ACCESS_NOTIFICATION_POLICY`, granted
 * by the user on the system's own page): each checks it first and does nothing without it, and nothing here throws.
 *
 * **What the mode lets through** (decision 30-6): alarms and media, calls from starred contacts and repeat callers; no
 * messages, conversations, reminders, events or system sounds. Notifications it silences don't peek, light, badge, wake the
 * ambient display or show their status-bar icon, but stay in the shade. The app's own nudge channels and the server's timer and
 * Health channels are marked to override Do Not Disturb (`Notifications.applyFocusBypass`) and get through, as "priority channels"
 * (decision 30-3). On Android 15+ the user can change all of this in Settings → Modes, and Android keeps their changes.
 *
 * **The grey screen** (Android 15+, decision 30-4) is the mode's `ZenDeviceEffects` grayscale, one of the four effects an
 * app may set (grayscale, dim wallpaper, dark theme, no ambient display); the rest are the system's.
 */
object FocusModeController {

    /**
     * Android's Modes API: `AutomaticZenRule.Builder`, device effects (the grey screen), the mode's own state, its type and
     * icon. **Not "API 35 or higher"**: Google shipped it in Android 15 behind a feature flag (`modes_api`), and a maker may
     * leave it off — the S23's One UI 7 (Android 15) has none of it, and 1.9.0 / 1.10.0 crashed there on start with
     * `NoSuchMethodError` (a missing method is an `Error`, past every `catch (Exception)`). So it is probed once: every
     * method used is looked up by reflection, and the old API 29 rule is used when any is missing.
     */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    val supportsGrey: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && modesApi

    private val modesApi: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && modesApiPresent()
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun modesApiPresent(): Boolean = try {
        AutomaticZenRule.Builder::class.java.getConstructor(String::class.java, Uri::class.java)
        AutomaticZenRule.Builder::class.java.getMethod("setDeviceEffects", ZenDeviceEffects::class.java)
        AutomaticZenRule::class.java.getMethod("getDeviceEffects")
        NotificationManager::class.java.getMethod("getAutomaticZenRuleState", String::class.java)
        ZenPolicy.Builder::class.java.getMethod("allowPriorityChannels", Boolean::class.javaPrimitiveType)
        Condition::class.java.getConstructor(Uri::class.java, String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        true
    } catch (_: Throwable) {
        false
    }

    fun hasAccess(context: Context): Boolean = try {
        manager(context)?.isNotificationPolicyAccessGranted == true
    } catch (_: Exception) {
        false
    }

    /** The system's list of apps with Do Not Disturb access, where the user grants it. */
    fun accessIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * The app's mode, made if it doesn't exist (the kept id gone, or prefs cleared: found again by its condition id so it is
     * never made twice), its grey screen brought in line with [grey] on Android 15+. `null` without access or on a failure.
     */
    fun ensure(context: Context, prefs: FocusPreferences, grey: Boolean): String? = guard(null) {
        val manager = manager(context) ?: return@guard null
        if (!manager.isNotificationPolicyAccessGranted) return@guard null
        val conditionId = conditionId(context)
        val existing = prefs.ruleId?.let { id -> manager.getAutomaticZenRule(id)?.let { id to it } }
            ?: manager.automaticZenRules.entries.firstOrNull { it.value.conditionId == conditionId }?.let { it.key to it.value }
        if (existing != null) {
            val (id, rule) = existing
            prefs.ruleId = id
            // No effects read back as no `ZenDeviceEffects` at all: that is "not grey", not a difference. Comparing the null
            // itself rewrote the mode on every look, and each rewrite came back as a status broadcast (1.9.0's loop).
            if (supportsGrey && FocusRules.needsGreyUpdate(rule.deviceEffects?.shouldDisplayGrayscale(), grey)) {
                markWrite()
                manager.updateAutomaticZenRule(id, withGrey(rule, grey))
            }
            return@guard id
        }
        markWrite()
        manager.addAutomaticZenRule(newRule(context, grey)).also { prefs.ruleId = it }
    }

    /**
     * When the app last changed its own mode: Android answers each change with a status broadcast, which must not set off
     * another evaluation ([FocusRules.isEcho]).
     */
    @Volatile
    var lastWriteMs: Long = 0L
        private set

    private fun markWrite() {
        lastWriteMs = System.currentTimeMillis()
    }

    /** The mode is enabled in Android's settings; the user can turn it off there, after which setting it does nothing. */
    fun ruleEnabled(context: Context, id: String): Boolean = guard(false) {
        manager(context)?.getAutomaticZenRule(id)?.isEnabled == true
    }

    /**
     * What Android says the mode is: Android 15 reports the mode's own state; below it only the filter for every mode at
     * once is readable, so "all" reads off and anything else can't be told (`null`).
     */
    fun readsOn(context: Context, id: String): Boolean? = guard(null) {
        val manager = manager(context) ?: return@guard null
        if (supportsGrey) {
            when (manager.getAutomaticZenRuleState(id)) {
                Condition.STATE_TRUE -> true
                Condition.STATE_FALSE -> false
                else -> null
            }
        } else if (manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
            false
        } else {
            null
        }
    }

    fun set(context: Context, id: String, on: Boolean) {
        guard(Unit) {
            val state = if (on) Condition.STATE_TRUE else Condition.STATE_FALSE
            val summary = context.getString(R.string.focus_mode_condition)
            val condition = if (supportsGrey) {
                // A schedule's own change, not the user's: Android 15 lets a user's manual choice win over it.
                Condition(conditionId(context), summary, state, Condition.SOURCE_SCHEDULE)
            } else {
                Condition(conditionId(context), summary, state)
            }
            markWrite()
            manager(context)?.setAutomaticZenRuleState(id, condition)
        }
    }

    /** Takes the mode out of Android's settings: the switch went off, or the user signed out. */
    fun remove(context: Context, prefs: FocusPreferences) {
        val id = prefs.ruleId ?: return
        markWrite()
        guard(Unit) { manager(context)?.removeAutomaticZenRule(id) }
        prefs.ruleId = null
    }

    /**
     * The app's own mode is on now — what [com.timeorganizer.usagetracker.notify.PhoneSilence] asks so the nudges aren't held
     * by it. Android 15 says so itself; below it, the app's own record of turning it on.
     */
    fun ownModeOn(context: Context): Boolean = guard(false) {
        val prefs = FocusPreferences(context)
        if (!prefs.enabled) return@guard false
        val id = prefs.ruleId ?: return@guard false
        if (supportsGrey) {
            manager(context)?.getAutomaticZenRuleState(id) == Condition.STATE_TRUE
        } else {
            prefs.state.onForBlockId != null
        }
    }

    private fun conditionId(context: Context): Uri =
        Uri.Builder().scheme(Condition.SCHEME).authority(context.packageName).appendPath("planned-blocks").build()

    private fun policy(): ZenPolicy = ZenPolicy.Builder()
        .allowAlarms(true)
        .allowMedia(true)
        .allowCalls(ZenPolicy.PEOPLE_TYPE_STARRED)
        .allowRepeatCallers(true)
        .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
        .allowReminders(false)
        .allowEvents(false)
        .allowSystem(false)
        .showPeeking(false)
        .showFullScreenIntent(false)
        .showLights(false)
        .showBadges(false)
        .showStatusBarIcons(false)
        .showInAmbientDisplay(false)
        .showInNotificationList(true)
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE)
            // The Modes API's; without it (the S23), a channel that overrides Do Not Disturb gets through priority-only anyway.
            if (supportsGrey) allowPriorityChannels(true)
        }
        .build()

    private fun newRule(context: Context, grey: Boolean): AutomaticZenRule {
        val name = context.getString(R.string.focus_mode_rule_name)
        // Android 15's Modes page links "manage in the app" here: the status screen, with the mode's card.
        val configuration = ComponentName(context, MainActivity::class.java)
        if (supportsGrey) return newRule35(context, name, configuration, grey)
        return AutomaticZenRule(
            name, null, configuration, conditionId(context), policy(), NotificationManager.INTERRUPTION_FILTER_PRIORITY, true
        )
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun newRule35(context: Context, name: String, configuration: ComponentName, grey: Boolean): AutomaticZenRule =
        AutomaticZenRule.Builder(name, conditionId(context))
            .setConfigurationActivity(configuration)
            .setZenPolicy(policy())
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            .setType(AutomaticZenRule.TYPE_SCHEDULE_CALENDAR)
            .setTriggerDescription(context.getString(R.string.focus_mode_trigger))
            .setIconResId(R.drawable.ic_stat_focus_mode)
            // Only the plan turns it on; the user can still turn it off from the tile.
            .setManualInvocationAllowed(false)
            .setDeviceEffects(greyEffects(grey))
            .build()

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun withGrey(rule: AutomaticZenRule, grey: Boolean): AutomaticZenRule {
        val effects = ZenDeviceEffects.Builder(rule.deviceEffects ?: ZenDeviceEffects.Builder().build())
            .setShouldDisplayGrayscale(grey)
            .build()
        return AutomaticZenRule.Builder(rule).setDeviceEffects(effects).build()
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun greyEffects(grey: Boolean): ZenDeviceEffects = ZenDeviceEffects.Builder().setShouldDisplayGrayscale(grey).build()

    private fun manager(context: Context): NotificationManager? = context.getSystemService(NotificationManager::class.java)

    /**
     * Access withdrawn between the check and the call throws `SecurityException`; a vendor's oddity may throw anything —
     * including a `LinkageError` (`NoSuchMethodError`) for an API the maker left out, which `catch (Exception)` misses.
     */
    private inline fun <T> guard(fallback: T, block: () -> T): T = try {
        block()
    } catch (_: Exception) {
        fallback
    } catch (_: LinkageError) {
        fallback
    }
}
