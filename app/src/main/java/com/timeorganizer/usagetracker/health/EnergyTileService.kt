package com.timeorganizer.usagetracker.health

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.timeorganizer.usagetracker.util.openAndCollapse

/**
 * The "Energy" Quick Settings tile: a tap opens [CheckInActivity] over whatever is on screen. It works at any time, also when
 * nothing asks today. It shows no level, so it is always drawn inactive, like the Capture tile.
 */
class EnergyTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { open() } else open()
    }

    private fun open() = openAndCollapse(CheckInActivity.intent(this))
}
