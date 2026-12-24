package com.timeorganizer.usagetracker.health

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import kotlinx.coroutines.launch

/**
 * The energy check-in, over whatever was on screen: five big buttons, an optional mood row, **Done**. Two taps. Noted at any time,
 * also when the daily question is off or answered: the switch ends the asking, not the noting. Translucent and in its own task,
 * like quick capture; stored first, sent after ([HealthSender]).
 */
class CheckInActivity : AppCompatActivity() {

    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val builder = MaterialAlertDialogBuilder(this).setOnCancelListener { finish() }
        if (!AuthPreferences.get(this).isLoggedIn) {
            dialog = builder.setMessage(R.string.health_signed_out).setPositiveButton(android.R.string.ok) { _, _ -> finish() }.show()
            return
        }

        val view = LayoutInflater.from(this).inflate(R.layout.dialog_check_in, null)
        val energy = view.findViewById<MaterialButtonToggleGroup>(R.id.groupEnergy)
        val mood = view.findViewById<MaterialButtonToggleGroup>(R.id.groupMood)
        val shown = builder.setTitle(R.string.energy_ask)
            .setView(view)
            .setPositiveButton(R.string.energy_done) { _, _ -> level(energy)?.let { save(it, level(mood)) } ?: finish() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .show()
        dialog = shown

        val done = shown.getButton(AlertDialog.BUTTON_POSITIVE)
        done.isEnabled = level(energy) != null
        energy.addOnButtonCheckedListener { _, _, _ -> done.isEnabled = level(energy) != null }
    }

    override fun onDestroy() {
        dialog?.setOnCancelListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }

    /** The picked button's place in its row, 1–5; `null` with none picked. */
    private fun level(group: MaterialButtonToggleGroup): Int? {
        val picked = group.checkedButtonId.takeIf { it != View.NO_ID } ?: return null
        return (0 until group.childCount).firstOrNull { group.getChildAt(it).id == picked }?.plus(1)
    }

    private fun save(energy: Int, mood: Int?) {
        val app = applicationContext
        val checkIn = HealthSender.checkIn(app, energy, mood, HealthSource.TILE)
        lifecycleScope.launch {
            Toast.makeText(app, if (checkIn.stored.await()) R.string.health_saved else R.string.health_not_stored, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, CheckInActivity::class.java)
    }
}
