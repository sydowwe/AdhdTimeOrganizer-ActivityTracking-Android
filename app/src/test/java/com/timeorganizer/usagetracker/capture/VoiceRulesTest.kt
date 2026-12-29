package com.timeorganizer.usagetracker.capture

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceRulesTest {

    // ---- the language ------------------------------------------------------

    @Test
    fun theLanguageChosenLast_winsOverThePhones() {
        assertEquals(VoiceLanguage.SLOVAK, VoiceRules.language("sk-SK", "en"))
        assertEquals(VoiceLanguage.ENGLISH, VoiceRules.language("en-US", "sk"))
    }

    @Test
    fun withNothingChosen_itIsThePhonesLanguage_elseSlovak() {
        assertEquals(VoiceLanguage.ENGLISH, VoiceRules.language(null, "en"))
        assertEquals(VoiceLanguage.SLOVAK, VoiceRules.language(null, "sk"))
        assertEquals(VoiceLanguage.SLOVAK, VoiceRules.language(null, "de"))
        assertEquals(VoiceLanguage.SLOVAK, VoiceRules.language(null, null))
    }

    @Test
    fun aKeptTagThisVersionDoesNotKnow_isIgnored() {
        assertEquals(VoiceLanguage.ENGLISH, VoiceRules.language("cs-CZ", "en"))
    }

    // ---- how it ended ------------------------------------------------------

    @Test
    fun words_areHeard_andAnOkWithoutAnyIsNothing() {
        assertEquals(VoiceOutcome.HEARD, VoiceRules.outcome(Activity.RESULT_OK, "Kúpiť mlieko"))
        assertEquals(VoiceOutcome.NOTHING, VoiceRules.outcome(Activity.RESULT_OK, " "))
        assertEquals(VoiceOutcome.NOTHING, VoiceRules.outcome(Activity.RESULT_OK, null))
    }

    @Test
    fun backingOut_isNotAFailure() {
        assertEquals(VoiceOutcome.CANCELLED, VoiceRules.outcome(Activity.RESULT_CANCELED, null))
    }

    /** No match, client, server, network and audio error. */
    @Test
    fun everyErrorCode_isNothingHeard() {
        for (code in 1..5) assertEquals(VoiceOutcome.NOTHING, VoiceRules.outcome(code, null))
    }
}
