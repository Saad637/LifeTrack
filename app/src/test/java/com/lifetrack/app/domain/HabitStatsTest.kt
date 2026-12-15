package com.lifetrack.app.domain

import com.lifetrack.app.d
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus.COMPLETED
import com.lifetrack.app.data.db.LogStatus.MISSED
import com.lifetrack.app.data.db.LogStatus.SKIPPED
import com.lifetrack.app.habit
import com.lifetrack.app.log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HabitStatsTest {
    @Test fun streakCountsConsecutiveCompletions() {
        val logs = listOf(
            log(d("2026-03-01"), COMPLETED), log(d("2026-03-02"), COMPLETED), log(d("2026-03-03"), MISSED),
            log(d("2026-03-04"), COMPLETED), log(d("2026-03-05"), COMPLETED), log(d("2026-03-06"), COMPLETED)
        )
        val s = HabitStats.streaks(logs.shuffled())
        assertEquals(3, s.current)
        assertEquals(3, s.longest)
    }

    @Test fun skippedDaysDoNotBreakStreak() {
        val logs = listOf(log(d("2026-03-01"), COMPLETED), log(d("2026-03-02"), SKIPPED), log(d("2026-03-03"), COMPLETED))
        assertEquals(2, HabitStats.streaks(logs).current)
    }

    @Test fun missResetsCurrentButKeepsLongest() {
        val logs = (1..5).map { log(d("2026-03-0$it"), COMPLETED) } + log(d("2026-03-06"), MISSED)
        val s = HabitStats.streaks(logs)
        assertEquals(0, s.current)
        assertEquals(5, s.longest)
    }

    @Test fun weeklyHabitStreakIgnoresUnscheduledDays() {
        // Mondays only: completed three Mondays in a row; the days between have no records.
        val logs = listOf(log(d("2026-03-02"), COMPLETED), log(d("2026-03-09"), COMPLETED), log(d("2026-03-16"), COMPLETED))
        assertEquals(3, HabitStats.streaks(logs).current)
    }

    @Test fun completionRateExcludesSkipped() {
        val logs = listOf(log(d("2026-03-01"), COMPLETED), log(d("2026-03-02"), SKIPPED), log(d("2026-03-03"), MISSED), log(d("2026-03-04"), COMPLETED), log(d("2026-03-05"), COMPLETED))
        val s = HabitStats.summary(logs)
        assertEquals(3, s.totalCompleted)
        assertEquals(1, s.totalMissed)
        assertEquals(1, s.totalSkipped)
        assertEquals(75, s.completionRate)
    }

    @Test fun emptyHistoryHasNoRate() {
        assertNull(HabitStats.summary(emptyList()).completionRate)
        assertEquals(0, HabitStats.summary(emptyList()).currentStreak)
    }

    @Test fun dayStatusRules() {
        val today = d("2026-03-10")
        val h = habit(start = d("2026-03-01"))
        assertEquals(DayStatus.PENDING, HabitStats.dayStatus(h, today, null, today))
        assertEquals(DayStatus.FUTURE, HabitStats.dayStatus(h, today.plusDays(1), null, today))
        assertEquals(DayStatus.COMPLETED, HabitStats.dayStatus(h, today, log(today, COMPLETED), today))
        // Paused habits are never pending/due.
        assertEquals(DayStatus.NOT_SCHEDULED, HabitStats.dayStatus(h.copy(state = HabitState.PAUSED), today, null, today))
    }
}
