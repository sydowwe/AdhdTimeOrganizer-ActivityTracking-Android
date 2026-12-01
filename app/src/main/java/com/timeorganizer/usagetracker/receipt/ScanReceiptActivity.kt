package com.timeorganizer.usagetracker.receipt

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import com.timeorganizer.usagetracker.util.Constants
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The receipt scanner (RI05, decisions 05-1…05-4), over whatever was on screen: the Quick Settings tile and the launcher
 * shortcut open it. Google's code scanner reads the QR (Play services draws it; no camera permission), [ScanFlow] asks our
 * server, eKasa and our server again, and one dialog says what happened: the shop and total with **Open** (the web's receipt
 * page), or why nothing was saved.
 *
 * **No queue** (05-2): with no signal it says so and keeps nothing. **The code is a key**: it lives only in this screen's
 * memory and the request bodies, never in an intent, the saved state, a log or the decision log.
 *
 * Translucent and in its own task, like quick capture, so it finishes back to the app it came over.
 */
class ScanReceiptActivity : AppCompatActivity() {

    private var dialog: AlertDialog? = null
    private var work: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Nothing is restored from savedInstanceState: a recreated screen simply scans again (the code is never saved).
        if (!AuthPreferences.get(this).isLoggedIn) {
            show(getString(R.string.receipt_problem_title), getString(R.string.receipt_signed_out), receiptId = null, scanAgain = false)
            return
        }
        startScanner()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    private fun startScanner() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode -> lookUp(barcode.rawValue) }
            .addOnCanceledListener { finish() }
            .addOnFailureListener {
                // Never log it: nothing in it helps, and a scanner error may echo what it read.
                show(getString(R.string.receipt_problem_title), getString(R.string.receipt_scanner_unavailable), receiptId = null, scanAgain = true)
            }
    }

    private fun lookUp(text: String?) {
        val working = MaterialAlertDialogBuilder(this)
            .setMessage(R.string.receipt_working)
            .setCancelable(true)
            .setOnCancelListener { work?.cancel(); finish() }
            .create()
        replaceDialog(working)
        work = lifecycleScope.launch {
            val outcome = ScanFlow.run(text, ReceiptCalls)
            showOutcome(outcome)
        }
    }

    private fun showOutcome(outcome: ScanOutcome) {
        when (outcome) {
            is ScanOutcome.Stored -> {
                val receipt = outcome.receipt
                val title = getString(if (receipt.alreadyStored) R.string.receipt_already_title else R.string.receipt_stored_title)
                val linked = getString(if (receipt.transactionId != null) R.string.receipt_linked else R.string.receipt_not_linked)
                val message = listOfNotNull(ScanText.line(receipt, currentLocale()), linked).joinToString("\n")
                show(title, message, receipt.id, scanAgain = true)
            }
            else -> show(getString(R.string.receipt_problem_title), problemText(outcome), receiptId = null, scanAgain = true)
        }
    }

    private fun problemText(outcome: ScanOutcome): String = when (outcome) {
        is ScanOutcome.Stored -> ""
        ScanOutcome.InvalidCode -> getString(R.string.receipt_invalid_code)
        ScanOutcome.Offline -> getString(R.string.receipt_offline)
        ScanOutcome.EkasaUnreachable -> getString(R.string.receipt_ekasa_unreachable)
        ScanOutcome.SignedOut -> getString(R.string.receipt_signed_out)
        ScanOutcome.NotOnServer -> getString(R.string.receipt_not_on_server)
        ScanOutcome.ServerFailed -> getString(R.string.receipt_server_failed)
        is ScanOutcome.Refused -> refusedText(outcome)
    }

    private fun refusedText(refused: ScanOutcome.Refused): String = when (refused.errorCode) {
        "NotRegisteredYet" -> {
            val window = refused.window
            if (window == null) {
                getString(R.string.receipt_not_registered_no_date)
            } else {
                val date = ScanText.againFrom(LocalDate.now(), window)
                    .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale()))
                if (window.upTo) getString(R.string.receipt_not_registered_up_to, window.days, date)
                else getString(R.string.receipt_not_registered_yet, date)
            }
        }
        "NotFound" -> getString(R.string.receipt_not_found)
        "NeverRegistered" -> getString(R.string.receipt_never_registered)
        "BadLookup" -> getString(R.string.receipt_bad_lookup)
        "ServiceDown" -> getString(R.string.receipt_service_down)
        "UnreadableAnswer" -> getString(R.string.receipt_unreadable_answer)
        "AnswerDoesntMatchCode" -> getString(R.string.receipt_answer_doesnt_match)
        "NotAPurchase" -> getString(R.string.receipt_not_a_purchase)
        "LinesDontMatchTotal" -> getString(R.string.receipt_lines_dont_match)
        else -> getString(R.string.receipt_server_failed)
    }

    private fun show(title: String, message: String, receiptId: Long?, scanAgain: Boolean) {
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setOnCancelListener { finish() }
        if (receiptId != null) {
            builder.setPositiveButton(R.string.receipt_open) { _, _ -> openReceipt(receiptId) }
        }
        if (scanAgain) {
            builder.setNeutralButton(R.string.receipt_scan_another) { _, _ -> startScanner() }
        }
        builder.setNegativeButton(R.string.receipt_close) { _, _ -> finish() }
        replaceDialog(builder.create())
    }

    private fun replaceDialog(next: AlertDialog) {
        dialog?.setOnCancelListener(null)
        dialog?.dismiss()
        dialog = next
        next.show()
    }

    private fun openReceipt(receiptId: Long) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(receiptLink(receiptId))))
        } catch (_: ActivityNotFoundException) {
            // No browser: the receipt is saved all the same.
        }
        finish()
    }

    private fun currentLocale(): Locale = resources.configuration.locales[0] ?: Locale.getDefault()

    companion object {
        const val ACTION_SCAN = "com.timeorganizer.usagetracker.receipt.SCAN"

        fun intent(context: Context): Intent = Intent(context, ScanReceiptActivity::class.java).setAction(ACTION_SCAN)

        /** **Pure.** The web's receipt page: `https://…/finance/receipts/12`. The id is not a key; the code never goes in a URL. */
        fun receiptLink(receiptId: Long, webAppRoot: String = Constants.WEB_APP_ROOT): String = "${webAppRoot}finance/receipts/$receiptId"
    }
}
