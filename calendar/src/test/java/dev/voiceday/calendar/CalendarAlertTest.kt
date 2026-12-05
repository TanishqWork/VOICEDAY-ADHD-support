package dev.voiceday.calendar

import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarAlertTest {
    @Test
    fun onlyFutureAdvanceAlertsAreSaved() {
        val start = 3_600_000L
        assertEquals(listOf(30, 10), futureAdvanceAlerts(start, 0))
        assertEquals(listOf(10), futureAdvanceAlerts(start, start - 30 * 60_000L))
        assertEquals(emptyList<Int>(), futureAdvanceAlerts(start, start - 10 * 60_000L))
    }
}
