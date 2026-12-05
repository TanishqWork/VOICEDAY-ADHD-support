package dev.voiceday.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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

    internal companion object {
        const val ALARM = "dev.voiceday.reminders.DELIVER"
        const val DONE = "dev.voiceday.reminders.DONE"
        const val SNOOZE = "dev.voiceday.reminders.SNOOZE"
        const val ALERT_AT = "alert_at"
    }
}
