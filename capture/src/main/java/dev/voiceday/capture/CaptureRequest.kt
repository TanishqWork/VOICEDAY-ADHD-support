package dev.voiceday.capture

import java.time.LocalDate
import java.time.LocalTime

sealed interface CaptureRequest {
    data class Reminder(
        val title: String,
        val dueAt: Long,
        val repeatMinutes: Int? = null,
        val calendarRequested: Boolean = false,
        val repeatUntil: Long? = null,
        val visualCategory: String = "general",
    ) : CaptureRequest

    data class Timer(val seconds: Int) : CaptureRequest
    data class Alarm(val hour: Int, val minute: Int) : CaptureRequest
    data class Meeting(
        val title: String,
        val startsAt: Long,
        val endsAt: Long,
        val visualCategory: String = "general",
    ) : CaptureRequest
    data class DailyCalendarEntry(
        val title: String,
        val startsAt: Long,
        val reminder: Boolean,
        val visualCategory: String = "general",
    ) : CaptureRequest
    data class CalendarEdit(
        val title: String?,
        val onDay: LocalDate?,
        val moveTo: EventMove?,
        val atTime: LocalTime? = null,
    ) : CaptureRequest
}

sealed interface EventMove {
    data class Shift(val millis: Long) : EventMove
    data class At(val time: LocalTime?, val day: LocalDate?) : EventMove
}

data class CaptureFeedback(val message: String, val saved: Boolean, val openCalendar: Boolean = false)
