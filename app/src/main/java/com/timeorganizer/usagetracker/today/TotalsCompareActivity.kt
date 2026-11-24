package com.timeorganizer.usagetracker.today

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.color.MaterialColors
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.review.ReviewText
import com.timeorganizer.usagetracker.sync.SyncLimits
import com.timeorganizer.usagetracker.util.InstalledApps
import com.timeorganizer.usagetracker.util.applySystemBarInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/**
 * "Counted vs Android" (prompt 20): this phone's time per app, ours against Android's own usage stats, and why they differ.
 * The status screen's "Today" line opens it. Read once per opening; nothing is kept, logged or sent.
 */
class TotalsCompareActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_totals_compare)
        applySystemBarInsets(findViewById(R.id.root))
        findViewById<View>(R.id.btnCompareDone).setOnClickListener { finish() }
        setUpWellbeing()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        val progress = findViewById<ProgressBar>(R.id.progressCompare)
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            val nowMs = System.currentTimeMillis()
            val comparison = TotalsReader.compare(this@TotalsCompareActivity, nowMs)
            // Labels and icons come from PackageManager: off the main thread, like the read.
            val installedApps = InstalledApps(this@TotalsCompareActivity)
            val rows = withContext(Dispatchers.IO) {
                comparison?.rows.orEmpty().map { row ->
                    Triple(row, SyncLimits.fitLabel(installedApps.label(row.packageName), row.packageName), installedApps.icon(row.packageName))
                }
            }
            progress.visibility = View.GONE
            render(comparison, rows, nowMs)
        }
    }

    private fun render(comparison: TotalsComparison?, rows: List<Triple<ComparisonRow, String, Drawable?>>, nowMs: Long) {
        val totals = findViewById<TextView>(R.id.tvCompareTotals)
        val note = findViewById<TextView>(R.id.tvCompareNote)
        val container = findViewById<LinearLayout>(R.id.compareRows)
        container.removeAllViews()

        if (comparison == null) {
            totals.text = getString(R.string.compare_unavailable)
            note.visibility = View.GONE
            return
        }
        totals.text = headline(this, comparison, nowMs)
        note.text = when {
            comparison.paused -> getString(R.string.compare_paused)
            rows.isEmpty() -> getString(R.string.compare_nothing)
            else -> null
        }
        note.visibility = if (note.text.isNullOrEmpty()) View.GONE else View.VISIBLE

        val inflater = LayoutInflater.from(this)
        val errorColor = MaterialColors.getColor(container, androidx.appcompat.R.attr.colorError)
        rows.forEach { (row, label, icon) ->
            val view = inflater.inflate(R.layout.item_compare_app, container, false)
            view.findViewById<ImageView>(R.id.ivAppIcon).setImageDrawable(
                icon ?: ContextCompat.getDrawable(this, android.R.drawable.sym_def_app_icon)
            )
            view.findViewById<TextView>(R.id.tvAppLabel).text = label
            view.findViewById<TextView>(R.id.tvAppFigures).text =
                getString(R.string.compare_row, ReviewText.duration(row.oursMs / 1000), ReviewText.duration(row.androidMs / 1000))
            view.findViewById<TextView>(R.id.tvAppNote).apply {
                text = when {
                    row.flagged -> getString(R.string.compare_flagged)
                    row.note == RowNote.HOME_SCREEN -> getString(R.string.compare_note_home)
                    row.note == RowNote.IGNORED -> getString(R.string.compare_note_ignored)
                    row.note == RowNote.OPEN_NOW -> getString(R.string.compare_note_open)
                    else -> null
                }
                if (row.flagged) setTextColor(errorColor)
                visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            container.addView(view)
        }
    }

    private fun setUpWellbeing() {
        val intent = WellbeingShortcut.intent(this) ?: return
        findViewById<View>(R.id.wellbeingGroup).visibility = View.VISIBLE
        findViewById<View>(R.id.btnOpenWellbeing).setOnClickListener {
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.compare_wellbeing_failed, Toast.LENGTH_SHORT).show()
            } catch (_: SecurityException) {
                Toast.makeText(this, R.string.compare_wellbeing_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, TotalsCompareActivity::class.java)

        /**
         * "Today: 2 h 18 m counted · Android 2 h 31 m", or "Since 01:00: …" when Android's day began elsewhere than local
         * midnight (its daily bucket rolls over on its own clock); the weekday too when that was before today.
         */
        fun headline(context: Context, comparison: TotalsComparison, nowMs: Long): String {
            val ours = ReviewText.duration(comparison.oursTotalMs / 1000)
            val android = ReviewText.duration(comparison.androidTotalMs / 1000)
            val zone = ZoneId.systemDefault()
            val dayStartMs = TodaySummary.dayStartMs(nowMs, zone)
            if (comparison.startsAt(dayStartMs)) return context.getString(R.string.compare_card_today, ours, android)

            val since = if (comparison.startMs >= dayStartMs) {
                DateFormat.getTimeFormat(context).format(Date(comparison.startMs))
            } else {
                val skeleton = if (DateFormat.is24HourFormat(context)) "EEEHHmm" else "EEEhmma"
                DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), comparison.startMs).toString()
            }
            return context.getString(R.string.compare_card_since, since, ours, android)
        }
    }
}
