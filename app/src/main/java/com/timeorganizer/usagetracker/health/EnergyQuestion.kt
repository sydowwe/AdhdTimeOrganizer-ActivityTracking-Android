package com.timeorganizer.usagetracker.health

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.notify.Notifications

/**
 * "How much energy do you have now?" with five buttons, at the day's first unlock ([MorningQuestion]). Silent and low, once a
 * Health day, gone at 04:00 or as soon as a check-in exists anywhere. A standard notification shows three buttons at most, so the
 * five are a view of its own, the widget's row ([R.layout.energy_row]). On a locked screen that hides sensitive content it says
 * only the area's name.
 */
object EnergyQuestion {

    fun post(context: Context, timeoutMs: Long) {
        fun builder(title: String) = NotificationCompat.Builder(context, Notifications.CHANNEL_ENERGY_QUESTION)
            .setSmallIcon(R.drawable.ic_stat_energy)
            .setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setTimeoutAfter(timeoutMs)

        val big = RemoteViews(context.packageName, R.layout.notification_energy)
        val small = RemoteViews(context.packageName, R.layout.energy_row)
        for (views in listOf(big, small)) EnergyButtons.bind(context, views, HealthSource.QUESTION)

        val notification = builder(context.getString(R.string.energy_ask))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(builder(context.getString(R.string.channel_server_health)).build())
            .build()
        Notifications.post(context, Notifications.ID_ENERGY_QUESTION, notification)
    }

    fun cancel(context: Context) = Notifications.cancel(context, Notifications.ID_ENERGY_QUESTION)
}

/** The row of five, on the widget and in the notification: one tap notes that level ([HealthActionReceiver]). */
object EnergyButtons {

    private val IDS = listOf(R.id.energy1, R.id.energy2, R.id.energy3, R.id.energy4, R.id.energy5)

    fun bind(context: Context, views: RemoteViews, source: HealthSource) {
        IDS.forEachIndexed { index, id ->
            val level = index + 1
            val tap = PendingIntent.getBroadcast(
                context,
                source.ordinal * 10 + level,
                HealthActionReceiver.checkIn(context, level, source),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(id, tap)
        }
    }
}
