package dev.voiceday.capture

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePlanTest {
    private val now = ZonedDateTime.parse("2026-12-07T08:00:00+05:30[Asia/Kolkata]")

    @Test
    fun dateOnlyCancellationProducesOnlyAnEdit() {
        val result = decodeCapturePlan(plan(action("cancel_event").put("date", "2026-12-08")), now)
            as CaptureUnderstanding.Actions
        assertEquals(listOf(CaptureRequest.CalendarEdit(null, LocalDate.of(2026, 12, 8), null)), result.requests)
    }

    @Test
    fun movingToAnotherDateLeavesTheTimeUnchanged() {
        val result = decodeCapturePlan(
            plan(action("move_event").put("date", "2026-12-08").put("time", "10:00").put("new_date", "2026-12-07")),
            now,
        ) as CaptureUnderstanding.Actions
        assertEquals(
            CaptureRequest.CalendarEdit(null, LocalDate.of(2026, 12, 8), EventMove.At(null, LocalDate.of(2026, 12, 7)),
                LocalTime.of(10, 0)),
            result.requests.single(),
        )
    }

    @Test
    fun incompleteEditStopsTheWholeBatchWithoutCreatingAnEntry() {
        val result = decodeCapturePlan(plan(action("cancel_event"), action("meeting").put("title", "Design review")
            .put("date", "2026-12-08").put("time", "10:00")), now)
        assertTrue(result is CaptureUnderstanding.Message)
    }

    @Test
    fun clarificationCanOfferChoicesButCannotContainWrites() {
        val question = plan().put("question", "7 AM or 7 PM?")
            .put("choices", JSONArray(listOf("7 AM", "7 PM")))
        assertEquals(CaptureUnderstanding.Question("7 AM or 7 PM?", listOf("7 AM", "7 PM")),
            decodeCapturePlan(question, now))
        question.put("actions", JSONArray().put(action("alarm").put("time", "07:00")))
        assertTrue(decodeCapturePlan(question, now) is CaptureUnderstanding.Message)
    }

    @Test
    fun intervalReminderStaysLocalAndRespectsMidnight() {
        val result = decodeCapturePlan(plan(action("reminder").put("title", "Drink water")
            .put("delay_seconds", 1_800).put("repeat_minutes", 30).put("repeat_until", "2026-12-08")
            .put("link_to_calendar", true)), now) as CaptureUnderstanding.Actions
        assertEquals(
            CaptureRequest.Reminder(
                "Drink water", now.plusMinutes(30).toInstant().toEpochMilli(), repeatMinutes = 30,
                repeatUntil = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli(),
            ),
            result.requests.single(),
        )
    }

    private fun plan(vararg actions: JSONObject) = JSONObject().put("actions", JSONArray(actions.toList()))
        .put("question", JSONObject.NULL).put("choices", JSONArray()).put("message", JSONObject.NULL)

    private fun action(kind: String) = JSONObject().apply {
        put("action", kind)
        put("link_to_calendar", false)
        for (field in listOf(
            "title", "date", "time", "new_date", "new_time", "delay_seconds", "duration_seconds",
            "shift_minutes", "repeat_minutes", "repeat_until",
        )) put(field, JSONObject.NULL)
    }
}
