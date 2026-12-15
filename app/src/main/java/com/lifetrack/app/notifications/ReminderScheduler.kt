package com.lifetrack.app.notifications

import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.prefs.AppSettings
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.repository.ReminderSync
import com.lifetrack.app.domain.Schedule
import com.lifetrack.app.domain.TimeSource
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Decides which alarms should exist and keeps AlarmManager in step with the data and settings. */
class ReminderScheduler(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val time: TimeSource,
    private val alarms: AlarmScheduler
) : ReminderSync {

    companion object {
        const val ACTION_HABIT = "com.lifetrack.app.HABIT_REMINDER"
        const val ACTION_TASK = "com.lifetrack.app.TASK_REMINDER"
        const val ACTION_DEADLINE = "com.lifetrack.app.TASK_DEADLINE"
        const val ACTION_MORNING = "com.lifetrack.app.MORNING_PLAN"
        const val ACTION_PENDING = "com.lifetrack.app.PENDING_REMINDER"
        const val ACTION_SUMMARY = "com.lifetrack.app.DAILY_SUMMARY"
        const val ACTION_TEST = "com.lifetrack.app.TEST_REMINDER"
        const val ACTION_REST = "com.lifetrack.app.REST_OVER"
        const val ACTION_GYM_DAILY = "com.lifetrack.app.GYM_DAILY"
        const val ACTION_STUDY_DAILY = "com.lifetrack.app.STUDY_DAILY"
        const val ACTION_POMODORO = "com.lifetrack.app.POMODORO"
        const val ACTION_CLASS = "com.lifetrack.app.CLASS_SOON"
        const val ACTION_CLASS_END = "com.lifetrack.app.CLASS_END"
        const val EXTRA_SLOT_ID = "slot_id"

        const val EXTRA_HABIT_ID = "habit_id"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_EPOCH_DAY = "epoch_day"
        /** 1 when this alarm is a snoozed repeat (always rings as an alarm). */
        const val EXTRA_SNOOZED = "snoozed"
        /** 1 = alarm style test, 0 = notification test. */
        const val EXTRA_TEST_ALARM = "test_alarm"

        fun habitRequestCode(id: Long) = 10_000_000 + (id % 1_000_000).toInt()
        fun taskRequestCode(id: Long) = 20_000_000 + (id % 1_000_000).toInt()
        fun deadlineRequestCode(id: Long) = 30_000_000 + (id % 1_000_000).toInt()
        const val RC_MORNING = 1
        const val RC_PENDING = 2
        const val RC_SUMMARY = 3
        const val RC_TEST = 4
        const val RC_REST = 5
        const val RC_GYM_DAILY = 6
        const val RC_STUDY_DAILY = 7
        const val RC_POMODORO = 8
        fun classRequestCode(id: Long) = 60_000_000 + (id % 1_000_000).toInt()
        fun classEndRequestCode(id: Long) = 70_000_000 + (id % 1_000_000).toInt()

        /** Next time a weekly class starts (minus [leadMinutes]) strictly after [now]. */
        fun nextClassAlert(slot: com.lifetrack.app.data.db.ClassSlotEntity, leadMinutes: Int, now: LocalDateTime): LocalDateTime? {
            for (d in 0..7) {
                val date = now.toLocalDate().plusDays(d.toLong())
                if (date.dayOfWeek.value != slot.dayOfWeek) continue
                val t = at(date, slot.startMinutes).minusMinutes(leadMinutes.toLong())
                if (t.isAfter(now)) return t
            }
            return null
        }

        /** Next time a weekly class ends strictly after [now]. */
        fun nextClassEnd(slot: com.lifetrack.app.data.db.ClassSlotEntity, now: LocalDateTime): LocalDateTime? {
            for (d in 0..7) {
                val date = now.toLocalDate().plusDays(d.toLong())
                if (date.dayOfWeek.value != slot.dayOfWeek) continue
                val t = date.atStartOfDay().plusMinutes(slot.endMinutes.toLong())
                if (t.isAfter(now)) return t
            }
            return null
        }

        fun habitSnoozeCode(id: Long) = 40_000_000 + (id % 1_000_000).toInt()
        fun taskSnoozeCode(id: Long) = 50_000_000 + (id % 1_000_000).toInt()

        fun at(date: LocalDate, minutes: Int): LocalDateTime = date.atTime(LocalTime.of(minutes / 60, minutes % 60))

        /** Next time this habit's reminder should fire strictly after [now], or null if it shouldn't. */
        fun nextHabitReminder(habit: HabitEntity, now: LocalDateTime): LocalDateTime? {
            val minutes = habit.reminderMinutes ?: return null
            if (!habit.reminderEnabled || habit.state != HabitState.ACTIVE) return null
            var from = now.toLocalDate()
            repeat(3) {
                val date = Schedule.nextScheduledDate(habit, from) ?: return null
                val trigger = at(date, minutes)
                if (trigger.isAfter(now)) return trigger
                from = date.plusDays(1)
            }
            return null
        }

        fun taskReminderTime(task: TaskEntity, now: LocalDateTime): LocalDateTime? {
            val minutes = task.reminderMinutes ?: return null
            if (!task.reminderEnabled || task.completed) return null
            return at(task.dueDate.minusDays(task.reminderDaysBefore.coerceIn(0, 30).toLong()), minutes).takeIf { it.isAfter(now) }
        }

        fun taskDeadlineAlertTime(task: TaskEntity, leadMinutes: Int, now: LocalDateTime): LocalDateTime? {
            val due = task.dueMinutes ?: return null
            if (task.completed) return null
            return at(task.dueDate, due).minusMinutes(leadMinutes.toLong()).takeIf { it.isAfter(now) }
        }

        fun nextDaily(minutes: Int, now: LocalDateTime): LocalDateTime {
            val today = at(now.toLocalDate(), minutes)
            return if (today.isAfter(now)) today else at(now.toLocalDate().plusDays(1), minutes)
        }
    }

    private fun millis(dt: LocalDateTime) = dt.atZone(time.zone()).toInstant().toEpochMilli()

    override suspend fun habitChanged(habit: HabitEntity) = scheduleHabit(habit, settings.current())
    override suspend fun habitRemoved(habitId: Long) {
        alarms.cancel(ACTION_HABIT, habitRequestCode(habitId))
        alarms.cancel(ACTION_HABIT, habitSnoozeCode(habitId))
    }
    override suspend fun taskChanged(task: TaskEntity) = scheduleTask(task, settings.current())
    override suspend fun taskRemoved(taskId: Long) {
        alarms.cancel(ACTION_TASK, taskRequestCode(taskId))
        alarms.cancel(ACTION_DEADLINE, deadlineRequestCode(taskId))
        alarms.cancel(ACTION_TASK, taskSnoozeCode(taskId))
    }

    /** Rings again after [minutes]. Uses its own request code so the regular reminder is untouched. */
    fun snoozeHabit(habitId: Long, minutes: Int, now: LocalDateTime = time.now()) {
        val at = now.plusMinutes(minutes.toLong())
        alarms.set(
            ACTION_HABIT, habitSnoozeCode(habitId), millis(at),
            mapOf(EXTRA_HABIT_ID to habitId, EXTRA_EPOCH_DAY to at.toLocalDate().toEpochDay(), EXTRA_SNOOZED to 1L),
            alarmClock = true
        )
    }

    fun snoozeTask(taskId: Long, minutes: Int, now: LocalDateTime = time.now()) {
        alarms.set(ACTION_TASK, taskSnoozeCode(taskId), millis(now.plusMinutes(minutes.toLong())), mapOf(EXTRA_TASK_ID to taskId, EXTRA_SNOOZED to 1L), alarmClock = true)
    }

    fun cancelSnoozes(habitId: Long? = null, taskId: Long? = null) {
        habitId?.let { alarms.cancel(ACTION_HABIT, habitSnoozeCode(it)) }
        taskId?.let { alarms.cancel(ACTION_TASK, taskSnoozeCode(it)) }
    }

    /** A test reminder in [seconds], so the user can lock the phone / close the app and check it rings. */
    fun scheduleTest(seconds: Int, alarm: Boolean, now: LocalDateTime = time.now()) {
        alarms.set(ACTION_TEST, RC_TEST, millis(now.plusSeconds(seconds.toLong())), mapOf(EXTRA_TEST_ALARM to if (alarm) 1L else 0L), alarmClock = alarm)
    }


    fun scheduleHabit(habit: HabitEntity, s: AppSettings, now: LocalDateTime = time.now()) {
        val rc = habitRequestCode(habit.id)
        val next = if (s.notificationsEnabled && s.habitReminders) nextHabitReminder(habit, now) else null
        if (next == null) alarms.cancel(ACTION_HABIT, rc)
        else alarms.set(
            ACTION_HABIT, rc, millis(next),
            mapOf(EXTRA_HABIT_ID to habit.id, EXTRA_EPOCH_DAY to next.toLocalDate().toEpochDay()),
            alarmClock = habit.alarm
        )
    }

    fun scheduleTask(task: TaskEntity, s: AppSettings, now: LocalDateTime = time.now()) {
        val rc = taskRequestCode(task.id)
        val reminder = if (s.notificationsEnabled && s.taskReminders) taskReminderTime(task, now) else null
        if (reminder == null) alarms.cancel(ACTION_TASK, rc)
        else alarms.set(ACTION_TASK, rc, millis(reminder), mapOf(EXTRA_TASK_ID to task.id), alarmClock = task.alarm)

        val drc = deadlineRequestCode(task.id)
        val deadline = if (s.notificationsEnabled && s.deadlineAlerts) taskDeadlineAlertTime(task, s.deadlineLeadMinutes, now) else null
        if (deadline == null) alarms.cancel(ACTION_DEADLINE, drc)
        else alarms.set(ACTION_DEADLINE, drc, millis(deadline), mapOf(EXTRA_TASK_ID to task.id))
    }

    fun scheduleDaily(s: AppSettings, now: LocalDateTime = time.now()) {
        fun one(action: String, rc: Int, enabled: Boolean, minutes: Int) {
            if (s.notificationsEnabled && enabled) alarms.set(action, rc, millis(nextDaily(minutes, now)))
            else alarms.cancel(action, rc)
        }
        one(ACTION_MORNING, RC_MORNING, s.morningPlan || s.missedAlerts, s.morningMinutes)
        // The gym tracker was removed in 1.4: clear any gym alarms left from 1.3.
        alarms.cancel(ACTION_GYM_DAILY, RC_GYM_DAILY)
        alarms.cancel(ACTION_REST, RC_REST)
        one(ACTION_STUDY_DAILY, RC_STUDY_DAILY, s.studyGoalReminder || s.revisionReminders, s.studyGoalReminderMinutes)
        one(ACTION_PENDING, RC_PENDING, s.pendingReminder, s.pendingMinutes)
        one(ACTION_SUMMARY, RC_SUMMARY, s.dailySummary, s.summaryMinutes)
    }

    /** Alarm at the end of the current Pomodoro phase (focus or break); cancelled when there is none. */
    fun schedulePomodoro(endsAtMillis: Long?) {
        if (endsAtMillis == null) alarms.cancel(ACTION_POMODORO, RC_POMODORO)
        else alarms.set(ACTION_POMODORO, RC_POMODORO, endsAtMillis)
    }

    /** Keeps a "class soon" and an "attended?" alarm for every class in the timetable. */
    suspend fun scheduleClasses(s: AppSettings? = null, now: LocalDateTime = time.now(), removedId: Long? = null) {
        val st = s ?: settings.current()
        removedId?.let { alarms.cancel(ACTION_CLASS, classRequestCode(it)); alarms.cancel(ACTION_CLASS_END, classEndRequestCode(it)) }
        db.timetableDao().getSlots().forEach { slot ->
            val soon = if (st.notificationsEnabled && st.classReminders) nextClassAlert(slot, st.classReminderLeadMinutes, now) else null
            if (soon == null) alarms.cancel(ACTION_CLASS, classRequestCode(slot.id))
            else alarms.set(ACTION_CLASS, classRequestCode(slot.id), millis(soon), mapOf(EXTRA_SLOT_ID to slot.id))
            val end = if (st.notificationsEnabled && st.attendancePrompts) nextClassEnd(slot, now) else null
            if (end == null) alarms.cancel(ACTION_CLASS_END, classEndRequestCode(slot.id))
            else alarms.set(ACTION_CLASS_END, classEndRequestCode(slot.id), millis(end), mapOf(EXTRA_SLOT_ID to slot.id, EXTRA_EPOCH_DAY to end.toLocalDate().toEpochDay()))
        }
    }

    /** The next reminders LifeTrack has set, soonest first (for the reminder check screen). */
    suspend fun upcoming(limit: Int = 8, now: LocalDateTime = time.now()): List<Pair<String, LocalDateTime>> {
        val s = settings.current()
        if (!s.notificationsEnabled) return emptyList()
        val out = mutableListOf<Pair<String, LocalDateTime>>()
        if (s.habitReminders) db.habitDao().getAll().forEach { h ->
            nextHabitReminder(h, now)?.let { out += ((if (h.alarm) "⏰ " else "") + "Habit: ${h.name}") to it }
        }
        db.taskDao().getAll().filter { !it.completed }.forEach { t ->
            if (s.taskReminders) taskReminderTime(t, now)?.let { out += ((if (t.alarm) "⏰ " else "") + "Task: ${t.title}") to it }
            if (s.deadlineAlerts) taskDeadlineAlertTime(t, s.deadlineLeadMinutes, now)?.let { out += "Due soon: ${t.title}" to it }
        }
        if (s.classReminders) {
            val courses = db.courseDao().getAll().associateBy { it.id }
            db.timetableDao().getSlots().forEach { slot ->
                nextClassAlert(slot, s.classReminderLeadMinutes, now)?.let { out += "Class: ${courses[slot.courseId]?.name ?: "class"}" to it }
            }
        }
        if (s.morningPlan || s.missedAlerts) out += "Morning plan" to nextDaily(s.morningMinutes, now)
        if (s.studyGoalReminder || s.revisionReminders) out += "Study check-in" to nextDaily(s.studyGoalReminderMinutes, now)
        if (s.pendingReminder) out += "Evening pending reminder" to nextDaily(s.pendingMinutes, now)
        if (s.dailySummary) out += "End-of-day report" to nextDaily(s.summaryMinutes, now)
        return out.sortedBy { it.second }.take(limit)
    }

    /** Re-creates every alarm. Safe to call any time (boot, time change, settings change, app start). */
    suspend fun rescheduleAll() {
        val s = settings.current()
        val now = time.now()
        db.habitDao().getAll().forEach { scheduleHabit(it, s, now) }
        db.taskDao().getAll().forEach { scheduleTask(it, s, now) }
        scheduleDaily(s, now)
        scheduleClasses(s, now)
        val timer = if (s.studyTimerStartedAt > 0) com.lifetrack.app.domain.StudyTimerState.fromJson(s.studyTimerState) else null
        val cfg = com.lifetrack.app.domain.PomodoroConfig.minutes(s.pomodoroFocus, s.pomodoroShortBreak, s.pomodoroLongBreak, s.pomodoroLongEvery)
        schedulePomodoro(timer?.normalize(time.currentMillis(), cfg)?.phaseEndsAt(cfg))
    }
}
