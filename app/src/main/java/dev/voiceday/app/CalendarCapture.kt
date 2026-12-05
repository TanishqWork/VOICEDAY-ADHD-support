package dev.voiceday.app

import android.util.Log
import dev.voiceday.calendar.CalendarUpdate
import dev.voiceday.calendar.GoogleCalendar
import dev.voiceday.calendar.GoogleCalendars
import dev.voiceday.capture.CalendarEditReview
import dev.voiceday.capture.CaptureFeedback
import dev.voiceday.capture.CaptureRequest
import dev.voiceday.capture.EventMove
import dev.voiceday.reminders.Reminders
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException

internal class CalendarCapture(
    private val calendars: GoogleCalendars,
    private val reminders: Reminders,
) {
    suspend fun review(edits: List<CaptureRequest.CalendarEdit>): CalendarEditReview {
        val selection = calendars.readForEdits()
        val calendar = selection.selected
            ?: return blocked("Choose a writable Google calendar to edit events.", chooseCalendar = true)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val updates = mutableListOf<CalendarUpdate>()
        for (edit in edits) {
            val bareTitle = if (edit.title.startsWith("my ", ignoreCase = true)) edit.title.drop(3) else edit.title
            val matches = selection.meetings.filter { event ->
                event.startsAt > now &&
                    (event.title.equals(edit.title, ignoreCase = true) || event.title.equals(bareTitle, ignoreCase = true)) &&
                    (edit.onDay == null || edit.onDay == Instant.ofEpochMilli(event.startsAt).atZone(zone).toLocalDate())
            }
            if (matches.isEmpty()) return blocked("I couldn’t find an upcoming “${edit.title}” on ${calendar.name}.")
            if (matches.any { it.recurring || it.allDay }) {
                return blocked("Open “${edit.title}” in Google Calendar to edit its recurring or all-day entries.")
            }
            val event = matches.singleOrNull() ?: return blocked(
                "Several events match “${edit.title}.” Include the event’s current day or date.",
            )
            if (updates.any { it.meeting.id == event.id }) {
                return blocked("Give one change for “${event.title}” per capture.")
            }
            val newStart = when (val move = edit.moveTo) {
                null -> null
                is EventMove.Shift -> event.startsAt + move.millis
                is EventMove.At -> {
                    val day = move.day ?: Instant.ofEpochMilli(event.startsAt).atZone(zone).toLocalDate()
                    ZonedDateTime.of(day, move.time, zone).toInstant().toEpochMilli()
                }
            }
            if (newStart != null && newStart <= now) {
                return blocked("Choose a future time for “${event.title}.”")
            }
            updates.add(CalendarUpdate(event, newStart))
        }
        val summaries = updates.map { update ->
            val event = update.meeting
            val start = update.newStart
            if (start == null) "Cancel ${event.title}\n${captureTime(event.startsAt)}"
            else "Move ${event.title}\n${captureTime(event.startsAt)} → ${captureTime(start)}"
        }
        return CalendarEditReview.Ready(summaries) { apply(calendar, updates) }
    }

    fun alertSummary(offsets: List<Int>, eventId: Long, title: String, start: Long): String = when {
        offsets.isEmpty() -> if (reminders.announceLateEvent(eventId, title, captureTime(start))) {
            "\nDaybreak heads-up posted now."
        } else "\nEnable notifications for a Daybreak heads-up."
        offsets == listOf(0) -> "\nCalendar alert at the start."
        else -> "\nCalendar alerts ${offsets.joinToString(" and ")} min before."
    }

    private suspend fun apply(calendar: GoogleCalendar, updates: List<CalendarUpdate>): List<CaptureFeedback> =
        try {
            calendars.applyUpdates(calendar, updates).map { result ->
                val update = result.update
                val event = update.meeting
                val start = update.newStart
                val message = if (start == null) "${event.title}\nCanceled in ${calendar.name}."
                else "${event.title}\nMoved to ${captureTime(start)}." +
                    (result.alertMinutes?.let { alertSummary(it, event.id, event.title, start) } ?: "")
                CaptureFeedback(message, saved = true)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("VoiceDayCalendar", "Could not apply the reviewed Calendar changes.", error)
            listOf(CaptureFeedback("Calendar couldn’t apply the changes. Check the events and try again.", false))
        }

    private fun blocked(message: String, chooseCalendar: Boolean = false) =
        CalendarEditReview.Blocked(CaptureFeedback(message, false, openCalendar = chooseCalendar))
}

internal fun captureTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a"))
