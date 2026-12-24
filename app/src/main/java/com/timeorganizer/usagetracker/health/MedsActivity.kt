package com.timeorganizer.usagetracker.health

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.Date

/**
 * The Meds dialogs, over whatever was on screen: the picker ("which one did you take?"), and "Already taken at 08:12. Log
 * another?". The widget's line opens it too ([tapIntent]), unseen when the tap can be logged at once: a receiver couldn't show a
 * dialog (Android 12).
 *
 * **The only place a medication's name is ever shown**: read from the server when the picker opens, kept in this screen's memory,
 * gone with it. Translucent and in its own task, like quick capture.
 */
class MedsActivity : AppCompatActivity() {

    private var dialog: AlertDialog? = null
    private val source: HealthSource get() = HealthSource.of(intent?.getStringExtra(EXTRA_SOURCE))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Nothing is restored: the names are never saved, and a restored tap must not log a second dose.
        if (savedInstanceState != null) {
            finish()
            return
        }
        if (!AuthPreferences.get(this).isLoggedIn) {
            say(R.string.health_signed_out)
            return
        }
        when (intent?.action) {
            ACTION_TAP -> tap()
            ACTION_ALREADY -> askAnother(intent.getLongExtra(EXTRA_MEDICATION, 0L), intent.getLongExtra(EXTRA_AT, 0L))
            else -> pick()
        }
    }

    override fun onDestroy() {
        dialog?.setOnCancelListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }

    private fun tap() {
        val tapped = HealthSender.tap(this, source)
        lifecycleScope.launch {
            when (val result = withTimeoutOrNull(ANSWER_WAIT_MS) { tapped.await() }) {
                null -> done(DoseAnswer.Queued)
                TapResult.Pick -> pick()
                is TapResult.Answered -> answer(result.medicationId, result.answer)
            }
        }
    }

    private fun pick() {
        replaceDialog(builder().setMessage(R.string.meds_loading))
        lifecycleScope.launch {
            val today = HealthClient.withNames(applicationContext)
            HealthMonitor.redraw(applicationContext)
            val rows = today?.let { MedsPicker.rows(it, words(), { at -> clock(at.hour, at.minute) }, ::clock) }
            when {
                rows == null -> replaceDialog(
                    builder().setMessage(R.string.meds_not_loaded)
                        .setPositiveButton(R.string.meds_try_again) { _, _ -> pick() }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
                )
                rows.isEmpty() -> say(R.string.meds_none)
                else -> replaceDialog(
                    builder().setTitle(R.string.meds_pick_title)
                        .setAdapter(RowsAdapter(rows)) { _, index -> log(rows[index].medicationId, another = false) }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
                )
            }
        }
    }

    private fun askAnother(medicationId: Long, atMs: Long) {
        if (medicationId <= 0) {
            finish()
            return
        }
        replaceDialog(
            builder().setTitle(getString(R.string.meds_already_title, clock(atMs)))
                .setMessage(R.string.meds_already_text)
                .setPositiveButton(R.string.meds_already_yes) { _, _ -> log(medicationId, another = true) }
                .setNegativeButton(R.string.meds_already_no) { _, _ -> finish() }
        )
    }

    private fun log(medicationId: Long, another: Boolean) {
        val sending: Deferred<DoseAnswer> = HealthSender.dose(this, medicationId, another, source)
        lifecycleScope.launch {
            // Past the wait the tap is stored and goes on by itself; "already taken" then only redraws, never a late dialog.
            answer(medicationId, withTimeoutOrNull(ANSWER_WAIT_MS) { sending.await() } ?: DoseAnswer.Queued)
        }
    }

    private fun answer(medicationId: Long, answer: DoseAnswer) {
        if (answer is DoseAnswer.Already) askAnother(medicationId, answer.atMs) else done(answer)
    }

    private fun done(answer: DoseAnswer) {
        val text = when (answer) {
            DoseAnswer.Logged, is DoseAnswer.Already -> R.string.health_saved
            DoseAnswer.Queued -> R.string.health_waiting
            DoseAnswer.Refused -> R.string.meds_refused
            DoseAnswer.NotStored -> R.string.health_not_stored
        }
        Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun say(message: Int) =
        replaceDialog(builder().setMessage(message).setPositiveButton(android.R.string.ok) { _, _ -> finish() })

    private fun builder() = MaterialAlertDialogBuilder(this).setOnCancelListener { finish() }

    private fun replaceDialog(next: MaterialAlertDialogBuilder) {
        dialog?.setOnCancelListener(null)
        dialog?.dismiss()
        dialog = next.show()
    }

    private fun words() = MedsRowWords(
        logOne = getString(R.string.meds_log_one),
        skipped = { getString(R.string.meds_skipped, it) },
        lastTaken = { getString(R.string.meds_last_taken, it) }
    )

    private fun clock(ms: Long): String = DateFormat.getTimeFormat(this).format(Date(ms))

    private fun clock(hour: Int, minute: Int): String = clock(
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }.timeInMillis
    )

    /** The name, and under it the times. */
    private inner class RowsAdapter(private val rows: List<MedsRow>) :
        ArrayAdapter<MedsRow>(this@MedsActivity, android.R.layout.simple_list_item_2, android.R.id.text1, rows) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            super.getView(position, convertView, parent).apply {
                findViewById<TextView>(android.R.id.text1).text = rows[position].name
                findViewById<TextView>(android.R.id.text2).text = rows[position].detail
            }
    }

    companion object {
        /** How long a tap waits for the server before it says "saved, will send"; the sending goes on. */
        const val ANSWER_WAIT_MS = 5_000L

        private const val ACTION_TAP = "com.timeorganizer.usagetracker.health.TAP"
        private const val ACTION_PICK = "com.timeorganizer.usagetracker.health.PICK"
        private const val ACTION_ALREADY = "com.timeorganizer.usagetracker.health.ALREADY"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_MEDICATION = "medication"
        private const val EXTRA_AT = "at"

        /** Log it if it can only mean one medication, else the picker: the widget's line. */
        fun tapIntent(context: Context, source: HealthSource): Intent = intent(context, ACTION_TAP, source)

        fun pickIntent(context: Context, source: HealthSource): Intent = intent(context, ACTION_PICK, source)

        fun alreadyIntent(context: Context, source: HealthSource, medicationId: Long, atMs: Long): Intent =
            intent(context, ACTION_ALREADY, source).putExtra(EXTRA_MEDICATION, medicationId).putExtra(EXTRA_AT, atMs)

        private fun intent(context: Context, action: String, source: HealthSource): Intent =
            Intent(context, MedsActivity::class.java).setAction(action).putExtra(EXTRA_SOURCE, source.wire)
    }
}
