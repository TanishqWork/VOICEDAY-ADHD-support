package dev.voiceday.capture

import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureParserTest {
    private val now = ZonedDateTime.parse("2026-12-05T10:00:00+05:30[Asia/Kolkata]")
    private val parser = CaptureParser(now)

    @Test
    fun delayedReminderStaysOnThePhone() {
        val reminder = parse("Remind me in two minutes to drink water") as CaptureRequest.Reminder
        assertEquals("drink water", reminder.title)
        assertEquals(now.plusMinutes(2).toInstant().toEpochMilli(), reminder.dueAt)
        assertFalse(reminder.calendarRequested)
    }

    @Test
    fun spokenCountdownReminderKeepsTheDurationAndTask() {
        val phrases = listOf(
            "Keep a reminder of 10 minutes, I want to go for bathing",
            "Keep a reminder of ten minutes. I want to go for bathing.",
        )
        for (phrase in phrases) {
            val reminder = parse(phrase) as CaptureRequest.Reminder
            assertEquals("go for bathing", reminder.title)
            assertEquals(now.plusMinutes(10).toInstant().toEpochMilli(), reminder.dueAt)
            assertFalse(reminder.calendarRequested)
        }
    }

    @Test
    fun compoundRequestsKeepEachActionAndItsFollowUp() {
        val requests = parser.parseBatch(
            "Schedule design review tomorrow at 10 AM and remind me to send the slides at one",
        )
        assertEquals(2, requests.size)
        assertTrue((requests[0] as ParsedRequest.Ready).request is CaptureRequest.Meeting)
        assertEquals(listOf("1 AM", "1 PM"), (requests[1] as ParsedRequest.Question).choices.map { it.label })
    }

    @Test
    fun specificTimeIsMarkedForCalendar() {
        val reminder = parse("Remind me about the dentist at 4 PM") as CaptureRequest.Reminder
        assertEquals("the dentist", reminder.title)
        assertEquals(now.withHour(16).toInstant().toEpochMilli(), reminder.dueAt)
        assertTrue(reminder.calendarRequested)
    }

    @Test
    fun explicitDateIsKeptInTheReminder() {
        val reminder = parse("Remind me about the dentist on 2026-12-10 at 4 PM") as CaptureRequest.Reminder
        assertEquals("the dentist", reminder.title)
        assertEquals(now.plusDays(5).withHour(16).toInstant().toEpochMilli(), reminder.dueAt)
        assertTrue(reminder.calendarRequested)
    }

    @Test
    fun spokenMeridiemAndMeetingRouteToTheCalendar() {
        val event = parse("schedule design review tomorrow at ten a m") as CaptureRequest.Meeting
        assertEquals("design review", event.title)
        assertEquals(now.plusDays(1).toInstant().toEpochMilli(), event.startsAt)
        assertEquals(30 * 60_000L, event.endsAt - event.startsAt)
    }

    @Test
    fun recurringHabitHasAnIntervalAndCalendarDestination() {
        val reminder = parse("Drink water every 30 minutes") as CaptureRequest.Reminder
        assertEquals(30, reminder.repeatMinutes)
        assertEquals(now.plusMinutes(30).toInstant().toEpochMilli(), reminder.dueAt)
        assertTrue(reminder.calendarRequested)
    }

    @Test
    fun ordinaryCountdownWordingRoutesToClock() {
        assertEquals(CaptureRequest.Timer(600), parse("Give me ten minutes"))
        assertEquals(CaptureRequest.Timer(600), parse("Start a 10-minute timer"))
        assertEquals(CaptureRequest.Alarm(7, 0), parse("Set an alarm for 7 AM"))
    }

    @Test
    fun ambiguousTimeOffersTappableChoices() {
        val question = parser.parse("Remind me to send the form at one") as ParsedRequest.Question
        assertEquals(listOf("1 AM", "1 PM"), question.choices.map { it.label })
    }

    @Test
    fun spokenClockTimeOffersChoicesEvenWithAClosingPhrase() {
        val phrases = listOf(
            "I have to go to the gym at seven o’clock",
            "I have to go to the gym at 7 o'clock and I had it...",
            "I have to go to the gym at seven o clock, and add it.",
        )
        for (phrase in phrases) {
            val question = parser.parse(phrase) as ParsedRequest.Question
            assertEquals("7 AM or 7 PM?", question.prompt)
            assertEquals(listOf("7 AM", "7 PM"), question.choices.map { it.label })
            val evening = question.choices[1].request as CaptureRequest.Reminder
            assertEquals("I have to go to the gym", evening.title)
            assertEquals(now.withHour(19).toInstant().toEpochMilli(), evening.dueAt)
        }
    }

    @Test
    fun spokenClockTimeCanIncludeAnExplicitMeridiem() {
        val meeting = parse("Schedule design review tomorrow at seven o'clock PM and save it, please.") as CaptureRequest.Meeting
        assertEquals("design review", meeting.title)
        assertEquals(now.plusDays(1).withHour(19).toInstant().toEpochMilli(), meeting.startsAt)
        assertEquals(CaptureRequest.Alarm(7, 0), parse("Set an alarm for seven o’clock AM"))
    }

    @Test
    fun todayOnlyRepeatsWorkInEitherOrderAndStopAtMidnight() {
        val phrases = listOf(
            "Today, remind me every 30 minutes to drink water",
            "Remind me to drink water every 30 minutes today",
            "Remind me every thirty minutes to drink water for today",
            "Today. Remind me every 30 minutes to drink water",
            "Remind me every 30 minutes today to drink water",
        )
        for (phrase in phrases) {
            val reminder = parse(phrase) as CaptureRequest.Reminder
            assertEquals("drink water", reminder.title)
            assertEquals(30, reminder.repeatMinutes)
            assertEquals(now.plusMinutes(30).toInstant().toEpochMilli(), reminder.dueAt)
            assertEquals(now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli(), reminder.repeatUntil)
        }
        val beforeMidnight = CaptureParser(now.withHour(23).withMinute(30))
        assertTrue(beforeMidnight.parse(phrases.first()) is ParsedRequest.Message)
    }

    @Test
    fun dailyGymWordingSchedulesTomorrowAtSevenAm() {
        for (phrase in listOf(
            "From tomorrow every day morning 7 o'clock give me a reminder to go to the gym",
            "Remind me to go to the gym every morning at 7 starting tomorrow",
            "Starting tomorrow, remind me to go to the gym every day at seven in the morning",
        )) {
            val entry = parse(phrase) as CaptureRequest.DailyCalendarEntry
            assertTrue(entry.reminder)
            assertEquals("go to the gym", entry.title)
            assertEquals(now.plusDays(1).withHour(7).toInstant().toEpochMilli(), entry.startsAt)
        }
        assertTrue(parse("Schedule daily standup tomorrow at 10 AM") is CaptureRequest.Meeting)
    }

    @Test
    fun relativeCalendarEventAndMultipleEditsKeepTheirTargets() {
        val meeting = parse("Schedule gym in 30 minutes") as CaptureRequest.Meeting
        assertEquals(now.plusMinutes(30).toInstant().toEpochMilli(), meeting.startsAt)
        val calendarEntry = parse("Add the gym to Calendar for 30 minutes from now") as CaptureRequest.Meeting
        assertEquals("the gym", calendarEntry.title)
        assertEquals(meeting.startsAt, calendarEntry.startsAt)
        val changes = parser.parseBatch("Push my design review back an hour and move dentist tomorrow to Monday at 4 PM")
        val shift = (changes.first() as ParsedRequest.Ready).request as CaptureRequest.CalendarEdit
        val move = (changes.last() as ParsedRequest.Ready).request as CaptureRequest.CalendarEdit
        assertEquals(EventMove.Shift(3_600_000), shift.moveTo)
        assertEquals("dentist", move.title)
        assertEquals(now.plusDays(1).toLocalDate(), move.onDay)
        assertEquals(EventMove.At(java.time.LocalTime.of(16, 0), now.plusDays(2).toLocalDate()), move.moveTo)
    }

    private fun parse(text: String): CaptureRequest = (parser.parse(text) as ParsedRequest.Ready).request
}
