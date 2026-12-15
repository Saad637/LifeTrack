package com.lifetrack.app.domain

import com.lifetrack.app.d
import com.lifetrack.app.data.db.LogStatus.COMPLETED
import com.lifetrack.app.data.db.LogStatus.MISSED
import com.lifetrack.app.data.db.LogStatus.SKIPPED
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskMissEntity
import com.lifetrack.app.habit
import com.lifetrack.app.log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Month

class ProductivityAndAnalyticsTest {

    private fun task(id: Long, due: String, done: String? = null) = TaskEntity(
        id = id, title = "T$id", dueDate = d(due), completed = done != null, completedDate = done?.let { d(it) }
    )

    @Test fun weekBoundariesAreMondayToSunday() {
        val r = PeriodRange.of(Period.WEEK, d("2026-12-11")) // Friday
        assertEquals(d("2026-12-07"), r.start)
        assertEquals(d("2026-12-13"), r.end)
        assertEquals(d("2026-11-30"), r.previous().start)
        // Week crossing a year boundary.
        val y = PeriodRange.of(Period.WEEK, d("2027-01-01"))
        assertEquals(d("2026-12-28"), y.start)
        assertEquals(d("2027-01-03"), y.end)
    }

    @Test fun monthAndYearBoundaries() {
        val feb = PeriodRange.of(Period.MONTH, d("2028-02-15"))
        assertEquals(d("2028-02-29"), feb.end) // leap year
        val prev = PeriodRange.of(Period.MONTH, d("2026-03-31")).previous()
        assertEquals(d("2026-02-01"), prev.start)
        assertEquals(d("2026-02-28"), prev.end)
        val y = PeriodRange.of(Period.YEAR, d("2026-06-01"))
        assertEquals(d("2026-01-01"), y.start)
        assertEquals(d("2026-12-31"), y.end)
    }

    @Test fun dailyStatsUseRecordsAndPendingOnlyToday() {
        val today = d("2026-03-10")
        val habits = listOf(habit(1, d("2026-03-01")), habit(2, d("2026-03-01")))
        val logs = listOf(
            log(d("2026-03-09"), COMPLETED, 1), log(d("2026-03-09"), MISSED, 2),
            log(today, COMPLETED, 1)
        )
        val tasks = listOf(task(1, "2026-03-10"), task(2, "2026-03-08", done = "2026-03-09"), task(3, "2026-03-20"))
        val misses = listOf(TaskMissEntity(2, d("2026-03-08")))
        val days = Productivity.daily(d("2026-03-08"), d("2026-03-11"), today, habits, logs, tasks, misses).associateBy { it.date }

        assertEquals(1, days[d("2026-03-08")]!!.tasksMissed)
        val y = days[d("2026-03-09")]!!
        assertEquals(1, y.habitsCompleted); assertEquals(1, y.habitsMissed); assertEquals(1, y.tasksCompleted)
        assertEquals(67, y.score)
        val t = days[today]!!
        assertEquals(1, t.habitsCompleted); assertEquals(1, t.habitsPending); assertEquals(1, t.tasksPending)
        assertEquals(33, t.score)
        // Future days never have misses or pending items.
        val f = days[d("2026-03-11")]!!
        assertEquals(0, f.total)
        assertNull(f.score)
    }

    @Test fun skippedNotCountedInScore() {
        val today = d("2026-03-10")
        val logs = listOf(log(d("2026-03-09"), COMPLETED, 1), log(d("2026-03-09"), SKIPPED, 2))
        val day = Productivity.daily(d("2026-03-09"), d("2026-03-09"), today, emptyList(), logs, emptyList(), emptyList()).single()
        assertEquals(100, day.score)
        assertEquals(1, day.habitsSkipped)
    }

