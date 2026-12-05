package dev.voiceday.capture

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

sealed interface CaptureRequest {
    data class Reminder(
        val title: String,
        val dueAt: Long,
        val repeatMinutes: Int? = null,
        val calendarRequested: Boolean = false,
        val repeatUntil: Long? = null,
    ) : CaptureRequest

    data class Timer(val seconds: Int) : CaptureRequest
    data class Alarm(val hour: Int, val minute: Int) : CaptureRequest
    data class Meeting(val title: String, val startsAt: Long, val endsAt: Long) : CaptureRequest
    data class DailyCalendarEntry(val title: String, val startsAt: Long, val reminder: Boolean) : CaptureRequest
    data class CalendarEdit(val title: String, val onDay: LocalDate?, val moveTo: EventMove?) : CaptureRequest
}

sealed interface EventMove {
    data class Shift(val millis: Long) : EventMove
    data class At(val time: LocalTime, val day: LocalDate?) : EventMove
}

data class CaptureFeedback(val message: String, val saved: Boolean, val openCalendar: Boolean = false)

internal sealed interface ParsedRequest {
    data class Ready(val request: CaptureRequest) : ParsedRequest
    data class Question(val prompt: String, val choices: List<Choice>) : ParsedRequest
    data class Message(val text: String) : ParsedRequest
}

internal data class Choice(val label: String, val request: CaptureRequest)

internal class CaptureParser(private val now: ZonedDateTime) {
    fun parseBatch(input: String): List<ParsedRequest> {
        val parts = REQUEST_SEPARATOR.split(input, limit = 7)
        if (parts.size > 6) return listOf(ParsedRequest.Message("Save these requests in smaller groups."))
        return parts.map(::parse)
    }

    fun parse(input: String): ParsedRequest {
        val text = MERIDIEM_SPACING.replace(input.trim().trimEnd('.', '!', '?'), "$1m")
        if (text.isBlank()) return ParsedRequest.Message("Enter a request to get started.")
        TIMER.matchEntire(text)?.let { match ->
            val seconds = seconds(match.groupValues[1], match.groupValues[2])
            return ready(seconds?.takeIf { it <= 86_400 }?.let { CaptureRequest.Timer(it) })
        }
        ALARM.matchEntire(text)?.let { match ->
            return atTime(match.groupValues[1], match.groupValues[2], match.groupValues[3]) { time ->
                CaptureRequest.Alarm(time.hour, time.minute)
            }
        }
        if (TIMER_ONLY.matches(text)) {
            return ParsedRequest.Question("How long should the timer run?", listOf(2, 5, 10).map { minutes ->
                Choice("$minutes min", CaptureRequest.Timer(minutes * 60))
            })
        }
        if (ALARM_ONLY.matches(text)) {
            return ParsedRequest.Message("What time should the alarm go off? Try “set an alarm for 7 AM.”")
        }
        if (EVENT_CHANGE.containsMatchIn(text)) {
            return calendarEdit(text)
        }
        dailyEntry(text)?.let { return it }
        SCHEDULE.find(text)?.let { match ->
            return timedEvent(text.substring(match.range.last + 1).trim())
        }

        repeatReminder(text)?.let { return it }
        COUNTDOWN_REMINDER.matchEntire(text)?.let { match ->
            return delay(match.groupValues[3], match.groupValues[1], match.groupValues[2])
        }
        val reminder = PREFIX.replaceFirst(text, "").trim()
        LEADING_DELAY.matchEntire(reminder)?.let { match ->
            return delay(match.groupValues[3], match.groupValues[1], match.groupValues[2])
        }
        DELAY.matchEntire(reminder)?.let { match ->
            return delay(match.groupValues[1], match.groupValues[2], match.groupValues[3])
        }
        AT_TIME.matchEntire(reminder)?.let { match ->
            val title = match.groupValues[1].trim()
            val day = match.groupValues[2].lowercase(Locale.ROOT).removePrefix("on ")
            return atTime(match.groupValues[3], match.groupValues[4], match.groupValues[5]) { time ->
                scheduledReminder(title, day, time)
            }
        }
        if (TIMING_WORD.containsMatchIn(reminder)) {
            return ParsedRequest.Message("Try a time like Friday at 4 PM, in 5 minutes, or every 30 minutes.")
        }
        if (reminder.isBlank() || reminder.equals("remind me", ignoreCase = true)) {
            return ParsedRequest.Message("What should I remind you about?")
        }

        return ParsedRequest.Question(
            "When should I remind you?",
            listOf(2, 5, 10).map { minutes ->
                Choice(
                    "In $minutes min",
                    CaptureRequest.Reminder(reminder, now.toInstant().plusSeconds(minutes * 60L).toEpochMilli()),
                )
            },
        )
    }

