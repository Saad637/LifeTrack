package com.lifetrack.app.domain

import com.lifetrack.app.data.db.AcademicStatus
import com.lifetrack.app.data.db.ExamTopicEntity
import com.lifetrack.app.data.db.ProblemDifficulty
import com.lifetrack.app.data.db.ProblemStatus
import com.lifetrack.app.data.db.ProgrammingProblemEntity
import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TopicEntity
import com.lifetrack.app.data.db.TopicStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Syllabus progress. Only the lowest items of the tree (topics/subtopics with nothing under them)
 * are counted, so a unit with 10 topics is 10% done after one topic, never "complete". A subject is
 * 100% only when every one of those items is Completed. "Needs revision" is not counted as complete.
 */
data class SyllabusProgress(val total: Int, val completed: Int, val inProgress: Int, val needsRevision: Int) {
    val notStarted: Int get() = total - completed - inProgress - needsRevision
    val percent: Int? get() = if (total == 0) null else if (completed == total) 100 else (completed * 100 / total).coerceAtMost(99)
    val isComplete: Boolean get() = total > 0 && completed == total
}

data class StudyPeriodSummary(
    val from: LocalDate,
    val to: LocalDate,
    val minutes: Int,
    val breakMinutes: Int,
    val sessions: Int,
    val perDay: List<Pair<LocalDate, Int>>,
    /** Minutes per subject id (null = no subject). */
    val bySubject: Map<Long?, Int>,
    val studyTasksCompleted: Int,
    val studyTasksDue: Int,
    val topicsCompleted: Int,
    val assignmentsDone: Int,
    val assignmentsDue: Int,
    val problemsSolved: Int,
    val problemsLogged: Int,
    /** Days with study time / days elapsed in the period, as %. */
    val consistency: Int?,
    val daysStudied: Int,
    val daysElapsed: Int,
    /** Average minutes per weekday, Monday first. */
    val weekdayAverage: List<Pair<DayOfWeek, Int>>
) {
    val mostProductiveDay: DayOfWeek? get() = weekdayAverage.filter { it.second > 0 }.maxByOrNull { it.second }?.first
}

data class DailyGoal(val goal: Int, val done: Int) {
    val remaining: Int get() = (goal - done).coerceAtLeast(0)
    val percent: Int get() = if (goal <= 0) 0 else (done * 100 / goal).coerceAtMost(100)
    val reached: Boolean get() = goal > 0 && done >= goal
}

data class ExamPrep(val total: Int, val revised: Int, val syllabus: SyllabusProgress?) {
    val revisedPercent: Int? get() = if (total == 0) null else revised * 100 / total
}

data class ProblemStats(
    val total: Int,
    val solved: Int,
    val thisWeek: Int,
    val thisMonth: Int,
    val byDifficulty: Map<ProblemDifficulty, Int>,
    val byCategory: List<Pair<String, Int>>,
    val byLanguage: List<Pair<String, Int>>,
    /** Days with practice in the last 30 days. */
    val activeDays30: Int,
    val streak: Int,
    val minutes: Int
)

/**
 * Study statistics. Counting rules:
 *  - Study time is the focus minutes of saved sessions (timer or manual). Breaks and pauses are never study time.
 *  - A session belongs to the day it started.
 *  - Study tasks, assignments and exams are counted only in Study; on Home they are not counted again
 *    as "general tasks".
 */
object StudyAnalytics {

    fun children(topics: List<TopicEntity>): Map<Long?, List<TopicEntity>> = topics.groupBy { it.parentId }

    /** Leaf items under [rootId] (or the whole subject when null). */
    fun leaves(courseId: Long, topics: List<TopicEntity>, rootId: Long? = null): List<TopicEntity> {
        val mine = topics.filter { it.courseId == courseId }
        val kids = mine.groupBy { it.parentId }
        val out = mutableListOf<TopicEntity>()
        fun walk(t: TopicEntity) {
            val c = kids[t.id].orEmpty()
            if (c.isEmpty()) out += t else c.forEach { walk(it) }
        }
        if (rootId == null) kids[null].orEmpty().forEach { walk(it) } else mine.firstOrNull { it.id == rootId }?.let { walk(it) }
        return out
    }

    fun progress(courseId: Long, topics: List<TopicEntity>, rootId: Long? = null): SyllabusProgress {
        val l = leaves(courseId, topics, rootId)
        return SyllabusProgress(
            l.size, l.count { it.status == TopicStatus.COMPLETED }, l.count { it.status == TopicStatus.IN_PROGRESS },
            l.count { it.status == TopicStatus.NEEDS_REVISION }
        )
    }

    fun minutesOn(sessions: List<StudySessionEntity>, date: LocalDate) = sessions.filter { it.date == date }.sumOf { it.minutes }

