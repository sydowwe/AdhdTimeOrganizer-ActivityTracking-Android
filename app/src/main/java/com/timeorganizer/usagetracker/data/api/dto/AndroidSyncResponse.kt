package com.timeorganizer.usagetracker.data.api.dto

data class AndroidSyncResponse(
    val accepted: Int,
    val duplicatesSkipped: Int,
    /** Sessions the server refused one at a time. Absent (0) from servers before 2026-10-18. */
    val dropped: Int,
    /**
     * Sessions of a package an active ignore rule covers, not stored. Absent (0) from servers before prompt 26a. The
     * phone drops its ignored packages before the outbox, so this counts only what it did not know about yet.
     */
    val ignored: Int,
    /**
     * Pickups the server holds after this request, out of those sent (prompt 14). **The acknowledgement**: `null` from a
     * server before 14, which ignored them, so they stay unsent.
     */
    val pickupsStored: Int?,
    val pickupsDropped: Int?,
    /** The loops' acknowledgement, as [pickupsStored]. */
    val loopsStored: Int?,
    val loopsDropped: Int?,
    val syncedUpToUtc: String?,
    /** The interruptions' acknowledgement (prompt 15), as [pickupsStored]: `null` from a server before 15. */
    val interruptionsStored: Int? = null,
    val interruptionsDropped: Int? = null,
    /** The derailments' acknowledgement, as [interruptionsStored]. */
    val derailmentsStored: Int? = null,
    val derailmentsDropped: Int? = null,
    /** The nudges' acknowledgement (prompt 29), as [pickupsStored]: `null` from a server before 29. */
    val nudgesStored: Int? = null,
    val nudgesDropped: Int? = null,
    /** The charges' acknowledgement (prompt 37), as [pickupsStored]: `null` from a server before 37. */
    val chargesStored: Int? = null,
    val chargesDropped: Int? = null
)
