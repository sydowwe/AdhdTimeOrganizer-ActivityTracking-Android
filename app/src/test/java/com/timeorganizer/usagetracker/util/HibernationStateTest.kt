package com.timeorganizer.usagetracker.util

import androidx.core.content.UnusedAppRestrictionsConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HibernationStateTest {

    @Test
    fun everyKindOfRestriction_isRestricted() {
        for (status in listOf(
            UnusedAppRestrictionsConstants.API_30_BACKPORT,
            UnusedAppRestrictionsConstants.API_30,
            UnusedAppRestrictionsConstants.API_31
        )) {
            assertEquals("$status", HibernationState.RESTRICTED, HibernationState.of(status))
        }
    }

    @Test
    fun turnedOffByTheUser_isExempt() {
        assertEquals(HibernationState.EXEMPT, HibernationState.of(UnusedAppRestrictionsConstants.DISABLED))
    }

    @Test
    fun noFeature_andAnError_showNothing() {
        assertEquals(HibernationState.NOT_AVAILABLE, HibernationState.of(UnusedAppRestrictionsConstants.FEATURE_NOT_AVAILABLE))
        assertEquals(HibernationState.UNKNOWN, HibernationState.of(UnusedAppRestrictionsConstants.ERROR))
        assertEquals(HibernationState.UNKNOWN, HibernationState.of(99))
        assertFalse(HibernationState.NOT_AVAILABLE.shown)
        assertFalse(HibernationState.UNKNOWN.shown)
    }

    @Test
    fun theCardShows_whenThereIsSomethingToTurnOffOrToManage() {
        assertTrue(HibernationState.RESTRICTED.shown)
        assertTrue(HibernationState.EXEMPT.shown)
    }
}