    fun minutesBetween(sessions: List<StudySessionEntity>, from: LocalDate, to: LocalDate) =
        sessions.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }.sumOf { it.minutes }

    fun dailyGoal(sessions: List<StudySessionEntity>, today: LocalDate, goalMinutes: Int) = DailyGoal(goalMinutes, minutesOn(sessions, today))

    fun weeklyGoal(sessions: List<StudySessionEntity>, today: LocalDate, goalMinutes: Int, firstDay: DayOfWeek) =
        today.weekStart(firstDay).let { DailyGoal(goalMinutes, minutesBetween(sessions, it, it.plusDays(6))) }

    /** Actual minutes spent on a study task: the sessions linked to it. */
    fun actualMinutes(taskId: Long, sessions: List<StudySessionEntity>) = sessions.filter { it.taskId == taskId }.sumOf { it.minutes }

    fun examPrep(exam: TaskEntity, examTopics: List<ExamTopicEntity>, topics: List<TopicEntity>): ExamPrep {
        val mine = examTopics.filter { it.taskId == exam.id }
        val syllabus = exam.courseId?.let { progress(it, topics) }?.takeIf { it.total > 0 }
        return ExamPrep(mine.size, mine.count { it.revised }, syllabus)
    }

    fun daysUntil(today: LocalDate, date: LocalDate): Long = ChronoUnit.DAYS.between(today, date)

    fun summary(
        from: LocalDate, to: LocalDate, today: LocalDate,
        sessions: List<StudySessionEntity>, tasks: List<TaskEntity>, topics: List<TopicEntity>, problems: List<ProgrammingProblemEntity>,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault()
    ): StudyPeriodSummary {
        fun inP(d: LocalDate?) = d != null && !d.isBefore(from) && !d.isAfter(to)
        val s = sessions.filter { inP(it.date) }
        val perDay = mutableListOf<Pair<LocalDate, Int>>()
        var d = from
        val byDate = s.groupBy { it.date }
        while (!d.isAfter(to)) { perDay += d to byDate[d].orEmpty().sumOf { it.minutes }; d = d.plusDays(1) }
        val lastCounted = if (to.isAfter(today)) today else to
        val elapsed = if (lastCounted.isBefore(from)) 0 else (ChronoUnit.DAYS.between(from, lastCounted) + 1).toInt()
        val studied = perDay.count { it.second > 0 && !it.first.isAfter(today) }
        val studyTasks = tasks.filter { it.kind == TaskKind.STUDY }
        val assignments = tasks.filter { it.kind.assignment }
        val weekday = DayOfWeek.entries.map { dow ->
            val days = perDay.filter { it.first.dayOfWeek == dow && !it.first.isAfter(today) }
            dow to if (days.isEmpty()) 0 else days.sumOf { it.second } / days.size
        }
        return StudyPeriodSummary(
            from, to,
            minutes = s.sumOf { it.minutes },
            breakMinutes = s.sumOf { it.breakMinutes },
            sessions = s.size,
            perDay = perDay,
            bySubject = s.groupBy { it.courseId }.mapValues { (_, l) -> l.sumOf { it.minutes } },
            studyTasksCompleted = studyTasks.count { it.completed && inP(it.completedDate) },
            studyTasksDue = studyTasks.count { inP(it.dueDate) },
            topicsCompleted = topics.count { t ->
                t.status == TopicStatus.COMPLETED && t.completedAt != null &&
                    inP(java.time.Instant.ofEpochMilli(t.completedAt).atZone(zone).toLocalDate())
            },
            assignmentsDone = assignments.count { it.completed && inP(it.completedDate) },
            assignmentsDue = assignments.count { inP(it.dueDate) },
            problemsSolved = problems.count { it.status == ProblemStatus.SOLVED && inP(it.date) },
            problemsLogged = problems.count { inP(it.date) },
            consistency = if (elapsed == 0) null else studied * 100 / elapsed,
            daysStudied = studied,
            daysElapsed = elapsed,
            weekdayAverage = weekday
        )
    }

    /** Minutes per month of [year]. */
    fun monthly(sessions: List<StudySessionEntity>, year: Int): List<Int> =
        (1..12).map { m -> sessions.filter { it.date.year == year && it.date.monthValue == m }.sumOf { it.minutes } }

    fun problemStats(problems: List<ProgrammingProblemEntity>, today: LocalDate, firstDay: DayOfWeek): ProblemStats {
        val w = today.weekStart(firstDay)
        val days = problems.map { it.date }.toSet()
        var d = if (today in days) today else today.minusDays(1)
        var streak = 0
        while (d in days) { streak++; d = d.minusDays(1) }
        return ProblemStats(
            total = problems.size,
            solved = problems.count { it.status == ProblemStatus.SOLVED },
            thisWeek = problems.count { !it.date.isBefore(w) && !it.date.isAfter(w.plusDays(6)) },
            thisMonth = problems.count { it.date.year == today.year && it.date.month == today.month },
            byDifficulty = ProblemDifficulty.entries.associateWith { diff -> problems.count { it.difficulty == diff } },
            byCategory = problems.groupingBy { it.category }.eachCount().toList().sortedByDescending { it.second },
            byLanguage = problems.groupingBy { it.language }.eachCount().toList().sortedByDescending { it.second },
            activeDays30 = days.count { !it.isBefore(today.minusDays(29)) && !it.isAfter(today) },
            streak = streak,
            minutes = problems.sumOf { it.minutes }
        )
    }

    /** Assignment progress counts (Not started / In progress / Completed / Submitted). */
    fun assignmentStatus(tasks: List<TaskEntity>): Map<AcademicStatus, Int> =
        AcademicStatus.entries.associateWith { st -> tasks.count { it.kind.assignment && it.academicStatus == st } }

    fun percentOf(part: Int, whole: Int): Int = if (whole <= 0) 0 else (part * 100f / whole).roundToInt()

    val defaultLanguages = listOf("C++", "Python", "Java", "JavaScript")
    val defaultCategories = listOf(
        "Arrays", "Strings", "Linked Lists", "Stacks", "Queues", "Trees", "Graphs", "Sorting", "Searching",
        "Recursion", "Dynamic Programming", "Divide and Conquer", "OOP"
    )
}
