package com.lifetrack.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.domain.HabitStats
import com.lifetrack.app.domain.Productivity
import com.lifetrack.app.util.formatMinutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Receives scheduled alarms, re-checks the data (so stale reminders are never shown) and reschedules. */
class ReminderReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_REQUEST_CODE = "request_code"
        const val EXTRA_DUE_AT = "due_at"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending: PendingResult? = goAsync()
        val container = (context.applicationContext as LifeTrackApp).container
        scope.launch {
            try {
                handle(container, intent)
            } finally {
                pending?.finish()
            }
        }
    }

    private suspend fun handle(c: com.lifetrack.app.AppContainer, intent: Intent) {
        val s = c.settings.current()
        val today = c.time.today()
        val n = c.notifications
        val db = c.database
        val dueAt = intent.getLongExtra(EXTRA_DUE_AT, 0)
        val firedAt = System.currentTimeMillis()
        fun log(title: String, outcome: String) = ReminderLog.record(c.context, title, dueAt, firedAt, outcome)
        fun delivered(alarm: Boolean) = when {
            !n.canPost() -> "Blocked: notifications are turned off for LifeTrack in phone settings"
            alarm -> "Rang as an alarm"
            else -> "Notification shown"
        }
        when (intent.action) {
            ReminderScheduler.ACTION_HABIT -> {
                val id = intent.getLongExtra(ReminderScheduler.EXTRA_HABIT_ID, -1)
                val habit = db.habitDao().get(id) ?: return
                if (s.notificationsEnabled && s.habitReminders && HabitStats.isDueOn(habit, today) &&
                    db.habitLogDao().get(id, today) == null
                ) {
                    val logs = db.habitLogDao().getForHabit(id)
                    val streak = HabitStats.streaks(logs).current
                    val detail = buildString {
                        append(habit.description.ifBlank { "Scheduled for today." })
                        if (streak > 0) append(" Keep your $streak-day streak going!")
                    }
                    val alarm = habit.alarm || intent.getLongExtra(ReminderScheduler.EXTRA_SNOOZED, 0) == 1L
                    if (alarm) n.showAlarm(NotificationHelper.habitNotificationId(id), AlarmActivity.KIND_HABIT, id, habit.name, detail, today.toEpochDay())
                    else n.showHabitReminder(id, habit.name, detail, today.toEpochDay())
                    log("Habit: ${habit.name}", delivered(alarm))
                } else log("Habit: ${habit.name}", when {
                    !s.notificationsEnabled || !s.habitReminders -> "Not shown: habit reminders are off in LifeTrack settings"
                    db.habitLogDao().get(id, today) != null -> "Not shown: already done or skipped today"
                    else -> "Not shown: not scheduled today"
                })
                c.reminders.scheduleHabit(habit, s)
            }
            ReminderScheduler.ACTION_TASK, ReminderScheduler.ACTION_DEADLINE -> {
                val deadline = intent.action == ReminderScheduler.ACTION_DEADLINE
                val id = intent.getLongExtra(ReminderScheduler.EXTRA_TASK_ID, -1)
                val task = db.taskDao().get(id) ?: return
                val snoozed = intent.getLongExtra(ReminderScheduler.EXTRA_SNOOZED, 0) == 1L
                if (!task.completed && s.notificationsEnabled && (snoozed || (if (deadline) s.deadlineAlerts else s.taskReminders))) {
                    val due = when {
                        task.dueDate == today -> "today"
                        task.dueDate == today.plusDays(1) -> "tomorrow"
                        else -> task.dueDate.toString()
                    } + (task.dueMinutes?.let { " at ${formatMinutes(it)}" } ?: "")
                    val detail = "Due $due · ${task.priority.name.lowercase().replaceFirstChar { it.uppercase() }} priority" +
                        (task.description.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: "")
                    val label = if (task.kind.academic) task.kind.label + ": " else ""
                    val course = task.courseId?.let { db.courseDao().get(it) }?.let { " · ${it.name}" } ?: ""
                    val alarm = !deadline && (task.alarm || snoozed)
                    if (alarm) n.showAlarm(NotificationHelper.taskNotificationId(id), AlarmActivity.KIND_TASK, id, label + task.title, detail.replaceFirst(" priority", " priority$course"))
                    else n.showTaskReminder(id, label + task.title, detail.replaceFirst(" priority", " priority$course"), deadline)
                    log((if (deadline) "Due soon: " else "Task: ") + task.title, delivered(alarm))
                } else log((if (deadline) "Due soon: " else "Task: ") + task.title, if (task.completed) "Not shown: already completed" else "Not shown: task reminders are off in LifeTrack settings")
            }
            ReminderScheduler.ACTION_TEST -> {
                val alarm = intent.getLongExtra(ReminderScheduler.EXTRA_TEST_ALARM, 0) == 1L
                n.showTest(alarm)
                log(if (alarm) "Test alarm" else "Test reminder", delivered(alarm))
            }
            ReminderScheduler.ACTION_CLASS, ReminderScheduler.ACTION_CLASS_END -> {
                val slot = db.timetableDao().getSlot(intent.getLongExtra(ReminderScheduler.EXTRA_SLOT_ID, -1)) ?: return
                val course = db.courseDao().get(slot.courseId) ?: return
                val name = course.code.ifBlank { course.name }
                if (intent.action == ReminderScheduler.ACTION_CLASS) {
                    if (s.notificationsEnabled && s.classReminders && !course.archived) {
                        n.showClassSoon(slot.id, "${slot.kind.label}: ${course.name} at ${formatMinutes(slot.startMinutes)}",
                            listOfNotNull(slot.room.takeIf { it.isNotBlank() }?.let { "Room $it" }, if (s.classReminderLeadMinutes == 0) "Starting now" else "Starts in ${s.classReminderLeadMinutes} min", course.instructor.takeIf { it.isNotBlank() }).joinToString(" · "))
                        log("Class: ${course.name}", delivered(false))
                    }
                } else {
                    val day = intent.getLongExtra(ReminderScheduler.EXTRA_EPOCH_DAY, today.toEpochDay())
                    val already = db.timetableDao().getAttendance(course.id, LocalDate.ofEpochDay(day), slot.startMinutes) != null
                    if (s.notificationsEnabled && s.attendancePrompts && !course.archived && !already)
                        n.showAttendancePrompt(slot.id, course.id, day, slot.startMinutes, name)
                }
                c.reminders.scheduleClasses(s)
            }
            // Old gym alarms that may still be set from 1.3: ignore them.
            ReminderScheduler.ACTION_REST, ReminderScheduler.ACTION_GYM_DAILY -> Unit
            ReminderScheduler.ACTION_STUDY_DAILY -> {
                log("Study check-in", if (s.notificationsEnabled) delivered(false).replace("Notification shown", "Checked (shown only if there was something to report)") else "Not shown: reminders are off in LifeTrack settings")
                if (s.notificationsEnabled) showStudyDaily(c, s, today)
                c.reminders.scheduleDaily(s)
            }
            ReminderScheduler.ACTION_POMODORO -> {
                val st = c.study.timerState(s) ?: return
                // The saved state is brought up to date (phase changed) and the next phase end is scheduled.
                c.study.refreshTimer()
                if (st.pomodoro && !st.paused) {
                    if (st.onBreak) n.showPomodoro("Break time ☕", "Pomodoro ${st.pomodoros} done. Take a ${if (st.phase == com.lifetrack.app.domain.TimerPhase.LONG_BREAK) s.pomodoroLongBreak else s.pomodoroShortBreak}-minute break.")
                    else n.showPomodoro("Back to focus 📚", "Break over. Next ${s.pomodoroFocus}-minute focus block has started.")
                }
            }
            ReminderScheduler.ACTION_MORNING -> {
                log("Morning plan", if (s.notificationsEnabled) delivered(false).replace("Notification shown", "Checked (shown only if there was something to report)") else "Not shown: reminders are off in LifeTrack settings")
                c.maintenance.run(today)
                if (s.notificationsEnabled && s.missedAlerts) showMissed(c, today.minusDays(1))
                if (s.notificationsEnabled && s.morningPlan) showMorning(c, today)
                c.reminders.scheduleDaily(s)
            }
            ReminderScheduler.ACTION_PENDING -> {
                log("Evening pending reminder", if (s.notificationsEnabled) delivered(false).replace("Notification shown", "Checked (shown only if there was something to report)") else "Not shown: reminders are off in LifeTrack settings")
                if (s.notificationsEnabled && s.pendingReminder) showPending(c, today)
                c.reminders.scheduleDaily(s)
            }
            ReminderScheduler.ACTION_SUMMARY -> {
                log("End-of-day report", if (s.notificationsEnabled) delivered(false).replace("Notification shown", "Checked (shown only if there was something to report)") else "Not shown: reminders are off in LifeTrack settings")
                if (s.notificationsEnabled && s.dailySummary) showSummary(c, today)
                c.reminders.scheduleDaily(s)
            }
        }
    }

    /** Daily study check: goal progress, topics needing revision, study tasks due, exams coming up. */
    private suspend fun showStudyDaily(c: com.lifetrack.app.AppContainer, s: com.lifetrack.app.data.prefs.AppSettings, today: LocalDate) {
        val db = c.database
        val parts = mutableListOf<String>()
        var title: String? = null
        if (s.studyGoalReminder && s.dailyStudyGoalMinutes > 0) {
            val done = db.studySessionDao().getAll().filter { it.date == today }.sumOf { it.minutes }
            if (done < s.dailyStudyGoalMinutes) {
                title = "${formatDurationShort(s.dailyStudyGoalMinutes - done)} left to reach today's study goal"
                parts += "Studied ${formatDurationShort(done)} of ${formatDurationShort(s.dailyStudyGoalMinutes)} today."
            }
        }
        if (s.revisionReminders) {
            val tasks = db.taskDao().getAll().filter { !it.completed && it.kind.academic }
            val dueToday = tasks.count { it.kind == com.lifetrack.app.data.db.TaskKind.STUDY && !it.dueDate.isAfter(today) }
            if (dueToday > 0) parts += "$dueToday study task${if (dueToday == 1) "" else "s"} pending."
            val revision = db.topicDao().getAll().count { it.status == com.lifetrack.app.data.db.TopicStatus.NEEDS_REVISION }
            if (revision > 0) parts += "$revision topic${if (revision == 1) "" else "s"} need revision."
            tasks.filter { it.kind.exam && !it.dueDate.isBefore(today) && !it.dueDate.isAfter(today.plusDays(3)) }.minByOrNull { it.dueDate }?.let {
                val d = java.time.temporal.ChronoUnit.DAYS.between(today, it.dueDate)
                parts += "${it.kind.label} \"${it.title}\" ${if (d == 0L) "is today" else "in $d day${if (d == 1L) "" else "s"}"}."
            }
        }
        if (parts.isEmpty()) return
        c.notifications.showDaily(NotificationHelper.ID_STUDY_DAILY, title ?: "Study check-in", parts.joinToString(" "), "study")
    }

    private fun formatDurationShort(m: Int) = if (m < 60) "${m}m" else if (m % 60 == 0) "${m / 60}h" else "${m / 60}h ${m % 60}m"

    private suspend fun showMissed(c: com.lifetrack.app.AppContainer, date: LocalDate) {
        val db = c.database
        val habits = db.habitDao().getAll().associateBy { it.id }
        val missedHabits = db.habitLogDao().getRange(date, date).filter { it.status == LogStatus.MISSED }.mapNotNull { habits[it.habitId]?.name }
        val missedTasks = db.taskMissDao().getRange(date, date).mapNotNull { db.taskDao().get(it.taskId)?.title }
        val all = missedHabits + missedTasks
        if (all.isEmpty()) return
        c.notifications.showDaily(
            NotificationHelper.ID_MISSED,
            "You missed ${all.size} item${if (all.size == 1) "" else "s"} yesterday",
            all.joinToString(", ") + "\nOpen LifeTrack to review or reschedule.",
            "missed"
        )
    }

    private suspend fun showMorning(c: com.lifetrack.app.AppContainer, today: LocalDate) {
        val db = c.database
        val habits = db.habitDao().getAll().filter { HabitStats.isDueOn(it, today) }
        val tasks = db.taskDao().getAll().filter { !it.completed }
        val dueToday = tasks.count { it.dueDate == today }
        val dueTomorrow = tasks.count { it.dueDate == today.plusDays(1) }
        val overdue = tasks.count { it.dueDate.isBefore(today) }
        if (habits.isEmpty() && dueToday == 0 && dueTomorrow == 0 && overdue == 0) return
        val text = buildString {
            append("${habits.size} habit${if (habits.size == 1) "" else "s"} and $dueToday task${if (dueToday == 1) "" else "s"} planned for today.")
            if (dueTomorrow > 0) append(" $dueTomorrow due tomorrow.")
            if (overdue > 0) append(" $overdue overdue.")
        }
        c.notifications.showDaily(NotificationHelper.ID_MORNING, "Good morning! Here's your day", text, "home")
    }

    private suspend fun todayStats(c: com.lifetrack.app.AppContainer, today: LocalDate) = Productivity.daily(
        today, today, today,
        c.database.habitDao().getAll(),
        c.database.habitLogDao().getRange(today, today),
        c.database.taskDao().getRange(today, today),
        c.database.taskMissDao().getRange(today, today)
    ).first()

    private suspend fun showPending(c: com.lifetrack.app.AppContainer, today: LocalDate) {
        val st = todayStats(c, today)
        val pending = st.habitsPending + st.tasksPending
        if (pending == 0) return
        c.notifications.showDaily(
            NotificationHelper.ID_PENDING,
            "$pending item${if (pending == 1) "" else "s"} still pending today",
            "${st.habitsPending} habit(s) and ${st.tasksPending} task(s) left. There's still time to finish them!",
            "home"
        )
    }

    private suspend fun showSummary(c: com.lifetrack.app.AppContainer, today: LocalDate) {
        val st = todayStats(c, today)
        if (!st.hasData) return
        val text = buildString {
            append("Completed ${st.done} of ${st.total} (${st.score ?: 0}%).")
            append(" Habits: ${st.habitsCompleted} done")
            if (st.habitsPending > 0) append(", ${st.habitsPending} not done yet")
            if (st.habitsSkipped > 0) append(", ${st.habitsSkipped} skipped")
            append(". Tasks: ${st.tasksCompleted} done")
            if (st.tasksPending > 0) append(", ${st.tasksPending} open")
            append(".")
        }
        c.notifications.showDaily(NotificationHelper.ID_SUMMARY, "Today's productivity report", text, "analytics")
    }
}
