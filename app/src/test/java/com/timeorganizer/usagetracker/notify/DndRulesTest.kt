package com.timeorganizer.usagetracker.notify

import com.timeorganizer.usagetracker.push.ServerChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's own focus mode against the user's Do Not Disturb (prompt 30): which one keeps the nudges quiet. */
class DndRulesTest {

    @Test
    fun noDoNotDisturb_silencesNothing() {
        assertFalse(DndRules.silences(DndFilter.OFF, ownModeOn = false))
        assertFalse(DndRules.silences(DndFilter.OFF, ownModeOn = true))
    }

    @Test
    fun theUsersOwnDoNotDisturb_holdsTheNudges() {
        assertTrue(DndRules.silences(DndFilter.PRIORITY, ownModeOn = false))
        assertTrue(DndRules.silences(DndFilter.ALARMS, ownModeOn = false))
        assertTrue(DndRules.silences(DndFilter.NONE, ownModeOn = false))
    }

    @Test
    fun theAppsOwnFocusMode_letsTheNudgesSpeak() {
        assertFalse(DndRules.silences(DndFilter.PRIORITY, ownModeOn = true))
    }

    @Test
    fun anythingStricterThanTheAppsMode_isSomeoneElses_andHoldsThem() {
        // The app's mode is priority-only: alarms only or total silence on top of it can only be the user's.
        assertTrue(DndRules.silences(DndFilter.ALARMS, ownModeOn = true))
        assertTrue(DndRules.silences(DndFilter.NONE, ownModeOn = true))
    }

    @Test
    fun throughTheMode_everyNudgeTheTimerPushAndHealth_notTheRest() {
        val through = Notifications.FOCUS_BYPASS_CHANNELS.toSet()

        assertEquals(
            setOf(
                Notifications.CHANNEL_DRIFT, Notifications.CHANNEL_START_RAMP, Notifications.CHANNEL_BREAKS,
                Notifications.CHANNEL_BLOCK_END, Notifications.CHANNEL_TIME_CHIME, Notifications.CHANNEL_LOOP_CHECK,
                Notifications.CHANNEL_PHONE_AWAY, Notifications.CHANNEL_BUDGET, ServerChannel.TIMERS.id,
                ServerChannel.HEALTH.id
            ),
            through
        )
        for (quiet in listOf(
            Notifications.CHANNEL_SYNC_PROBLEMS, Notifications.CHANNEL_EVENING_REVIEW, Notifications.CHANNEL_PAUSE,
            Notifications.CHANNEL_FOREGROUND_WATCH, Notifications.CHANNEL_ENERGY_QUESTION, ServerChannel.REMINDERS.id,
            ServerChannel.OTHER.id
        )) {
            assertFalse(quiet, quiet in through)
        }
    }
}
