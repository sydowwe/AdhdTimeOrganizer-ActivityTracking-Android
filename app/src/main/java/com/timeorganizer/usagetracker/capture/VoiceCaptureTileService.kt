package com.timeorganizer.usagetracker.capture

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.timeorganizer.usagetracker.util.openAndCollapse

/**
 * The "Speak a thought" Quick Settings tile (prompt 44): a tap opens [CaptureActivity] with Android's speech window already
 * listening. On a locked phone it asks for the unlock first, and it is always drawn inactive, both like [CaptureTileService].
 */
class VoiceCaptureTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { open() } else open()
    }

    private fun open() = openAndCollapse(CaptureActivity.voiceIntent(this))
}
