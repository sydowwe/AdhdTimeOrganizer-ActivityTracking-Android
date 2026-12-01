package com.timeorganizer.usagetracker.receipt

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.timeorganizer.usagetracker.util.openAndCollapse

/**
 * The "Scan receipt" Quick Settings tile (RI05): a tap opens [ScanReceiptActivity] over whatever is on screen and closes the
 * shade. On a locked phone it asks for the unlock first: the receipt goes to the user's account. No state to show, so it is
 * always drawn inactive, like the Capture tile.
 */
class ScanReceiptTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { open() } else open()
    }

    private fun open() = openAndCollapse(ScanReceiptActivity.intent(this))
}
