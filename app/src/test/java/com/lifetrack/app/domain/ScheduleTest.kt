package com.lifetrack.app.domain

import com.lifetrack.app.d
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.habit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class ScheduleTest {
    @Test fun dailyHabitIsScheduledEveryDayFromStart() {
        val h = habit(start = d("2026-03-10"))
        assertFalse(Schedule.isScheduled(h, d("2026-03-09")))
        assertTrue(Schedule.isScheduled(h, d("2026-03-10")))
        assertTrue(Schedule.isScheduled(h, d("2027-01-01")))
    }

    @Test fun weekdayHabitOnlyOnSelectedDays() {
        // Monday-only habit (2026-03-09 is a Monday).
        val h = habit(start = d("2026-03-01"), frequency = Frequency.WEEKDAYS, mask = Schedule.maskOf(listOf(DayOfWeek.MONDAY)))
        assertTrue(Schedule.isScheduled(h, d("2026-03-09")))
        assertFalse(Schedule.isScheduled(h, d("2026-03-10")))
        assertEquals(d("2026-03-16"), Schedule.nextScheduledDate(h, d("2026-03-10")))
    }

    @Test fun intervalHabitEveryThreeDaysFromAnchor() {
        val h = habit(start = d("2026-03-01"), frequency = Frequency.INTERVAL, interval = 3, anchor = d("2026-03-01"))
        assertTrue(Schedule.isScheduled(h, d("2026-03-01")))
        assertFalse(Schedule.isScheduled(h, d("2026-03-02")))
        assertFalse(Schedule.isScheduled(h, d("2026-03-03")))
        assertTrue(Schedule.isScheduled(h, d("2026-03-04")))
        assertTrue(Schedule.isScheduled(h, d("2026-03-31")))
    }

    @Test fun maskRoundTrip() {
        val days = listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY)
        assertEquals(days, Schedule.daysOf(Schedule.maskOf(days)))
    }

    @Test fun describe() {
        assertEquals("Weekdays", Schedule.describe(habit(frequency = Frequency.WEEKDAYS, mask = 0b0011111)))
        assertEquals("Every 3 days", Schedule.describe(habit(frequency = Frequency.INTERVAL, interval = 3)))
    }
}