    @Test fun weeklyAnalyticsComparesWithPreviousWeek() {
        val today = d("2026-03-15") // Sunday
        val h = habit(1, d("2026-03-01"))
        // Previous week (Mar 2-8): 2 done, 5 missed. This week (Mar 9-15): 6 done, 1 missed.
        val logs = (2..8).map { log(d("2026-03-%02d".format(it)), if (it <= 3) COMPLETED else MISSED) } +
            (9..15).map { log(d("2026-03-%02d".format(it)), if (it == 10) MISSED else COMPLETED) }
        val r = Analytics.compute(PeriodRange.of(Period.WEEK, today), today, listOf(h), logs, emptyList(), emptyList())
        assertEquals(6, r.habitsCompleted)
        assertEquals(1, r.habitsMissed)
        assertEquals(86, r.overallRate)
        assertEquals(29, r.previousRate)
        assertEquals(57, r.changeFromPrevious)
        assertEquals(7, r.days.size)
        assertEquals(1, r.habitConsistency.size)
        assertEquals(86, r.habitConsistency.first().rate)
    }

    @Test fun monthlyBestAndWorstDays() {
        val today = d("2026-03-31")
        val habits = listOf(habit(1, d("2026-03-01")), habit(2, d("2026-03-01")))
        val logs = listOf(
            log(d("2026-03-05"), COMPLETED, 1), log(d("2026-03-05"), COMPLETED, 2),
            log(d("2026-03-06"), MISSED, 1), log(d("2026-03-06"), MISSED, 2),
            log(d("2026-03-07"), COMPLETED, 1), log(d("2026-03-07"), MISSED, 2)
        )
        val r = Analytics.compute(PeriodRange.of(Period.MONTH, today), today, habits, logs, emptyList(), emptyList())
        assertEquals(31, r.days.size)
        assertEquals(d("2026-03-05"), r.bestDays.first().date)
        assertEquals(d("2026-03-06"), r.worstDays.first().date)
        assertEquals(4, r.trackedDays) // 3 past days + today (pending)
        assertEquals(1, r.perfectDays)
    }

    @Test fun yearlyMonthBucketsAndChange() {
        val today = d("2026-04-15")
        val h = habit(1, d("2026-01-01"))
        val logs = listOf(
            log(d("2026-01-10"), COMPLETED), log(d("2026-01-11"), MISSED),          // Jan 50%
            log(d("2026-02-10"), COMPLETED), log(d("2026-02-11"), COMPLETED),       // Feb 100%
            log(d("2026-03-10"), MISSED)                                            // Mar 0%
        )
        val tasks = listOf(task(1, "2026-03-01", done = "2026-03-01"), task(2, "2026-04-01", done = "2026-04-02"))
        val r = Analytics.compute(PeriodRange.of(Period.YEAR, today), today, listOf(h), logs, tasks, emptyList())
        assertEquals(12, r.months.size)
        val byMonth = r.months.associateBy { it.month.month }
        assertEquals(50, byMonth[Month.JANUARY]!!.rate)
        assertEquals(100, byMonth[Month.FEBRUARY]!!.rate)
        assertEquals(50, byMonth[Month.FEBRUARY]!!.changeFromPrevious)
        assertEquals(50, byMonth[Month.MARCH]!!.rate) // 1 task done, 1 habit missed
        assertEquals(-50, byMonth[Month.MARCH]!!.changeFromPrevious)
        assertNull(byMonth[Month.JUNE]!!.rate)
        assertEquals(2, r.tasksCompleted)
        assertEquals(60, r.habitRate) // 3 of 5
    }

    @Test fun trendDetection() {
        val today = d("2026-03-08")
        val h = habit(1, d("2026-03-01"))
        val logs = (2..8).map { log(d("2026-03-%02d".format(it)), if (it >= 6) COMPLETED else MISSED) }
        val r = Analytics.compute(PeriodRange.of(Period.WEEK, today), today, listOf(h), logs, emptyList(), emptyList())
        assertEquals(Trend.IMPROVING, r.trend)
        val logs2 = (2..8).map { log(d("2026-03-%02d".format(it)), if (it <= 4) COMPLETED else MISSED) }
        assertEquals(Trend.DECLINING, Analytics.compute(PeriodRange.of(Period.WEEK, today), today, listOf(h), logs2, emptyList(), emptyList()).trend)
        assertTrue(Analytics.compute(PeriodRange.of(Period.WEEK, today), today, listOf(h), emptyList(), emptyList(), emptyList()).trend == Trend.NOT_ENOUGH_DATA)
    }
}
