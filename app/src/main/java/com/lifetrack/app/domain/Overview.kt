package com.lifetrack.app.domain

import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TaskMissEntity
import java.time.LocalDate

data class OverviewDay(
    val date: LocalDate,
    val habitsDone: Int,
    val habitsDue: Int,
    /** General (non-study) tasks only, so study items are never counted twice. */
    val tasksDone: Int,
    val tasksDue: Int,
    val studyMinutes: Int,
    /** Overall productivity score for habits + all tasks (same as the Analytics screen), or null. */
    val score: Int?
)

data class OverviewPeriod(
    val from: LocalDate,
    val to: LocalDate,
    val days: List<OverviewDay>,
    val studyMinutes: Int,
    val habitsDone: Int,
    val habitsDue: Int,
    val tasksDone: Int,
    val tasksDue: Int,
    val studyDays: Int,
    val score: Int?,
    val elapsedDays: Int
) {
    val habitRate: Int? get() = if (habitsDue == 0) null else habitsDone * 100 / habitsDue
    val studyConsistency: Int? get() = if (elapsedDays == 0) null else studyDays * 100 / elapsedDays
}

/**
 * Combined overview of habits, general tasks and study. Counting rules:
 *  - Habits: completed vs due (skipped days are not due), from the saved logs.
 *  - Tasks: only general tasks. Assignments, exams and study tasks belong to Study.
 *  - Study: focus minutes (breaks and paused time excluded).
 *  - The productivity score is the existing habit + task completion score.
 */
object Overview {
    fun compute(
        from: LocalDate, to: LocalDate, today: LocalDate,
        habits: List<HabitEntity>, logs: List<HabitLogEntity>, tasks: List<TaskEntity>, misses: List<TaskMissEntity>,
        sessions: List<StudySessionEntity>
    ): OverviewPeriod {
        val stats = Productivity.daily(from, to, today, habits, logs, tasks, misses).associateBy { it.date }
        val general = tasks.filter { it.kind == TaskKind.GENERAL }
        val generalIds = general.map { it.id }.toSet()
        val logsByDate = logs.groupBy { it.date }
        val days = mutableListOf<OverviewDay>()
        var d = from
        while (!d.isAfter(to)) {
            val st = stats[d]
            val dayLogs = logsByDate[d].orEmpty()
            val habitsDone = dayLogs.count { it.status == LogStatus.COMPLETED }
            val habitsMissed = if (d.isAfter(today)) 0 else dayLogs.count { it.status == LogStatus.MISSED }
            val tDone = general.count { it.completed && it.completedDate == d }
            val tMissed = misses.count { it.date == d && it.taskId in generalIds && !d.isAfter(today) }
            val tPending = if (d == today) general.count { !it.completed && it.dueDate == d } else 0
            days += OverviewDay(
                date = d,
                habitsDone = habitsDone,
                habitsDue = habitsDone + habitsMissed + (st?.habitsPending ?: 0),
                tasksDone = tDone,
                tasksDue = tDone + tMissed + tPending,
                studyMinutes = sessions.filter { it.date == d }.sumOf { it.minutes },
                score = if (d.isAfter(today)) null else st?.score
            )
            d = d.plusDays(1)
        }
        val past = days.filter { !it.date.isAfter(today) }
        val scored = past.mapNotNull { st -> stats[st.date]?.takeIf { it.hasData } }
        val done = scored.sumOf { it.done }
        val total = scored.sumOf { it.total }
        return OverviewPeriod(
            from, to, days,
            studyMinutes = past.sumOf { it.studyMinutes },
            habitsDone = past.sumOf { it.habitsDone },
            habitsDue = past.sumOf { it.habitsDue },
            tasksDone = past.sumOf { it.tasksDone },
            tasksDue = past.sumOf { it.tasksDue },
            studyDays = past.count { it.studyMinutes > 0 },
            score = if (total == 0) null else Math.round(done * 100f / total),
            elapsedDays = past.size
        )
    }
}
