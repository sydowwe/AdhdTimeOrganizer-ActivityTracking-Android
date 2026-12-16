package com.timeorganizer.usagetracker.today

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.now.NextAction
import com.timeorganizer.usagetracker.now.NextActions
import com.timeorganizer.usagetracker.now.NextEffort
import com.timeorganizer.usagetracker.now.NextReason
import com.timeorganizer.usagetracker.review.ReviewText
import com.timeorganizer.usagetracker.util.Constants
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

/**
 * The status screen's "Do this next" card (prompt 43): up to three to-dos that fit now, each a tap from the web app, where the
 * timer starts. The phone starts nothing. Logs nothing: titles and priority texts are the user's own words.
 */
object NextActionsCard {

    /** No card when there is nothing to offer, or nobody could be asked. */
    fun show(card: View, actions: NextActions?) {
        card.isVisible = actions != null
        val rows = card.findViewById<ViewGroup>(R.id.nextActionRows)
        rows.removeAllViews()
        val inflater = LayoutInflater.from(card.context)
        for (action in actions?.items.orEmpty()) {
            val row = inflater.inflate(R.layout.item_next_action, rows, false)
            row.findViewById<TextView>(R.id.tvNextTitle).text = action.title
            val details = details(card.context, action)
            row.findViewById<TextView>(R.id.tvNextDetails).apply {
                text = details
                isVisible = details.isNotEmpty()
            }
            row.setOnClickListener { open(it.context, action) }
            rows.addView(row)
        }
    }

    /** "15 m · Light · Due today by 17:00 · Fits your time"; a part the server didn't say is left out. */
    private fun details(context: Context, action: NextAction): String {
        val effort = action.effort?.let {
            val word = context.getString(
                when (it) {
                    NextEffort.LOW -> R.string.next_effort_low
                    NextEffort.MEDIUM -> R.string.next_effort_medium
                    NextEffort.HIGH -> R.string.next_effort_high
                }
            )
            if (action.effortGuessed) context.getString(R.string.next_effort_guessed, word) else word
        }
        val parts = listOfNotNull(action.estimateMinutes?.let { ReviewText.duration(it * 60L) }, effort) +
            action.reasons.mapNotNull { reason(context, it, action) }
        return parts.joinToString(" · ")
    }

    private fun reason(context: Context, reason: NextReason, action: NextAction): String? = when (reason) {
        // No red and no "how long ago".
        NextReason.DUE_PASSED -> context.getString(R.string.next_due_passed)
        NextReason.DUE_TODAY -> action.dueTime?.let { context.getString(R.string.next_due_today_by, clock(context, it)) }
            ?: context.getString(R.string.next_due_today)
        NextReason.DUE_TOMORROW -> context.getString(R.string.next_due_tomorrow)
        NextReason.DUE_THIS_WEEK -> context.getString(R.string.next_due_this_week)
        NextReason.HORIZON -> action.horizonText
        NextReason.MATCHES_ENERGY -> context.getString(R.string.next_matches_energy)
        NextReason.FITS_TIME -> context.getString(R.string.next_fits_time)
        NextReason.QUICK_WIN -> context.getString(R.string.next_quick_win)
        NextReason.ALREADY_STARTED -> context.getString(R.string.next_already_started)
    }

    /** The phone's 12 / 24 h setting, on a fixed winter day so a clock change today can't move the hour. */
    private fun clock(context: Context, time: LocalTime): String {
        val instant = time.atDate(LocalDate.of(2000, 1, 1)).atZone(ZoneId.systemDefault()).toInstant()
        return DateFormat.getTimeFormat(context).format(Date.from(instant))
    }

    private fun open(context: Context, action: NextAction) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(action.openUrl(Constants.WEB_APP_ROOT))))
        } catch (_: ActivityNotFoundException) {
            // No browser: nothing to open it with.
        }
    }
}