    private fun delay(title: String, number: String, unit: String): ParsedRequest =
        ready(seconds(number, unit)?.let {
            CaptureRequest.Reminder(title.trim(), now.toInstant().plusSeconds(it.toLong()).toEpochMilli())
        })

    private fun repeatReminder(text: String): ParsedRequest? {
        val todayOnly = TODAY_FIRST.containsMatchIn(text) || TODAY_LAST.containsMatchIn(text)
        val phrase = PREFIX.replaceFirst(TODAY_FIRST.replaceFirst(TODAY_LAST.replaceFirst(text, ""), ""), "").trim()
        val trailing = REPEAT.matchEntire(phrase)
        val leading = if (trailing == null) LEADING_REPEAT.matchEntire(phrase) else null
        val (title, number, unit) = when {
            trailing != null -> trailing.destructured.let { (title, number, unit) -> Triple(title, number, unit) }
            leading != null -> leading.destructured.let { (number, unit, _, title) -> Triple(title, number, unit) }
            else -> return null
        }
        val interval = seconds(number, unit) ?: return ParsedRequest.Message("Choose a valid repeat interval.")
        val first = now.toInstant().plusSeconds(interval.toLong()).toEpochMilli()
        val until = if (todayOnly || leading?.groupValues?.get(3).orEmpty().isNotEmpty()) {
            now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
        } else null
        if (until != null && first >= until) {
            return ParsedRequest.Message("There’s no time left for that interval today. Choose a shorter interval.")
        }
        return ParsedRequest.Ready(
            CaptureRequest.Reminder(title.trim(), first, interval / 60, calendarRequested = true, repeatUntil = until),
        )
    }

    private fun dailyEntry(text: String): ParsedRequest? {
        val repeat = DAILY.find(text) ?: return null
        if (CLOCK_ALARM_PREFIX.containsMatchIn(text)) {
            return ParsedRequest.Message("Use Android Clock to set a repeating alarm.")
        }
        val tomorrow = TOMORROW_START.containsMatchIn(text)
        val shortened = TOMORROW_START.replaceFirst(text.replaceRange(repeat.range, " "), "").trim()
        val ending = DAILY_TIME_OF_DAY.find(shortened)
        val dayPart = repeat.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: ending?.groupValues?.get(1)
        val withoutRepeat = DAILY_TIME_OF_DAY.replaceFirst(shortened, "").trim()
        val scheduling = SCHEDULE.find(withoutRepeat)
        val reminder = scheduling == null
        val phrase = if (scheduling != null) withoutRepeat.substring(scheduling.range.last + 1).trim()
            else PREFIX.replaceFirst(withoutRepeat, "").trim()
        val trailing = AT_TIME.matchEntire(phrase)
        val leading = if (trailing == null) DAILY_LEADING_CLOCK.matchEntire(phrase) else null
        val title: String
        val hour: String
        val minutes: String
        val explicitMeridiem: String
        var firstDay = if (tomorrow) now.toLocalDate().plusDays(1) else null
        when {
            trailing != null -> {
                title = trailing.groupValues[1]
                val day = trailing.groupValues[2]
                if (day.isNotEmpty()) {
                    val date = calendarDay(day) ?: return ParsedRequest.Message("Choose a valid start date.")
                    if (firstDay != null && firstDay != date) return ParsedRequest.Message("Give one start date.")
                    firstDay = date
                }
                hour = trailing.groupValues[3]
                minutes = trailing.groupValues[4]
                explicitMeridiem = trailing.groupValues[5]
            }
            leading != null -> {
                title = leading.groupValues[4]
                hour = leading.groupValues[1]
                minutes = leading.groupValues[2]
                explicitMeridiem = leading.groupValues[3]
            }
            else -> return ParsedRequest.Message("Include a time. Try “Remind me to go to the gym every morning at 7.”")
        }
        val meridiem = explicitMeridiem.ifEmpty {
            when (dayPart?.lowercase(Locale.ROOT)) {
                "morning" -> "AM"
                "evening" -> "PM"
                else -> ""
            }
        }
        return atTime(hour, minutes, meridiem) { time ->
            val today = now.toLocalDate()
            val start = ZonedDateTime.of(today, time, now.zone)
            val day = firstDay ?: if (start.isAfter(now)) today else today.plusDays(1)
            val first = ZonedDateTime.of(day, time, now.zone)
            if (!first.isAfter(now)) null else CaptureRequest.DailyCalendarEntry(
                title.trim().replaceFirst(MEETING_PREFIX, ""), first.toInstant().toEpochMilli(), reminder,
            )
        }
    }

