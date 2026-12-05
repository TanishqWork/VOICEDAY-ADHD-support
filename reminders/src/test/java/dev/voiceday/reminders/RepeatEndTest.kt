package dev.voiceday.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepeatEndTest {
    @Test
    fun theNextOccurrenceNeverCrossesTheCutoff() {
        val rule = ReminderRule("water", "Drink water", 1_800_000, 30, false, repeatUntil = 5_400_000)
        assertEquals(3_600_000L, Reminders.nextRepeatAfter(rule, 1_800_000))
        assertNull(Reminders.nextRepeatAfter(rule, 3_600_000))
        assertNull(Reminders.nextRepeatAfter(rule, 7_200_000))
        assertEquals(5_400_000L, Reminders.nextRepeatAfter(rule.copy(repeatUntil = null), 3_600_000))
    }
}
