package dev.voiceday.app

import android.app.Activity
import android.app.Application
import dev.voiceday.capture.FloatingAlert
import dev.voiceday.capture.FloatingCaptureHost
import dev.voiceday.capture.FloatingMic
import dev.voiceday.reminders.ReminderItem
import dev.voiceday.reminders.ReminderPopupHost
import dev.voiceday.reminders.ReminderReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class VoiceDayApplication : Application(), FloatingCaptureHost, ReminderPopupHost {
    override val captureActivity: Class<out Activity> = CaptureActivity::class.java
    internal val calendarPopups by lazy { CalendarPopups(this) }

    override fun onCreate() {
        super.onCreate()
        if (FloatingMic.isOverlayProcess(this)) return
        // Remove credentials used by the earlier network integrations during upgrade.
        deleteSharedPreferences("openai")
        deleteSharedPreferences("voiceday_server")
        calendarPopups.refresh()
    }

    override suspend fun presentReminder(item: ReminderItem): Boolean = withContext(Dispatchers.IO) {
        val canSnooze = item.repeatUntil?.let { System.currentTimeMillis() + 600_000L < it } ?: true
        FloatingMic.presentAlert(
            this@VoiceDayApplication,
            FloatingAlert(
                reminderKey(item.id), item.title, "Now", item.visualCategory,
                primaryLabel = "Done",
                primaryAction = ReminderReceiver.doneAction(this@VoiceDayApplication, item),
                snoozeAction = if (canSnooze) ReminderReceiver.snoozeAction(this@VoiceDayApplication, item) else null,
            ),
        )
    }

    override suspend fun dismissReminder(id: String) = withContext(Dispatchers.IO) {
        FloatingMic.dismissAlert(this@VoiceDayApplication, reminderKey(id))
    }

    private fun reminderKey(id: String) = "reminder:$id"
}
