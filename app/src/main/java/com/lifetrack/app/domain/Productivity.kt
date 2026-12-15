package com.lifetrack.app.domain

import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskMissEntity
import java.time.LocalDate

/** Productivity numbers for a single date, computed from saved records. */
data class DayStats(
    val date: LocalDate,
    val habitsCompleted: Int = 0,
    val habitsMissed: Int = 0,
    val habitsSkipped: Int = 0,
    val habitsPending: Int = 0,
    val tasksCompleted: Int = 0,
    val tasksMissed: Int = 0,
    val tasksPending: Int = 0
) {
    val done get() = habitsCompleted + tasksCompleted
    val total get() = done + habitsMissed + tasksMissed + habitsPending + tasksPending
    val hasData get() = total > 0

    /** 0..100, or null when nothing was due. Skipped items are excluded from the total. */
    val score: Int? get() = if (total == 0) null else Math.round(done * 100f / total)
}

object Productivity {

    /**
     * Stats for every date in [from]..[to].
     *
     * - Habits: completed/skipped/missed come from logs. For [today] only, active habits scheduled
     *   today without a log count as pending. Future dates never contain misses.
     * - Tasks: completed on the date they were completed; missed on the date recorded in task_misses;
     *   pending only for incomplete tasks due [today].
     */
    fun daily(
        from: LocalDate,
        to: LocalDate,
        today: LocalDate,
        habits: List<HabitEntity>,
        logs: List<HabitLogEntity>,
        tasks: List<TaskEntity>,
        misses: List<TaskMissEntity>
    ): List<DayStats> {
        val logsByDate = logs.groupBy { it.date }
        val doneByDate = tasks.filter { it.completed && it.completedDate != null }.groupBy { it.completedDate!! }
        val missByDate = misses.groupBy { it.date }
        val result = ArrayList<DayStats>()
        var d = from
        while (!d.isAfter(to)) {
            val dayLogs = logsByDate[d].orEmpty()
            var pendingHabits = 0
            var pendingTasks = 0
            if (d == today) {
                val logged = dayLogs.map { it.habitId }.toSet()
                pendingHabits = habits.count { HabitStats.isDueOn(it, d) && it.id !in logged }
                pendingTasks = tasks.count { !it.completed && it.dueDate == d }
            }
            val future = d.isAfter(today)
            result += DayStats(
                date = d,
                habitsCompleted = dayLogs.count { it.status == LogStatus.COMPLETED },
                habitsMissed = if (future) 0 else dayLogs.count { it.status == LogStatus.MISSED },
                habitsSkipped = dayLogs.count { it.status == LogStatus.SKIPPED },
                habitsPending = pendingHabits,
                tasksCompleted = doneByDate[d]?.size ?: 0,
                tasksMissed = if (future) 0 else missByDate[d]?.size ?: 0,
                tasksPending = pendingTasks
            )
            d = d.plusDays(1)
        }
        return result
    }
}
