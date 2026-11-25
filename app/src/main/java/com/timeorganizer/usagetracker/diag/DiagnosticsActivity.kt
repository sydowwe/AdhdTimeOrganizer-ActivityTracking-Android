package com.timeorganizer.usagetracker.diag

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.util.applySystemBarInsets
import kotlinx.coroutines.launch

/**
 * "Diagnostics" (prompt 24), from the status screen's sync card: how the app is set up, the outbox, the last syncs and the
 * decision log, with **Copy diagnostics** for a bug report. What it shows is exactly what is copied, and holds nothing about
 * the person ([DiagnosticsReport]). Read on every resume; nothing is sent anywhere.
 */
class DiagnosticsActivity : AppCompatActivity() {

    private var text: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diagnostics)
        applySystemBarInsets(findViewById(R.id.root))
        findViewById<View>(R.id.btnDiagnosticsDone).setOnClickListener { finish() }
        findViewById<View>(R.id.btnCopyDiagnostics).setOnClickListener { copy() }
    }

    override fun onResume() {
        super.onResume()
        val progress = findViewById<ProgressBar>(R.id.progressDiagnostics)
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            val report = DiagnosticsReport.format(DiagnosticsReader.read(this@DiagnosticsActivity))
            text = report
            findViewById<TextView>(R.id.tvDiagnostics).text = report
            progress.visibility = View.GONE
        }
    }

    private fun copy() {
        val report = text ?: return
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.diagnostics_title), report))
        // Android 13+ shows its own "Copied" confirmation; a toast as well would say it twice.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.diagnostics_copied, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        fun intent(context: Context) = Intent(context, DiagnosticsActivity::class.java)
    }
}
