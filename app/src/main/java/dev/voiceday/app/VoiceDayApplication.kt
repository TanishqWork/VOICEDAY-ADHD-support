package dev.voiceday.app

import android.app.Activity
import android.app.Application
import dev.voiceday.capture.FloatingAlert
import dev.voiceday.capture.FloatingCaptureHost
import dev.voiceday.capture.FloatingMic
import dev.voiceday.reminders.ReminderItem
import dev.voiceday.reminders.ReminderPopupHost
import dev.voiceday.reminders.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VoiceDayApplication : Application(), FloatingCaptureHost, ReminderPopupHost {
    override val captureActivity: Class<out Activity> = CaptureActivity::class.java
    internal val calendarPopups by lazy { CalendarPopups(this) }
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        // Remove credentials used by the earlier network integrations during upgrade.
        deleteSharedPreferences("openai")
        deleteSharedPreferences("voiceday_server")
        calendarPopups.refresh()
    }

    override suspend fun presentReminder(item: ReminderItem): Boolean = withContext(Dispatchers.Main.immediate) {
        val canSnooze = item.repeatUntil?.let { System.currentTimeMillis() + 600_000L < it } ?: true
        FloatingMic.presentAlert(
            this@VoiceDayApplication,
            FloatingAlert(
                reminderKey(item.id), item.title, "Now", item.visualCategory,
                primaryLabel = "Done",
                onPrimary = { scope.launch { Reminders.get(this@VoiceDayApplication).done(item.id, item.alertAt) } },
                onSnooze = if (canSnooze) {
                    { scope.launch { Reminders.get(this@VoiceDayApplication).snooze(item.id, item.alertAt) } }
                } else null,
            ),
        )
    }

    override suspend fun dismissReminder(id: String) = withContext(Dispatchers.Main.immediate) {
        FloatingMic.dismissAlert(reminderKey(id))
    }

    private fun reminderKey(id: String) = "reminder:$id"
}
