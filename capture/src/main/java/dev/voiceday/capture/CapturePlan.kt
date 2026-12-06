package dev.voiceday.capture

import dev.voiceday.design.AlertIllustration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.json.JSONObject

// Validate OpenAI's structured proposal before it reaches any app action.
internal fun decodeCapturePlan(plan: JSONObject, now: ZonedDateTime): CaptureUnderstanding =
    runCatching {
        val actions = plan.getJSONArray("actions")
        val question = plan.textOrNull("question")
        val choices = plan.getJSONArray("choices")
        val message = plan.textOrNull("message")
        require(listOf(actions.length() > 0, question != null, message != null).count { it } == 1)
        require(actions.length() <= 6 && choices.length() <= 3)
        when {
            question != null -> CaptureUnderstanding.Question(
                question,
                List(choices.length()) { index ->
                    choices.getString(index).trim().also { require(it.isNotEmpty() && it.length <= 60) }
                }.distinct(),
            )
            message != null -> {
                require(choices.length() == 0)
                CaptureUnderstanding.Message(message)
            }
            else -> {
                require(choices.length() == 0)
                CaptureUnderstanding.Actions(List(actions.length()) { actions.getJSONObject(it).toRequest(now) })
            }
        }
    }.getOrElse { CaptureUnderstanding.Message("OpenAI didn’t provide a complete plan. Try again or add a detail.") }

private fun JSONObject.toRequest(now: ZonedDateTime): CaptureRequest = when (getString("action")) {
    "reminder" -> {
        val start = scheduledStart(now)
        val repeat = intOrNull("repeat_minutes")?.also { require(it > 0) }
        val end = textOrNull("repeat_until")?.let { LocalDate.parse(it).atStartOfDay(now.zone) }
        require(end == null || (repeat != null && end.isAfter(start)))
        CaptureRequest.Reminder(
            title(), start.toInstant().toEpochMilli(), repeat,
            calendarRequested = repeat == null && intOrNull("delay_seconds") == null && getBoolean("link_to_calendar"),
            repeatUntil = end?.toInstant()?.toEpochMilli(),
            visualCategory = visualCategory(),
        )
    }
    "meeting" -> {
        val start = scheduledStart(now).toInstant()
        val duration = intOrNull("duration_seconds") ?: 1_800
        require(duration > 0)
        CaptureRequest.Meeting(
            title(), start.toEpochMilli(), start.plusSeconds(duration.toLong()).toEpochMilli(), visualCategory(),
        )
    }
    "daily_reminder", "daily_meeting" -> {
        require(intOrNull("delay_seconds") == null)
        CaptureRequest.DailyCalendarEntry(
            title(), scheduledStart(now).toInstant().toEpochMilli(),
            reminder = getString("action") == "daily_reminder", visualCategory = visualCategory(),
        )
    }
    "timer" -> CaptureRequest.Timer(requireNotNull(intOrNull("duration_seconds")).also { require(it in 1..86_400) })
    "alarm" -> {
        require(textOrNull("date") == null && intOrNull("delay_seconds") == null)
        val time = LocalTime.parse(requireNotNull(textOrNull("time")))
        CaptureRequest.Alarm(time.hour, time.minute)
    }
    "cancel_event" -> calendarEdit(null)
    "move_event" -> {
        val day = textOrNull("new_date")?.let(LocalDate::parse)
        val time = textOrNull("new_time")?.let(LocalTime::parse)
        val shift = intOrNull("shift_minutes")
        val move = if (shift != null) {
            require(shift != 0 && day == null && time == null)
            EventMove.Shift(shift * 60_000L)
        } else {
            require(day != null || time != null)
            EventMove.At(time, day)
        }
        calendarEdit(move)
    }
    else -> error("Unknown action")
}

private fun JSONObject.calendarEdit(move: EventMove?): CaptureRequest.CalendarEdit {
    val title = textOrNull("title")
    val day = textOrNull("date")?.let(LocalDate::parse)
    val time = textOrNull("time")?.let(LocalTime::parse)
    require(title != null || day != null)
    return CaptureRequest.CalendarEdit(title, day, move, time)
}

private fun JSONObject.scheduledStart(now: ZonedDateTime): ZonedDateTime {
    val delay = intOrNull("delay_seconds")
    val date = textOrNull("date")
    val time = textOrNull("time")
    val start = if (delay != null) {
        require(delay > 0 && date == null && time == null)
        now.plusSeconds(delay.toLong())
    } else {
        ZonedDateTime.of(LocalDate.parse(requireNotNull(date)), LocalTime.parse(requireNotNull(time)), now.zone)
    }
    require(start.isAfter(now))
    return start
}

private fun JSONObject.visualCategory() = AlertIllustration.forKey(optString("visual_category")).key

private fun JSONObject.title() = requireNotNull(textOrNull("title")).also { require(it.length <= 250) }

private fun JSONObject.textOrNull(key: String): String? =
    get(key).takeUnless { it == JSONObject.NULL }?.let { value ->
        (value as String).trim().also { require(it.isNotEmpty() && it.length <= 400) }
    }

private fun JSONObject.intOrNull(key: String): Int? =
    get(key).takeUnless { it == JSONObject.NULL }?.let { value ->
        val number = value as Number
        number.toInt().also { require(it.toDouble() == number.toDouble()) }
    }
