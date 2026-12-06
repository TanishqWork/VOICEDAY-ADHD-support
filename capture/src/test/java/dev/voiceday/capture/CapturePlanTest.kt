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
            .put("link_to_calendar", true).put("visual_category", "water")), now) as CaptureUnderstanding.Actions
        assertEquals(
            CaptureRequest.Reminder(
                "Drink water", now.plusMinutes(30).toInstant().toEpochMilli(), repeatMinutes = 30,
                repeatUntil = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli(),
                visualCategory = "water",
            ),
            result.requests.single(),
        )
    }

    @Test
    fun shoppingArtAndUnknownArtKeepTheSameMeetingSchedule() {
        val proposal = action("meeting").put("title", "Buy a birthday gift")
            .put("date", "2026-12-08").put("time", "14:00")
        val saved = (decodeCapturePlan(plan(proposal.put("visual_category", "shopping")), now)
            as CaptureUnderstanding.Actions).requests.single() as CaptureRequest.Meeting
        val fallback = (decodeCapturePlan(plan(proposal.put("visual_category", "unknown")), now)
            as CaptureUnderstanding.Actions).requests.single() as CaptureRequest.Meeting
        assertEquals("shopping", saved.visualCategory)
        assertEquals(saved.copy(visualCategory = "general"), fallback)
    }

    @Test
    fun doctorVisitAndMedicineUseSeparateArtworkAndSchedules() {
        val result = decodeCapturePlan(
            plan(
                action("meeting").put("title", "Doctor visit").put("date", "2026-12-08")
                    .put("time", "16:00").put("visual_category", "doctor_visit"),
                action("reminder").put("title", "Take medicine").put("delay_seconds", 600)
                    .put("visual_category", "medicine"),
            ),
            now,
        ) as CaptureUnderstanding.Actions
        val visit = now.plusDays(1).withHour(16).toInstant()
        assertEquals(
            listOf(
                CaptureRequest.Meeting("Doctor visit", visit.toEpochMilli(), visit.plusSeconds(1800).toEpochMilli(),
                    visualCategory = "doctor_visit"),
                CaptureRequest.Reminder("Take medicine", now.plusMinutes(10).toInstant().toEpochMilli(),
                    visualCategory = "medicine"),
            ),
            result.requests,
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
