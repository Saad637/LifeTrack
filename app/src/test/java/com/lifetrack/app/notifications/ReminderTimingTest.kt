package com.lifetrack.app.notifications

import com.lifetrack.app.d
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.domain.Schedule
import com.lifetrack.app.habit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime

class ReminderTimingTest {
    private val base = habit(start = d("2026-03-01")).copy(reminderEnabled = true, reminderMinutes = 7 * 60 + 30)

    @Test fun reminderLaterTodayFiresToday() {
        val now = LocalDateTime.of(2026, 3, 10, 6, 0)
        assertEquals(LocalDateTime.of(2026, 3, 10, 7, 30), ReminderScheduler.nextHabitReminder(base, now))
    }

    @Test fun reminderAlreadyPassedMovesToNextScheduledDay() {
        val now = LocalDateTime.of(2026, 3, 10, 8, 0)
        assertEquals(LocalDateTime.of(2026, 3, 11, 7, 30), ReminderScheduler.nextHabitReminder(base, now))
        val mondays = base.copy(frequency = Frequency.WEEKDAYS, daysOfWeekMask = Schedule.maskOf(listOf(DayOfWeek.MONDAY)))
        // 2026-03-10 is a Tuesday → next Monday 16th.
        assertEquals(LocalDateTime.of(2026, 3, 16, 7, 30), ReminderScheduler.nextHabitReminder(mondays, now))
    }

    @Test fun noReminderForPausedOrDisabled() {
        val now = LocalDateTime.of(2026, 3, 10, 6, 0)
        assertNull(ReminderScheduler.nextHabitReminder(base.copy(state = HabitState.PAUSED), now))
        assertNull(ReminderScheduler.nextHabitReminder(base.copy(reminderEnabled = false), now))
    }

    @Test fun taskReminderAndDeadline() {
        val now = LocalDateTime.of(2026, 3, 10, 12, 0)
        val t = TaskEntity(id = 1, title = "x", dueDate = d("2026-03-10"), dueMinutes = 17 * 60, reminderEnabled = true, reminderMinutes = 13 * 60)
        assertEquals(LocalDateTime.of(2026, 3, 10, 13, 0), ReminderScheduler.taskReminderTime(t, now))
        assertEquals(LocalDateTime.of(2026, 3, 10, 16, 0), ReminderScheduler.taskDeadlineAlertTime(t, 60, now))
        assertNull(ReminderScheduler.taskReminderTime(t.copy(completed = true), now))
        assertNull(ReminderScheduler.taskReminderTime(t.copy(reminderMinutes = 11 * 60), now)) // in the past
    }

    @Test fun dailyAlarmRollsToTomorrow() {
        assertEquals(LocalDateTime.of(2026, 3, 11, 8, 0), ReminderScheduler.nextDaily(8 * 60, LocalDateTime.of(2026, 3, 10, 8, 0)))
        assertEquals(LocalDateTime.of(2026, 3, 10, 22, 0), ReminderScheduler.nextDaily(22 * 60, LocalDateTime.of(2026, 3, 10, 8, 0)))
    }
}