    private fun calendarEdit(text: String): ParsedRequest {
        CANCEL_EVENT.matchEntire(text)?.let { match ->
            return eventEdit(match.groupValues[1], null)
        }
        SHIFT_EVENT.matchEntire(text)?.let { match ->
            val seconds = seconds(match.groupValues[3], match.groupValues[4])
                ?: return ParsedRequest.Message("Choose a valid move interval.")
            val direction = when (match.groupValues[2].lowercase(Locale.ROOT)) {
                "earlier", "forward", "ahead" -> -1
                else -> 1
            }
            return eventEdit(match.groupValues[1], EventMove.Shift(direction * seconds * 1_000L))
        }
        MOVE_EVENT.matchEntire(text)?.let { match ->
            val day = match.groupValues[2].takeIf { it.isNotEmpty() }
            val date = day?.let(::calendarDay)
            if (day != null && date == null) return ParsedRequest.Message("Choose a valid day for the new time.")
            val title = editTitle(match.groupValues[1])
                ?: return ParsedRequest.Message("Choose a valid day for the existing event.")
            return atTime(match.groupValues[3], match.groupValues[4], match.groupValues[5]) { time ->
                CaptureRequest.CalendarEdit(title.first, title.second, EventMove.At(time, date))
            }
        }
        return ParsedRequest.Message("Try “Move design review to tomorrow at 4 PM” or “Cancel design review.”")
    }

    private fun eventEdit(description: String, move: EventMove?): ParsedRequest {
        val title = editTitle(description) ?: return ParsedRequest.Message("Choose a valid day for the existing event.")
        return ParsedRequest.Ready(CaptureRequest.CalendarEdit(title.first, title.second, move))
    }

    private fun editTitle(description: String): Pair<String, LocalDate?>? {
        val dated = EDIT_DAY.matchEntire(description) ?: return description.trim() to null
        val day = calendarDay(dated.groupValues[2]) ?: return null
        return dated.groupValues[1].trim() to day
    }

    private fun calendarDay(text: String): LocalDate? {
        val day = text.lowercase(Locale.ROOT).removePrefix("on ")
        return when (day) {
            "today" -> now.toLocalDate()
            "tomorrow" -> now.toLocalDate().plusDays(1)
            else -> if (ISO_DATE.matches(day)) runCatching { LocalDate.parse(day) }.getOrNull()
            else DayOfWeek.entries.firstOrNull { it.name.equals(day, ignoreCase = true) }
                ?.let { now.toLocalDate().with(TemporalAdjusters.nextOrSame(it)) }
        }
    }

    private fun timedEvent(text: String): ParsedRequest {
        (DELAY.matchEntire(text) ?: FUTURE_EVENT.matchEntire(text))?.let { match ->
            val seconds = seconds(match.groupValues[2], match.groupValues[3])
                ?: return ParsedRequest.Message("Choose a valid delay for the meeting.")
            val start = now.toInstant().plusSeconds(seconds.toLong()).toEpochMilli()
            return ParsedRequest.Ready(
                CaptureRequest.Meeting(match.groupValues[1].trim().replaceFirst(MEETING_PREFIX, ""), start, start + 30 * 60_000L),
            )
        }
        val match = AT_TIME.matchEntire(text)
            ?: return ParsedRequest.Message("Include the meeting time. Try “Schedule design review tomorrow at 10 AM.”")
        val title = match.groupValues[1].trim().replaceFirst(MEETING_PREFIX, "")
        val day = match.groupValues[2].lowercase(Locale.ROOT).removePrefix("on ")
        return atTime(match.groupValues[3], match.groupValues[4], match.groupValues[5]) { time ->
            scheduledReminder(title, day, time)?.let {
                CaptureRequest.Meeting(title, it.dueAt, it.dueAt + 30 * 60_000L)
            }
        }
    }

