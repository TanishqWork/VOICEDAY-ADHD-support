package dev.voiceday.reminders

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val reminders = Reminders.get(context)
                val id = intent.data?.lastPathSegment
                val alertAt = intent.getLongExtra(ALERT_AT, -1)
                when (intent.action) {
                    ALARM -> reminders.deliverDue()
                    DONE -> if (id != null) reminders.done(id, alertAt)
                    SNOOZE -> if (id != null) reminders.snooze(id, alertAt)
                    else -> reminders.refreshSchedule()
                }
            } catch (error: Exception) {
                Log.e("VoiceDayReminders", "Could not process reminder action", error)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        internal const val ALARM = "dev.voiceday.reminders.DELIVER"
        private const val DONE = "dev.voiceday.reminders.DONE"
        private const val SNOOZE = "dev.voiceday.reminders.SNOOZE"
        private const val ALERT_AT = "alert_at"

        fun doneAction(context: Context, item: ReminderItem) = action(context, item, DONE)

        fun snoozeAction(context: Context, item: ReminderItem) = action(context, item, SNOOZE)

        private fun action(context: Context, item: ReminderItem, action: String): PendingIntent {
            val intent = Intent(context, ReminderReceiver::class.java)
                .setAction(action)
                .setData(Uri.Builder().scheme("voiceday").authority("reminder").appendPath(item.id).build())
                .putExtra(ALERT_AT, item.alertAt)
            return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
