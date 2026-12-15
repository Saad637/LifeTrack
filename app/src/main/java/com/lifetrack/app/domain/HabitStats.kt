package com.lifetrack.app.domain

import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus
import java.time.LocalDate

/** Status of a habit on a given date as shown to the user. */
enum class DayStatus { COMPLETED, SKIPPED, MISSED, PENDING, NOT_SCHEDULED, FUTURE }

data class StreakInfo(val current: Int, val longest: Int)

data class HabitSummary(
    val totalCompleted: Int,
    val totalMissed: Int,
    val totalSkipped: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    /** 0..100, null when nothing has been due yet. */
    val completionRate: Int?
)

object HabitStats {

    /**
     * Streaks count consecutive scheduled occurrences that were completed. Days the habit is not
     * scheduled, skipped days, paused periods and today's pending occurrence do not break a streak;
     * only a recorded miss does. Because misses are only recorded for scheduled days of active habits,
     * this automatically respects the habit's frequency.
     */
    fun streaks(logs: List<HabitLogEntity>): StreakInfo {
        var run = 0
        var longest = 0
        for (log in logs.sortedBy { it.date }) {
            when (log.status) {
                LogStatus.COMPLETED -> {
                    run++
                    if (run > longest) longest = run
                }
                LogStatus.MISSED -> run = 0
                LogStatus.SKIPPED -> Unit
            }
        }
        return StreakInfo(current = run, longest = longest)
    }

    fun summary(logs: List<HabitLogEntity>): HabitSummary {
        val completed = logs.count { it.status == LogStatus.COMPLETED }
        val missed = logs.count { it.status == LogStatus.MISSED }
        val skipped = logs.count { it.status == LogStatus.SKIPPED }
        val s = streaks(logs)
        return HabitSummary(
            totalCompleted = completed,
            totalMissed = missed,
            totalSkipped = skipped,
            currentStreak = s.current,
            longestStreak = s.longest,
            completionRate = rate(completed, missed)
        )
    }

    fun rate(done: Int, missed: Int): Int? =
        if (done + missed == 0) null else Math.round(done * 100f / (done + missed))

    /** True if the habit is due today and should appear in today's list. */
    fun isDueOn(habit: HabitEntity, date: LocalDate): Boolean =
        habit.state == HabitState.ACTIVE && Schedule.isScheduled(habit, date)

    fun dayStatus(habit: HabitEntity, date: LocalDate, log: HabitLogEntity?, today: LocalDate): DayStatus {
        if (log != null) return when (log.status) {
            LogStatus.COMPLETED -> DayStatus.COMPLETED
            LogStatus.SKIPPED -> DayStatus.SKIPPED
            LogStatus.MISSED -> DayStatus.MISSED
        }
        return when {
            date.isAfter(today) -> if (isDueOn(habit, date)) DayStatus.FUTURE else DayStatus.NOT_SCHEDULED
            date == today -> if (isDueOn(habit, date)) DayStatus.PENDING else DayStatus.NOT_SCHEDULED
            else -> DayStatus.NOT_SCHEDULED
        }
    }
}
