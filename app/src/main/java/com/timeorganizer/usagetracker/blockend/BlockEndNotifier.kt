package com.timeorganizer.usagetracker.blockend

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.capture.StopNoteRules
import com.timeorganizer.usagetracker.notify.Notifications
import java.util.Date

/**
 * The heads-up: "Thesis ends in 5 min" — "Next: Email at 11:30." (or "Nothing planned after.") — with **OK** and **Note
 * where I stopped**, an inline reply (decision 33-4): the line is typed in the shade and goes to the stop notes' queue
 * without opening anything. Both buttons, the swipe and the wake go to [BlockEndActionReceiver]. One id: a heads-up for
 * the next block replaces the last.
 *
 * On its own channel (`block_end`): default importance and silent, so it sits in the shade and never peeks over the app in
 * use — ordinary, not a reminder. Names show on the lock screen like the other nudges' (decision 33-3): Android's own
 * "sensitive content" setting decides.
 *
 * **The wake** is `setAndAllowWhileIdle`, as the ramp's: inexact (a little late in Doze, never early), no permission. One
 * alarm, re-planned after every evaluation that heard from the server.
 */
object BlockEndNotifier {

    /** The intent extra every action carries: the block the heads-up is about. */
    const val EXTRA_BLOCK_ID = "blockId"

    /** The wake's planned instant, for the diagnostics' "alarm: late" line. */
    const val EXTRA_PLANNED_MS = "plannedMs"

    /** The inline reply's key. */
    const val KEY_NOTE = "stopNote"

    fun post(context: Context, nudge: BlockEndNudge) {
        val block = nudge.block
        val minutes = ((nudge.leftMs + BlockEndPolicy.MINUTE_MS - 1) / BlockEndPolicy.MINUTE_MS).toInt().coerceAtLeast(1)
        val title = if (block.activityName.isNotBlank()) {
            context.resources.getQuantityString(R.plurals.notify_block_end_title, minutes, block.activityName, minutes)
        } else {
            context.resources.getQuantityString(R.plurals.notify_block_end_title_unnamed, minutes, minutes)
        }
        val text = when (nudge.after) {
            BlockEndAfter.NEXT -> nudge.next?.let { next ->
                val at = DateFormat.getTimeFormat(context).format(Date(next.startMs))
                if (next.activityName.isNotBlank()) {
                    context.getString(R.string.notify_block_end_next, next.activityName, at)
                } else {
                    context.getString(R.string.notify_block_end_next_unnamed, at)
                }
            }
            BlockEndAfter.NOTHING -> context.getString(R.string.notify_block_end_nothing)
            BlockEndAfter.UNKNOWN -> null
        }

        val builder = NotificationCompat.Builder(context, Notifications.CHANNEL_BLOCK_END)
            .setSmallIcon(R.drawable.ic_stat_block_end)
            .setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(true)
            .addAction(0, context.getString(R.string.notify_block_end_ok), broadcast(context, BlockEndActionReceiver.ACTION_OK, block.plannerTaskId))
        text?.let(builder::setContentText)
        if (StopNoteRules.canWrite(block.plannerTaskId)) builder.addAction(noteAction(context, block.plannerTaskId))

        val notification = builder
            .setDeleteIntent(broadcast(context, BlockEndActionReceiver.ACTION_DISMISSED, block.plannerTaskId))
            .setAutoCancel(true)
            .setTimeoutAfter((block.endMs - System.currentTimeMillis()).coerceAtLeast(BlockEndPolicy.MINUTE_MS))
            .build()

        Notifications.post(context, Notifications.ID_BLOCK_END, notification)
    }

    fun cancel(context: Context) = Notifications.cancel(context, Notifications.ID_BLOCK_END)

    /** Replaces the planned wake; `null` cancels it. */
    fun scheduleWake(context: Context, atMs: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        // When it was planned rides along for the diagnostics; extras don't change which PendingIntent this is.
        val wake = broadcast(context, BlockEndActionReceiver.ACTION_WAKE, blockId = 0L) { putExtra(EXTRA_PLANNED_MS, atMs ?: 0L) }
        if (atMs == null) alarms.cancel(wake) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, wake)
    }

    /**
     * **Note where I stopped**: an inline reply. Its PendingIntent must be mutable for the system to add the typed text
     * (Android 12+); it names our receiver explicitly, so nothing else can be slipped in.
     */
    private fun noteAction(context: Context, blockId: Long): NotificationCompat.Action {
        val input = RemoteInput.Builder(KEY_NOTE)
            .setLabel(context.getString(R.string.notify_block_end_note_hint))
            .build()
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val intent = PendingIntent.getBroadcast(
            context,
            requestCode(BlockEndActionReceiver.ACTION_NOTE),
            Intent(context, BlockEndActionReceiver::class.java)
                .setAction(BlockEndActionReceiver.ACTION_NOTE)
                .putExtra(EXTRA_BLOCK_ID, blockId),
            mutable or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Action.Builder(0, context.getString(R.string.notify_block_end_note), intent)
            .addRemoteInput(input)
            .setAllowGeneratedReplies(false)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
    }

    /** One request code per action, so their extras never overwrite each other's. */
    private fun requestCode(action: String) = Notifications.ID_BLOCK_END * 10 + BlockEndActionReceiver.ACTIONS.indexOf(action)

    private fun broadcast(
        context: Context,
        action: String,
        blockId: Long,
        extras: Intent.() -> Unit = {}
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode(action),
        Intent(context, BlockEndActionReceiver::class.java).setAction(action).putExtra(EXTRA_BLOCK_ID, blockId).apply(extras),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}
