package com.lifetrack.app.widget

import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.domain.DayStats
import com.lifetrack.app.domain.HabitStats
import com.lifetrack.app.domain.Productivity
import com.lifetrack.app.domain.StudyStats
import java.time.LocalDate

data class WidgetHabit(
    val id: Long, val name: String, val colorIndex: Int, val done: Boolean, val skipped: Boolean,
    val streak: Int, val count: Int, val target: Int, val unit: String, val reminderMinutes: Int?
) { val measurable get() = target > 1 }

data class WidgetTask(
    val id: Long, val title: String, val priority: Priority, val dueDate: LocalDate, val dueMinutes: Int?,
    val completed: Boolean, val overdue: Boolean, val kind: TaskKind
)

data class WidgetTimer(val running: Boolean, val paused: Boolean, val onBreak: Boolean, val subject: String, val focusMs: Long)

/** Everything the widgets show, read from the real database in one go. Nothing here is sample data. */
data class WidgetData(
    val today: LocalDate,
    val day: DayStats,
    val habits: List<WidgetHabit>,
    val tasks: List<WidgetTask>,
    val tasksDoneToday: Int,
    val overdue: Int,
    val studyToday: Int,
    val studyGoal: Int,
    val studyWeek: Int,
    val studyStreak: Int,
    val timer: WidgetTimer?,
    val studyTasks: List<WidgetTask>,
    val defaultSubject: String?,
    val weekPercent: Int?,
    val lastWeekPercent: Int?,
    /** Scores of the last 7 days, oldest first (null = nothing was due that day). */
    val last7: List<Int?>,
    val bestStreak: Int,
    val habitRateWeek: Int?,
    val hasAnyData: Boolean
) {
    val percent: Int get() = day.score ?: 0
    val habitsDue: Int get() = habits.count { !it.skipped }
    val habitsDone: Int get() = habits.count { it.done }
    val habitsLeft: Int get() = habits.count { !it.done && !it.skipped }
    val tasksLeft: Int get() = tasks.count { !it.completed }
    val studyRemaining: Int get() = (studyGoal - studyToday).coerceAtLeast(0)
    val studyPercent: Int get() = if (studyGoal <= 0) 0 else (studyToday * 100 / studyGoal).coerceAtMost(100)

    /** "up", "down" or "same" comparing this week with last week; null when there isn't enough history. */
    val trend: String? get() {
        val a = weekPercent ?: return null
        val b = lastWeekPercent ?: return null
        return when { a - b >= 5 -> "up"; b - a >= 5 -> "down"; else -> "same" }
    }

    companion object {
        suspend fun load(c: AppContainer, habitFilter: Set<Long> = emptySet(), courseId: Long? = null): WidgetData {
            val db = c.database
            val today = c.time.today()
            val s = c.settings.current()
            val allHabits = db.habitDao().getAll()
            val weekAgo = today.minusDays(13)
            val logs = db.habitLogDao().getRange(weekAgo, today)
            val allTasks = db.taskDao().getAll()
            val misses = db.taskMissDao().getRange(weekAgo, today)
            val days = Productivity.daily(weekAgo, today, today, allHabits, logs, allTasks, misses)
            val day = days.last()
            val todayLogs = logs.filter { it.date == today }.associateBy { it.habitId }
            val counts = db.habitCountDao().getAll().filter { it.date == today }.associateBy { it.habitId }

            val due = allHabits.filter { HabitStats.isDueOn(it, today) }
            val habits = due.filter { habitFilter.isEmpty() || it.id in habitFilter }.map { h ->
                val log = todayLogs[h.id]
                val habitLogs = db.habitLogDao().getForHabit(h.id)
                WidgetHabit(
                    h.id, h.name, h.colorIndex, log?.status == LogStatus.COMPLETED, log?.status == LogStatus.SKIPPED,
                    HabitStats.streaks(habitLogs).current, counts[h.id]?.count ?: 0, h.targetCount, h.unit,
                    h.reminderMinutes?.takeIf { h.reminderEnabled }
                )
            }.sortedWith(compareBy<WidgetHabit> { it.done || it.skipped }.thenBy { it.reminderMinutes ?: Int.MAX_VALUE })
            val bestStreak = due.maxOfOrNull { HabitStats.streaks(db.habitLogDao().getForHabit(it.id)).current } ?: 0

            fun WidgetTaskOf(t: com.lifetrack.app.data.db.TaskEntity) = WidgetTask(
                t.id, t.title, t.priority, t.dueDate, t.dueMinutes, t.completed, !t.completed && t.dueDate.isBefore(today), t.kind
            )
            val todayTasks = allTasks.filter { (!it.completed && !it.dueDate.isAfter(today)) || (it.completed && it.completedDate == today) }
                .map(::WidgetTaskOf)
                .sortedWith(compareBy<WidgetTask> { it.completed }.thenByDescending { it.overdue }.thenByDescending { it.priority }.thenBy { it.dueMinutes ?: Int.MAX_VALUE })

            val sessions = db.studySessionDao().getAll()
            val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
            val timerState = c.study.timerState(s)
            val now = c.time.currentMillis()
            val courses = db.courseDao().getAll().associateBy { it.id }
            val timer = timerState?.let { st ->
                WidgetTimer(true, st.paused, st.onBreak, st.courseId?.let { courses[it]?.name } ?: "General study", st.focusAt(now))
            }
            val studyTasks = allTasks.filter { it.kind == TaskKind.STUDY && !it.completed && !it.dueDate.isAfter(today) }.map(::WidgetTaskOf)

            fun pct(list: List<DayStats>): Int? {
                val total = list.sumOf { it.total }
                return if (total == 0) null else Math.round(list.sumOf { it.done } * 100f / total)
            }
            val thisWeek = days.filter { !it.date.isBefore(weekStart) }
            val lastWeek = days.filter { it.date.isBefore(weekStart) && !it.date.isBefore(weekStart.minusDays(7)) }
            val week = days.takeLast(7)
            val hDone = week.sumOf { it.habitsCompleted }; val hMissed = week.sumOf { it.habitsMissed } + day.habitsPending

            return WidgetData(
                today = today, day = day, habits = habits, tasks = todayTasks,
                tasksDoneToday = day.tasksCompleted, overdue = todayTasks.count { it.overdue },
                studyToday = sessions.filter { it.date == today }.sumOf { it.minutes } + ((timer?.focusMs ?: 0L) / 60_000).toInt(),
                studyGoal = s.dailyStudyGoalMinutes,
                studyWeek = sessions.filter { !it.date.isBefore(weekStart) && !it.date.isAfter(today) }.sumOf { it.minutes },
                studyStreak = StudyStats.streak(sessions, today),
                timer = timer, studyTasks = studyTasks,
                defaultSubject = courseId?.let { courses[it]?.name },
                weekPercent = pct(thisWeek), lastWeekPercent = pct(lastWeek),
                last7 = week.map { it.score }, bestStreak = bestStreak,
                habitRateWeek = HabitStats.rate(hDone, hMissed),
                hasAnyData = allHabits.isNotEmpty() || allTasks.isNotEmpty() || sessions.isNotEmpty()
            )
        }
    }
}