    private fun atTime(
        hourText: String,
        minuteText: String,
        meridiem: String,
        request: (LocalTime) -> CaptureRequest?,
    ): ParsedRequest {
        val hour = quantity(hourText) ?: return ParsedRequest.Message("Choose a valid time.")
        val minute = minuteText.toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59 || (meridiem.isNotEmpty() && hour !in 1..12)) {
            return ParsedRequest.Message("Choose a valid time.")
        }
        if (meridiem.isEmpty() && hour in 1..12) {
            val displayTime = if (minute == 0) "$hour" else "%d:%02d".format(Locale.ROOT, hour, minute)
            val options = listOf("AM", "PM").mapNotNull { label ->
                request(LocalTime.of(hour % 12 + if (label == "PM") 12 else 0, minute))
                    ?.let { Choice("$displayTime $label", it) }
            }
            return when (options.size) {
                0 -> ParsedRequest.Message("Choose a future time.")
                1 -> ParsedRequest.Question("Use " + options.first().label + "?", options)
                else -> ParsedRequest.Question("$displayTime AM or $displayTime PM?", options)
            }
        }
        val clockHour = when (meridiem.lowercase(Locale.ROOT).replace(".", "")) {
            "am" -> hour % 12
            "pm" -> hour % 12 + 12
            else -> hour
        }
        return request(LocalTime.of(clockHour, minute))?.let { ParsedRequest.Ready(it) }
            ?: ParsedRequest.Message("That time has passed. Choose a future time.")
    }

    private fun scheduledReminder(title: String, day: String, time: LocalTime): CaptureRequest.Reminder? {
        val weekday = DayOfWeek.entries.firstOrNull { it.name.equals(day, ignoreCase = true) }
        val date = when {
            day == "tomorrow" -> now.toLocalDate().plusDays(1)
            weekday != null -> now.toLocalDate().with(TemporalAdjusters.nextOrSame(weekday))
            ISO_DATE.matches(day) -> runCatching { LocalDate.parse(day) }.getOrNull() ?: return null
            else -> now.toLocalDate()
        }

        val target = ZonedDateTime.of(date, time, now.zone)
        val future = when {
            target.isAfter(now) -> target
            weekday != null -> target.plusWeeks(1)
            day.isEmpty() -> target.plusDays(1)
            else -> return null
        }
        return CaptureRequest.Reminder(title, future.toInstant().toEpochMilli(), calendarRequested = true)
    }

    private fun ready(request: CaptureRequest?): ParsedRequest =
        request?.let { ParsedRequest.Ready(it) } ?: ParsedRequest.Message("Choose a valid duration.")

    private fun seconds(number: String, unit: String): Int? {
        val amount = quantity(number)?.takeIf { it > 0 } ?: return null
        val multiplier = when (unit.lowercase(Locale.ROOT).first()) {
            'h' -> 3_600L
            'm' -> 60L
            else -> 1L
        }
        return (amount * multiplier).takeIf { it <= Int.MAX_VALUE }?.toInt()
    }

    private fun quantity(number: String): Int? =
        number.toIntOrNull() ?: NUMBERS[number.lowercase(Locale.ROOT)]

    companion object {
        private val NUMBERS = mapOf(
            "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
            "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11,
            "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty-five" to 45,
            "sixty" to 60, "a" to 1, "an" to 1,
        )
        private const val NUMBER = """(\d+|[a-z]+(?:-[a-z]+)?)"""
        private const val UNIT = """(seconds?|minutes?|hours?)"""
        private const val TIME =
            """(\d{1,2}|[a-z]+)(?::(\d{2}))?(?:\s+o\s*['’]?\s*clock)?\s*(a\.?m\.?|p\.?m\.?)?"""
        // Whisper can hear "and add it" as "and I had it".
        private const val TIME_END =
            """(?:\s*[,.;]?\s+(?:and\s+(?:add it|save it|i had it)(?:,?\s+please)?|please))?"""
        private const val DATE = """\d{4}-\d{2}-\d{2}"""
        private const val DAY = """(today|tomorrow|(?:on\s+)?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|$DATE))"""
        private val ISO_DATE = Regex(DATE)
        private val PREFIX = Regex("""^(?:remind me|give me a reminder)\b(?:\s+(?:to|about|of))?\s*""", RegexOption.IGNORE_CASE)
        private val DELAY = Regex("""^(.+?)\s+(?:in|after)\s+$NUMBER\s+$UNIT$""", RegexOption.IGNORE_CASE)
        private val FUTURE_EVENT = Regex(
            """^(.+?)\s+(?:(?:to|in)\s+(?:my\s+)?calendar\s+)?(?:for\s+)?$NUMBER\s+$UNIT\s+from\s+now$""",
            RegexOption.IGNORE_CASE,
        )
        private val LEADING_DELAY =
            Regex("""^(?:in|after)\s+$NUMBER\s+$UNIT\s+(?:(?:to|about|of)\s+)?(.+)$""", RegexOption.IGNORE_CASE)
        private val COUNTDOWN_REMINDER = Regex(
            """^(?:keep|set|add|make)\s+(?:me\s+)?a\s+reminder\s+(?:of|for|in|after)\s+$NUMBER[- ]$UNIT(?:\s*[,.!?]\s*|\s+)(?:(?:to|for|i want to)\s+)?(.+)$""",
            RegexOption.IGNORE_CASE,
        )
        private val REPEAT = Regex("""^(.+?)\s+every\s+$NUMBER\s+(minutes?|hours?)$""", RegexOption.IGNORE_CASE)
        private val LEADING_REPEAT =
            Regex("""^every\s+$NUMBER\s+(minutes?|hours?)(?:\s+(today|for today))?\s+(?:(?:to|about|for)\s+)?(.+)$""", RegexOption.IGNORE_CASE)
        private val TODAY_FIRST = Regex("""^today(?:[,.;?!]\s*|\s+)""", RegexOption.IGNORE_CASE)
        private val TODAY_LAST = Regex("""\s+(?:for\s+)?today$""", RegexOption.IGNORE_CASE)
        private val DAILY = Regex(
            """\b(?:every\s+day(?:\s+(?:in the\s+)?(morning|evening))?|every\s+(morning|evening)|daily(?:\s+(morning|evening))?(?=\s+at\b|$))\b(?!['’])""",
            RegexOption.IGNORE_CASE,
        )
        private val TOMORROW_START =
            Regex("""(?:^|\b(?:from|starting|beginning)\s+)tomorrow\b(?!['’])\s*,?""", RegexOption.IGNORE_CASE)
        private val DAILY_TIME_OF_DAY =
            Regex("""\s+in\s+the\s+(morning|evening)$TIME_END$""", RegexOption.IGNORE_CASE)
        private val DAILY_LEADING_CLOCK = Regex(
            """^(?:at\s+)?$TIME\s*,?\s+(?:remind me|give me a reminder)\s+(?:(?:to|about|of)\s+)?(.+)$""",
            RegexOption.IGNORE_CASE,
        )
        private val AT_TIME = Regex("""^(.+?)\s+(?:$DAY\s+)?at\s+$TIME$TIME_END$""", RegexOption.IGNORE_CASE)
        private val TIMER =
            Regex("""^(?:give me|(?:start|set)(?: a| an| the)?(?: timer(?: for)?)?)\s+$NUMBER[- ]$UNIT(?:\s+timer)?$""", RegexOption.IGNORE_CASE)
        private val ALARM =
            Regex("""^set(?: a| an| the)? alarm(?: for| at)?\s+$TIME$TIME_END$""", RegexOption.IGNORE_CASE)
        private val TIMER_ONLY = Regex("""^(?:start|set)(?: a| the)? timer$""", RegexOption.IGNORE_CASE)
        private val ALARM_ONLY = Regex("""^set(?: a| an| the)? alarm$""", RegexOption.IGNORE_CASE)
        private val CLOCK_ALARM_PREFIX = Regex("""^set(?: a| an| the)? alarm\b""", RegexOption.IGNORE_CASE)
        private val MERIDIEM_SPACING = Regex("""\b([ap])\s+m\b""", RegexOption.IGNORE_CASE)
        private val SCHEDULE = Regex("""^(?:schedule|add|book)\s+""", RegexOption.IGNORE_CASE)
        private val MEETING_PREFIX = Regex("""^(?:a meeting (?:called|with)|an event called)\s+""", RegexOption.IGNORE_CASE)
        private val EVENT_CHANGE = Regex("""^(?:move|reschedule|push|cancel)\s""", RegexOption.IGNORE_CASE)
        private val CANCEL_EVENT = Regex("""^cancel\s+(.+)$""", RegexOption.IGNORE_CASE)
        private val SHIFT_EVENT = Regex(
            """^(?:move|push|reschedule)\s+(.+?)\s+(back|later|earlier|forward|ahead)(?:\s+by)?\s+$NUMBER\s+$UNIT$""",
            RegexOption.IGNORE_CASE,
        )
        private val MOVE_EVENT = Regex(
            """^(?:move|reschedule)\s+(.+?)\s+to\s+(?:$DAY\s+)?(?:at\s+)?$TIME$TIME_END$""",
            RegexOption.IGNORE_CASE,
        )
        private val EDIT_DAY = Regex("""^(.+?)\s+$DAY$""", RegexOption.IGNORE_CASE)
        private val REQUEST_SEPARATOR = Regex(
            """[,.;]?\s+(?:and(?: then| also)?|then)\s+(?=remind me\b|give me\b|(?:set|start)\s+(?:an?\s+)?(?:alarm|timer|reminder)\b|(?:schedule|move|reschedule|push|cancel)\b)""",
            RegexOption.IGNORE_CASE,
        )
        private val TIMING_WORD = Regex("""\b(?:at|every|after|$DAY)\b""", RegexOption.IGNORE_CASE)
    }
}
