package com.lifetrack.app.data.repository

import kotlinx.coroutines.sync.withLock

import androidx.room.withTransaction
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.domain.Schedule
import com.lifetrack.app.domain.TimeSource
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Input from the add/edit habit form. */
data class HabitInput(
    val name: String,
    val description: String = "",
    val frequency: Frequency = Frequency.DAILY,
    val daysOfWeekMask: Int = HabitEntity.ALL_DAYS_MASK,
    val intervalDays: Int = 1,
    val reminderEnabled: Boolean = false,
    val reminderMinutes: Int? = null,
    val colorIndex: Int = 0,
    val alarm: Boolean = false,
    /** 1 = yes/no habit. More than 1 makes it measurable (e.g. 8 glasses of water). */
    val targetCount: Int = 1,
    val unit: String = ""
)

class ValidationException(message: String) : IllegalArgumentException(message)

class HabitRepository(
    private val db: AppDatabase,
    private val time: TimeSource,
    private val maintenance: MaintenanceRepository,
    private val reminders: ReminderSync
) {
    private val habitDao = db.habitDao()
    private val logDao = db.habitLogDao()
    private val countDao = db.habitCountDao()

    val habits: Flow<List<HabitEntity>> = habitDao.observeAll()
    val allLogs: Flow<List<HabitLogEntity>> = logDao.observeAll()
    /** Partial progress of measurable habits (e.g. 5 of 8 glasses). */
    val counts: Flow<List<com.lifetrack.app.data.db.HabitCountEntity>> = countDao.observeAll()

    fun habit(id: Long): Flow<HabitEntity?> = habitDao.observe(id)
    fun logsForHabit(id: Long): Flow<List<HabitLogEntity>> = logDao.observeForHabit(id)
    fun logsInRange(from: LocalDate, to: LocalDate): Flow<List<HabitLogEntity>> = logDao.observeRange(from, to)

    suspend fun get(id: Long) = habitDao.get(id)

    fun validate(input: HabitInput) {
        val name = input.name.trim()
        if (name.isEmpty()) throw ValidationException("Please enter a habit name")
        if (name.length > 80) throw ValidationException("Name must be 80 characters or fewer")
        if (input.description.length > 500) throw ValidationException("Description must be 500 characters or fewer")
        if (input.frequency == Frequency.WEEKDAYS && input.daysOfWeekMask and HabitEntity.ALL_DAYS_MASK == 0)
            throw ValidationException("Choose at least one day of the week")
        if (input.frequency == Frequency.INTERVAL && input.intervalDays !in 1..365)
            throw ValidationException("Repeat interval must be between 1 and 365 days")
        if (input.reminderEnabled && (input.reminderMinutes == null || input.reminderMinutes !in 0..1439))
            throw ValidationException("Choose a reminder time")
        if (input.targetCount !in 1..10_000) throw ValidationException("Daily target must be between 1 and 10,000")
        if (input.unit.trim().length > 20) throw ValidationException("Unit must be 20 characters or fewer")
    }

    suspend fun add(input: HabitInput): Long {
        validate(input)
        val today = time.today()
        val habit = HabitEntity(
            name = input.name.trim(),
            description = input.description.trim(),
            frequency = input.frequency,
            daysOfWeekMask = input.daysOfWeekMask and HabitEntity.ALL_DAYS_MASK,
            intervalDays = input.intervalDays,
            startDate = today,
            scheduleAnchor = today,
            reminderEnabled = input.reminderEnabled,
            reminderMinutes = input.reminderMinutes,
            alarm = input.alarm,
            colorIndex = input.colorIndex,
            evaluatedThrough = today.minusDays(1),
            createdAt = time.currentMillis(),
            targetCount = input.targetCount,
            unit = input.unit.trim(),
            position = (habitDao.getAll().maxOfOrNull { it.position } ?: -1) + 1
        )
        val id = habitDao.insert(habit)
        reminders.habitChanged(habit.copy(id = id))
        return id
    }

    suspend fun update(id: Long, input: HabitInput) {
        validate(input)
        val today = time.today()
        val old = habitDao.get(id) ?: throw ValidationException("Habit no longer exists")
        val scheduleChanged = old.frequency != input.frequency ||
            (input.frequency == Frequency.WEEKDAYS && old.daysOfWeekMask != input.daysOfWeekMask) ||
            (input.frequency == Frequency.INTERVAL && old.intervalDays != input.intervalDays)
        if (scheduleChanged) {
            // Record past misses under the old schedule before switching, so history stays accurate.
            maintenance.detectHabitMisses(old, today)
        }
        val current = habitDao.get(id) ?: return
        val updated = current.copy(
            name = input.name.trim(),
            description = input.description.trim(),
            frequency = input.frequency,
            daysOfWeekMask = input.daysOfWeekMask and HabitEntity.ALL_DAYS_MASK,
            intervalDays = input.intervalDays,
            scheduleAnchor = if (scheduleChanged) today else current.scheduleAnchor,
            reminderEnabled = input.reminderEnabled,
            reminderMinutes = input.reminderMinutes,
            alarm = input.alarm,
            colorIndex = input.colorIndex,
            targetCount = input.targetCount,
            unit = input.unit.trim()
        )
        habitDao.update(updated)
        reminders.habitChanged(updated)
    }

    /** Deletes the habit and only its own history (cascade on habit_logs.habitId). */
    suspend fun delete(id: Long) {
        habitDao.delete(id)
        reminders.habitRemoved(id)
    }

    suspend fun setState(id: Long, state: HabitState) {
        val today = time.today()
        val habit = habitDao.get(id) ?: return
        if (habit.state == state) return
        if (habit.state == HabitState.ACTIVE) {
            // Close out the active period before pausing/archiving.
            maintenance.detectHabitMisses(habit, today)
        }
        val fresh = habitDao.get(id) ?: return
        val yesterday = today.minusDays(1)
        val updated = if (state == HabitState.ACTIVE) {
            // Days spent paused/archived are never evaluated, so they can't become misses.
            val through = fresh.evaluatedThrough
            fresh.copy(state = state, evaluatedThrough = if (through == null || through.isBefore(yesterday)) yesterday else through)
        } else fresh.copy(state = state)
        habitDao.update(updated)
        reminders.habitChanged(updated)
    }

    /**
     * Sets the status of [habitId] on [date]. Null clears the record (only allowed for today, which
     * becomes pending again). Future dates are rejected.
     */
    suspend fun setStatus(habitId: Long, date: LocalDate, status: LogStatus?) {
        val today = time.today()
        if (date.isAfter(today)) throw ValidationException("You can't log a future date")
        val habit = habitDao.get(habitId) ?: return
        if (date.isBefore(habit.startDate)) throw ValidationException("This date is before the habit started")
        db.withTransaction {
            if (status == null) {
                if (date == today) logDao.delete(habitId, date)
                else if (Schedule.isScheduled(habit, date)) logDao.upsert(HabitLogEntity(habitId, date, LogStatus.MISSED, auto = false, updatedAt = time.currentMillis()))
                else logDao.delete(habitId, date)
            } else {
                logDao.upsert(HabitLogEntity(habitId, date, status, auto = false, updatedAt = time.currentMillis()))
            }
            // A measurable habit marked done (e.g. from a notification) is at its full target.
            if (habit.measurable && status == LogStatus.COMPLETED) countDao.upsert(com.lifetrack.app.data.db.HabitCountEntity(habitId, date, habit.targetCount))
            if (habit.measurable && status == null) countDao.delete(habitId, date)
        }
    }

    /**
     * Sets the progress of a measurable habit on [date]. Reaching the target completes it; going
     * back below the target undoes the completion. Progress never counts as done on its own.
     */
    suspend fun setCount(habitId: Long, date: LocalDate, count: Int) {
        val today = time.today()
        if (date.isAfter(today)) throw ValidationException("You can't log a future date")
        val habit = habitDao.get(habitId) ?: return
        if (date.isBefore(habit.startDate)) throw ValidationException("This date is before the habit started")
        val c = count.coerceIn(0, 100_000)
        db.withTransaction {
            if (c == 0) countDao.delete(habitId, date) else countDao.upsert(com.lifetrack.app.data.db.HabitCountEntity(habitId, date, c))
            val existing = logDao.get(habitId, date)
            if (c >= habit.targetCount) {
                if (existing?.status != LogStatus.COMPLETED) logDao.upsert(HabitLogEntity(habitId, date, LogStatus.COMPLETED, auto = false, updatedAt = time.currentMillis()))
            } else if (existing?.status == LogStatus.COMPLETED) {
                if (date == today) logDao.delete(habitId, date)
                else logDao.upsert(HabitLogEntity(habitId, date, LogStatus.MISSED, auto = false, updatedAt = time.currentMillis()))
            }
        }
    }

    /** Adds [delta] (usually +1) to today's progress of a measurable habit. */
    suspend fun addCount(habitId: Long, delta: Int = 1) = countLock.withLock {
        // Locked so quick repeated taps each count (two taps must not both read the same old value).
        val today = time.today()
        val current = countDao.get(habitId, today)?.count ?: 0
        setCount(habitId, today, (current + delta).coerceAtLeast(0))
    }

    private val countLock = kotlinx.coroutines.sync.Mutex()

    /** Moves a habit up (-1) or down (+1) in the list. */
    suspend fun move(habitId: Long, delta: Int) {
        val list = habitDao.getAll().filter { it.state != HabitState.ARCHIVED }.toMutableList()
        val i = list.indexOfFirst { it.id == habitId }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        val item = list.removeAt(i)
        list.add(j, item)
        db.withTransaction { list.forEachIndexed { pos, h -> if (h.position != pos) habitDao.update(h.copy(position = pos)) } }
    }

    /** Toggles today's completion for the quick checkbox. */
    suspend fun toggleToday(habitId: Long) {
        val today = time.today()
        val existing = logDao.get(habitId, today)
        setStatus(habitId, today, if (existing?.status == LogStatus.COMPLETED) null else LogStatus.COMPLETED)
    }
}
