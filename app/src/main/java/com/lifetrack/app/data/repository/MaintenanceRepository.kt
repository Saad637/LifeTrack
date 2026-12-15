package com.lifetrack.app.data.repository

import androidx.room.withTransaction
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.DailyStatEntity
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.TaskMissEntity
import com.lifetrack.app.domain.Productivity
import com.lifetrack.app.domain.Schedule
import com.lifetrack.app.domain.TimeSource
import java.time.LocalDate

data class MaintenanceResult(val newHabitMisses: Int, val newTaskMisses: Int)

/**
 * Missed-item detection. A habit occurrence becomes MISSED only after its day has ended, only for
 * ACTIVE habits, only on scheduled days, and never before the habit's start date. Each run is
 * idempotent: records are inserted with IGNORE on the (habitId, date) primary key, so a status the
 * user recorded is never overwritten and no duplicates are possible.
 */
class MaintenanceRepository(
    private val db: AppDatabase,
    private val time: TimeSource
) {
    private val habitDao = db.habitDao()
    private val logDao = db.habitLogDao()
    private val taskDao = db.taskDao()
    private val missDao = db.taskMissDao()
    private val statDao = db.dailyStatDao()

    suspend fun run(today: LocalDate = time.today()): MaintenanceResult = db.withTransaction {
        // 1. If the clock or timezone moved backwards, drop misses that are no longer in the past.
        logDao.deleteMissesFrom(today)
        missDao.deleteFrom(today)
        val yesterday = today.minusDays(1)
        for (h in habitDao.getAll()) {
            val through = h.evaluatedThrough
            if (through != null && through.isAfter(yesterday)) habitDao.update(h.copy(evaluatedThrough = yesterday))
        }

        // 2. Habits.
        var habitMisses = 0
        for (h in habitDao.getAll()) habitMisses += detectHabitMissesInternal(h, today)

        // 3. Tasks: an incomplete task whose due date has passed is missed on its due date.
        val overdue = taskDao.getIncompleteDueBefore(today)
        val taskMisses = missDao.insertIgnore(overdue.map { TaskMissEntity(it.id, it.dueDate, time.currentMillis()) })
            .count { it != -1L }

        // 4. Refresh daily snapshots for the last week (self-healing if the user edits history).
        refreshDailyStats(today.minusDays(7), yesterday, today)

        MaintenanceResult(habitMisses, taskMisses)
    }

    suspend fun detectHabitMisses(habit: HabitEntity, today: LocalDate = time.today()): Int =
        db.withTransaction { detectHabitMissesInternal(habit, today) }

    private suspend fun detectHabitMissesInternal(habit: HabitEntity, today: LocalDate): Int {
        if (habit.state != HabitState.ACTIVE) return 0
        val yesterday = today.minusDays(1)
        val from = habit.evaluatedThrough?.plusDays(1)?.let { if (it.isBefore(habit.startDate)) habit.startDate else it }
            ?: habit.startDate
        if (from.isAfter(yesterday)) return 0
        val misses = ArrayList<HabitLogEntity>()
        var d = from
        while (!d.isAfter(yesterday)) {
            if (Schedule.isScheduled(habit, d)) misses += HabitLogEntity(habit.id, d, com.lifetrack.app.data.db.LogStatus.MISSED, auto = true, updatedAt = time.currentMillis())
            d = d.plusDays(1)
        }
        val inserted = if (misses.isEmpty()) 0 else logDao.insertIgnore(misses).count { it != -1L }
        habitDao.update(habit.copy(evaluatedThrough = yesterday))
        return inserted
    }

    private suspend fun refreshDailyStats(from: LocalDate, to: LocalDate, today: LocalDate) {
        if (from.isAfter(to)) return
        val habits = habitDao.getAll()
        val logs = logDao.getRange(from, to)
        val tasks = taskDao.getRange(from, to)
        val misses = missDao.getRange(from, to)
        val days = Productivity.daily(from, to, today, habits, logs, tasks, misses)
        statDao.upsert(days.map {
            DailyStatEntity(
                date = it.date,
                habitsCompleted = it.habitsCompleted,
                habitsMissed = it.habitsMissed,
                habitsSkipped = it.habitsSkipped,
                tasksCompleted = it.tasksCompleted,
                tasksMissed = it.tasksMissed,
                score = it.score ?: -1,
                updatedAt = time.currentMillis()
            )
        })
    }
}
