package com.timeorganizer.usagetracker.util

import androidx.core.content.UnusedAppRestrictionsConstants

/**
 * **Pure.** Whether Android may hibernate this app (prompt 24): an app not opened for a few months has its permissions
 * taken back and, on Android 12+, its jobs stopped — the sync with them. On by default for every app, so a fresh install
 * starts out [RESTRICTED]. Read from `PackageManagerCompat.getUnusedAppRestrictionsStatus` by [AppHibernation].
 */
enum class HibernationState {
    /** Android may hibernate the app; the settings card and the status screen's setup banner offer to turn that off. */
    RESTRICTED,

    /** The user turned "Pause app activity if unused" off for this app. */
    EXEMPT,

    /** This phone has no such feature (no backport either): nothing to show. */
    NOT_AVAILABLE,

    /** The status couldn't be read: nothing is shown rather than a guess. */
    UNKNOWN;

    /** Whether the settings card shows at all. */
    val shown: Boolean get() = this == RESTRICTED || this == EXEMPT

    companion object {
        fun of(status: Int): HibernationState = when (status) {
            UnusedAppRestrictionsConstants.DISABLED -> EXEMPT
            UnusedAppRestrictionsConstants.API_30_BACKPORT,
            UnusedAppRestrictionsConstants.API_30,
            UnusedAppRestrictionsConstants.API_31 -> RESTRICTED
            UnusedAppRestrictionsConstants.FEATURE_NOT_AVAILABLE -> NOT_AVAILABLE
            else -> UNKNOWN
        }
    }
}
