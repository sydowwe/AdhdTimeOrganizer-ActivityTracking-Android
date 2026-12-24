package com.timeorganizer.usagetracker.health

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.DateFormat
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.util.openAndCollapse
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date

/**
 * The "Meds" Quick Settings tile: "08:00" while a dose of today is open, lit with "08:12 ✓" once none is. **Never a name, a count
 * or a "missed"**: anyone looking at the phone sees it. One tap logs the dose when it can only mean one medication (the owner,
 * 2026-12-24), else it opens the picker; on a locked phone it asks for the unlock first.
 *
 * Drawn each time the shade shows it, and again while it is open whenever something changes ([HealthMonitor.changes]): a tap here,
 * or Done on the reminder in the same shade.
 */
class MedsTileService : TileService() {

    private val scope = MainScope()
    private var listening: Job? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = scope.launch { HealthMonitor.changes.collect { draw() } }
        HealthMonitor.look(this)
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { act() } else act()
    }

    private fun act() {
        if (!AuthPreferences.get(this).isLoggedIn) {
            openAndCollapse(MedsActivity.pickIntent(this, HealthSource.TILE))
            return
        }
        // Started before anything waits, in the sender's own scope: the tap is stored even if the system lets this service go now.
        val tapped = HealthSender.tap(this, HealthSource.TILE)
        scope.launch {
            // An answer that comes late, or after the shade has closed, only redraws: never a dialog out of nowhere.
            val result = withTimeoutOrNull(MedsActivity.ANSWER_WAIT_MS) { tapped.await() } ?: return@launch
            when (result) {
                TapResult.Pick -> openAndCollapse(MedsActivity.pickIntent(this@MedsTileService, HealthSource.TILE))
                is TapResult.Answered -> (result.answer as? DoseAnswer.Already)?.let {
                    openAndCollapse(MedsActivity.alreadyIntent(this@MedsTileService, HealthSource.TILE, result.medicationId, it.atMs))
                }
            }
        }
    }

    private suspend fun draw() {
        val face = HealthMonitor.standing(applicationContext).face()
        qsTile?.apply {
            state = if (face.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = getString(R.string.meds_tile_label)
            subtitle = face.words.text(getString(R.string.health_waiting)) {
                DateFormat.getTimeFormat(this@MedsTileService).format(Date(it))
            }
            updateTile()
        }
    }
}
