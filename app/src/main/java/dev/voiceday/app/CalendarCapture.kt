package dev.voiceday.app

import android.util.Log
import dev.voiceday.calendar.CalendarMeeting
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
    private val onCalendarChanged: () -> Unit,
) {
    suspend fun review(edits: List<CaptureRequest.CalendarEdit>): CalendarEditReview = review(edits, emptyMap())

    private suspend fun review(
        edits: List<CaptureRequest.CalendarEdit>,
        chosen: Map<Int, CalendarMeeting>,
    ): CalendarEditReview {
        val selection = calendars.readForEdits(
            days = edits.mapNotNull { it.onDay }.toSet(),
            searchUpcoming = edits.any { it.onDay == null },
        )
        val calendar = selection.selected
            ?: return blocked("Choose a writable Google calendar to edit events.", chooseCalendar = true)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val updates = mutableListOf<CalendarUpdate>()
        for ((index, edit) in edits.withIndex()) {
            val matches = selection.meetings.filter { event ->
                val start = Instant.ofEpochMilli(event.startsAt).atZone(zone)
                (edit.onDay != null || event.startsAt > now) &&
                    (edit.title == null || event.title.equals(edit.title, ignoreCase = true)) &&
                    (edit.onDay == null || edit.onDay == start.toLocalDate()) &&
                    (edit.atTime == null || edit.atTime == start.toLocalTime().withSecond(0).withNano(0))
            }
            if (matches.isEmpty()) return blocked("I couldn’t find a matching event on ${calendar.name}.")
            val selected = chosen[index]
            val event = if (selected != null) {
                matches.firstOrNull { it == selected }
                    ?: return blocked("That event changed. Check your calendar and try again.")
            } else {
                matches.singleOrNull() ?: return chooseEvent(edits, index, chosen, matches)
            }
            if (event.recurring || event.allDay) {
                return blocked("Open “${event.title}” in Google Calendar to edit its recurring or all-day entries.")
            }
            if (updates.any { it.meeting.id == event.id }) {
                return blocked("Give one change for “${event.title}” per capture.")
            }
            val newStart = when (val move = edit.moveTo) {
                null -> null
                is EventMove.Shift -> event.startsAt + move.millis
                is EventMove.At -> {
                    val original = Instant.ofEpochMilli(event.startsAt).atZone(zone)
                    val day = move.day ?: original.toLocalDate()
                    val time = move.time ?: original.toLocalTime()
                    ZonedDateTime.of(day, time, zone).toInstant().toEpochMilli()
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

    private fun chooseEvent(
        edits: List<CaptureRequest.CalendarEdit>,
        index: Int,
        chosen: Map<Int, CalendarMeeting>,
        matches: List<CalendarMeeting>,
    ): CalendarEditReview {
        if (matches.size > 6) return blocked("Several events match. Add the event name, date, or time.")
        return CalendarEditReview.ChooseEvent(
            if (edits[index].moveTo == null) "Which event should I cancel?" else "Which event should I move?",
            matches.map { event ->
                CalendarEditReview.ChooseEvent.Option("${event.title} · ${captureTime(event.startsAt)}") {
                    review(edits, chosen + (index to event))
                }
            },
        )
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
            calendars.applyUpdates(calendar, updates).also { onCalendarChanged() }.map { result ->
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
