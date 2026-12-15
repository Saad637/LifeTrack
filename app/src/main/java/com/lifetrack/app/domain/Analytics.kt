package com.lifetrack.app.domain

import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskMissEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

enum class Period { WEEK, MONTH, YEAR }

/** Calendar period with inclusive boundaries. Weeks start on [firstDay] (Monday unless changed in Settings). */
data class PeriodRange(val period: Period, val start: LocalDate, val end: LocalDate, val firstDay: DayOfWeek = DayOfWeek.MONDAY) {

    fun previous(): PeriodRange = of(period, start.minusDays(1), firstDay)
    fun next(): PeriodRange = of(period, end.plusDays(1), firstDay)
    val days: Long get() = java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1
    fun contains(date: LocalDate) = !date.isBefore(start) && !date.isAfter(end)

    companion object {
        fun of(period: Period, anchor: LocalDate, firstDay: DayOfWeek = DayOfWeek.MONDAY): PeriodRange = when (period) {
            Period.WEEK -> {
                val s = anchor.with(TemporalAdjusters.previousOrSame(firstDay))
                PeriodRange(period, s, s.plusDays(6), firstDay)
            }
            Period.MONTH -> {
                val ym = YearMonth.from(anchor)
                PeriodRange(period, ym.atDay(1), ym.atEndOfMonth(), firstDay)
            }
            Period.YEAR -> PeriodRange(
                period,
                LocalDate.of(anchor.year, 1, 1),
                LocalDate.of(anchor.year, 12, 31),
                firstDay
            )
        }
    }
}

data class HabitConsistency(
    val habitId: Long,
    val name: String,
    val colorIndex: Int,
    val completed: Int,
    val missed: Int,
    val skipped: Int,
    val rate: Int?
)

data class MonthBucket(
    val month: YearMonth,
    val habitsCompleted: Int,
    val habitsMissed: Int,
    val tasksCompleted: Int,
    val tasksMissed: Int,
    val rate: Int?,
    /** Change in percentage points versus the previous month that had data. */
    val changeFromPrevious: Int?
)

enum class Trend { IMPROVING, DECLINING, STABLE, NOT_ENOUGH_DATA }

data class AnalyticsResult(
    val range: PeriodRange,
    val days: List<DayStats>,
    val overallRate: Int?,
    val habitRate: Int?,
    val habitsCompleted: Int,
    val habitsMissed: Int,
    val habitsSkipped: Int,
    val tasksCompleted: Int,
    val tasksMissed: Int,
    val trackedDays: Int,
    val perfectDays: Int,
    val previousRate: Int?,
    val changeFromPrevious: Int?,
    val trend: Trend,
    val bestDays: List<DayStats>,
    val worstDays: List<DayStats>,
    val habitConsistency: List<HabitConsistency>,
    val months: List<MonthBucket>
)

object Analytics {

