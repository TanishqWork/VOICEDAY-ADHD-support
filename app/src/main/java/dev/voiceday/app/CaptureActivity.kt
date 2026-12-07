package dev.voiceday.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.voiceday.calendar.GoogleCalendars
import dev.voiceday.capture.CaptureFeedback
import dev.voiceday.capture.CaptureRequest
import dev.voiceday.capture.CaptureSheet
import dev.voiceday.capture.OpenAiCapture
import dev.voiceday.capture.FloatingMic
import dev.voiceday.clock.openAlarm
import dev.voiceday.clock.openTimer
import dev.voiceday.design.VoiceDayTheme
import dev.voiceday.reminders.ReminderDelivery
import dev.voiceday.reminders.Reminders
import kotlinx.coroutines.CancellationException

class CaptureActivity : ComponentActivity() {
    private val reminders by lazy { Reminders.get(this) }
    private val calendars by lazy { GoogleCalendars(this) }
    private val calendarPopups get() = (application as VoiceDayApplication).calendarPopups
    private val calendarCapture by lazy { CalendarCapture(calendars, reminders, calendarPopups::refresh) }
    private var floatingMicScreen: AutoCloseable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        setContent {
            VoiceDayTheme {
                CaptureSheet(
                    autoListen = intent.getBooleanExtra(AUTO_LISTEN, true),
                    onClose = ::finish,
                    onCalendar = ::openCalendar,
                    save = ::save,
                    understand = understanding::understand,
                    reviewCalendarEdits = calendarCapture::review,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        floatingMicScreen = FloatingMic.bindCapture(this)
    }

    override fun onPause() {
        floatingMicScreen?.close()
        floatingMicScreen = null
        super.onPause()
    }

    private val understanding by lazy {
        OpenAiCapture(BuildConfig.VOICEDAY_RELAY_URL, BuildConfig.VOICEDAY_RELAY_TOKEN)
    }

    private suspend fun save(request: CaptureRequest): CaptureFeedback = when (request) {
        is CaptureRequest.Reminder -> saveReminder(request)
        is CaptureRequest.Meeting -> saveMeeting(request)
        is CaptureRequest.DailyCalendarEntry -> saveDailyEntry(request)
        is CaptureRequest.CalendarEdit -> CaptureFeedback("Review the Calendar change before applying it.", false)
        is CaptureRequest.Timer -> clockFeedback(openTimer(this, request.seconds))
        is CaptureRequest.Alarm -> clockFeedback(openAlarm(this, request.hour, request.minute))
    }

    private suspend fun saveMeeting(meeting: CaptureRequest.Meeting): CaptureFeedback {
        if (meeting.startsAt <= System.currentTimeMillis()) {
            return CaptureFeedback("Choose a future time for this meeting.", false)
        }
        val event = writeToCalendar {
            calendars.addMeeting(meeting.title, meeting.startsAt, meeting.endsAt, meeting.visualCategory)
        } ?: return CaptureFeedback("Choose a writable Google calendar to save this meeting.", false, openCalendar = true)
        return CaptureFeedback(
            "${meeting.title}\nAdded to ${event.calendar.name} for ${captureTime(meeting.startsAt)}." +
                calendarCapture.alertSummary(event.alertMinutes, event.id, meeting.title, meeting.startsAt),
            true,
        )
    }

    private suspend fun saveDailyEntry(entry: CaptureRequest.DailyCalendarEntry): CaptureFeedback {
        if (entry.startsAt <= System.currentTimeMillis()) {
            return CaptureFeedback("Choose a future start time for this daily entry.", false)
        }
        val event = writeToCalendar { calendars.addDailyEntry(entry.title, entry.startsAt, entry.reminder, entry.visualCategory) }
            ?: return CaptureFeedback("Choose a writable Google calendar for the daily entry.", false, openCalendar = true)
        return CaptureFeedback(
            "${entry.title}\nRepeats daily in ${event.calendar.name}, starting ${captureTime(entry.startsAt)}." +
                calendarCapture.alertSummary(event.alertMinutes, event.id, entry.title, entry.startsAt),
            true,
        )
    }

    private suspend fun saveReminder(reminder: CaptureRequest.Reminder): CaptureFeedback {
        if (reminder.dueAt <= System.currentTimeMillis()) return CaptureFeedback("Choose a new time for this reminder.", false)
        val delivery = reminders.add(
            reminder.title, reminder.dueAt, reminder.repeatMinutes, reminder.calendarRequested, reminder.repeatUntil,
            reminder.visualCategory,
        )
        val calendar = if (reminder.calendarRequested && reminder.repeatMinutes == null) {
            writeToCalendar { calendars.addDatedReminder(reminder.title, reminder.dueAt) }
        } else {
            null
        }
        val needsCalendar = reminder.calendarRequested && reminder.repeatMinutes == null && calendar == null
        val message = buildString {
            append(reminder.title)
            append("\nReminder saved for ")
            append(captureTime(reminder.dueAt))
            reminder.repeatMinutes?.let {
                append("\nRepeats every ")
                append(it)
                append(" minutes on this phone")
                append(if (reminder.repeatUntil == null) "." else " until midnight.")
            }
            if (calendar != null) append("\nAdded to ${calendar.name}.")
            if (needsCalendar) append("\nThis reminder is saved on your phone. Choose a calendar for future captures.")
            when (delivery) {
                ReminderDelivery.NotificationsDisabled -> append("\nEnable notifications in Settings to receive alerts.")
                ReminderDelivery.Approximate -> append("\nApproximate timing. Enable Precise reminders in Settings for closer timing.")
                ReminderDelivery.Precise -> Unit
            }
        }
        return CaptureFeedback(message, true, openCalendar = needsCalendar)
    }

    private suspend fun <T> writeToCalendar(action: suspend () -> T?): T? =
        try {
            action().also { calendarPopups.refresh() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("VoiceDayCalendar", "Android Calendar couldn’t save the entry.", error)
            null
        }

    private fun openCalendar() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(MainActivity.OPEN_CALENDAR)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    private fun clockFeedback(opened: Boolean): CaptureFeedback =
        if (opened) CaptureFeedback("Opened Android Clock.", true)
        else CaptureFeedback("Install or enable a Clock app to handle this request.", false)

    companion object {
        const val AUTO_LISTEN = "dev.voiceday.app.AUTO_LISTEN"
    }
}