    /**
     * Computes analytics for [range]. The record lists must cover [range] and the previous period
     * (for comparison). Dates after [today] are reported with no data.
     */
    fun compute(
        range: PeriodRange,
        today: LocalDate,
        habits: List<HabitEntity>,
        logs: List<HabitLogEntity>,
        tasks: List<TaskEntity>,
        misses: List<TaskMissEntity>
    ): AnalyticsResult {
        val days = Productivity.daily(range.start, range.end, today, habits, logs, tasks, misses)
            .map { if (it.date.isAfter(today)) DayStats(it.date) else it }
        val prev = range.previous()
        val prevDays = Productivity.daily(prev.start, prev.end, today, habits, logs, tasks, misses)
            .filter { !it.date.isAfter(today) }

        val hc = days.sumOf { it.habitsCompleted }
        val hm = days.sumOf { it.habitsMissed }
        val hs = days.sumOf { it.habitsSkipped }
        val tc = days.sumOf { it.tasksCompleted }
        val tm = days.sumOf { it.tasksMissed }
        val pending = days.sumOf { it.habitsPending + it.tasksPending }

        val overall = rate(hc + tc, hm + tm + pending)
        val prevRate = rate(
            prevDays.sumOf { it.done },
            prevDays.sumOf { it.habitsMissed + it.tasksMissed + it.habitsPending + it.tasksPending }
        )
        val change = if (overall != null && prevRate != null) overall - prevRate else null

        // Today is still in progress, so it is excluded from best/worst rankings.
        val ranked = days.filter { it.hasData && it.date.isBefore(today) }
        val best = ranked.sortedWith(compareByDescending<DayStats> { it.score ?: 0 }.thenByDescending { it.done }).take(3)
        val worst = ranked.sortedWith(compareBy<DayStats> { it.score ?: 0 }.thenByDescending { it.habitsMissed + it.tasksMissed }).take(3)

        val rangeLogs = logs.filter { range.contains(it.date) && !it.date.isAfter(today) }
        val consistency = habits.mapNotNull { h ->
            val hl = rangeLogs.filter { it.habitId == h.id }
            if (hl.isEmpty()) return@mapNotNull null
            val c = hl.count { it.status == LogStatus.COMPLETED }
            val m = hl.count { it.status == LogStatus.MISSED }
            val s = hl.count { it.status == LogStatus.SKIPPED }
            HabitConsistency(h.id, h.name, h.colorIndex, c, m, s, HabitStats.rate(c, m))
        }.sortedByDescending { it.rate ?: -1 }

        val months = if (range.period == Period.YEAR) monthBuckets(days) else emptyList()

        return AnalyticsResult(
            range = range,
            days = days,
            overallRate = overall,
            habitRate = HabitStats.rate(hc, hm),
            habitsCompleted = hc,
            habitsMissed = hm,
            habitsSkipped = hs,
            tasksCompleted = tc,
            tasksMissed = tm,
            trackedDays = days.count { it.hasData },
            perfectDays = days.count { it.hasData && it.score == 100 && it.date.isBefore(today) },
            previousRate = prevRate,
            changeFromPrevious = change,
            trend = trend(days.filter { !it.date.isAfter(today) }, change),
            bestDays = best,
            worstDays = worst,
            habitConsistency = consistency,
            months = months
        )
    }

    private fun rate(done: Int, notDone: Int): Int? =
        if (done + notDone == 0) null else Math.round(done * 100f / (done + notDone))

    private fun monthBuckets(days: List<DayStats>): List<MonthBucket> {
        var lastRate: Int? = null
        return days.groupBy { YearMonth.from(it.date) }.toSortedMap().map { (ym, list) ->
            val hc = list.sumOf { it.habitsCompleted }
            val hm = list.sumOf { it.habitsMissed }
            val tc = list.sumOf { it.tasksCompleted }
            val tm = list.sumOf { it.tasksMissed }
            val pending = list.sumOf { it.habitsPending + it.tasksPending }
            val r = rate(hc + tc, hm + tm + pending)
            val change = if (r != null && lastRate != null) r - lastRate!! else null
            if (r != null) lastRate = r
            MonthBucket(ym, hc, hm, tc, tm, r, change)
        }
    }

    /**
     * Compares the average score of the first and second half of the tracked days in the period,
     * falling back to the change versus the previous period.
     */
    private fun trend(days: List<DayStats>, changeFromPrevious: Int?): Trend {
        val scored = days.mapNotNull { it.score }
        val delta: Int? = if (scored.size >= 4) {
            val half = scored.size / 2
            val first = scored.take(half).average()
            val second = scored.drop(scored.size - half).average()
            Math.round(second - first).toInt()
        } else changeFromPrevious
        return when {
            delta == null -> Trend.NOT_ENOUGH_DATA
            delta >= 5 -> Trend.IMPROVING
            delta <= -5 -> Trend.DECLINING
            else -> Trend.STABLE
        }
    }
}
