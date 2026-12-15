package com.lifetrack.app.domain

import com.lifetrack.app.d
import com.lifetrack.app.data.db.AcademicStatus
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.MuscleGroup
import com.lifetrack.app.data.db.ProblemDifficulty
import com.lifetrack.app.data.db.ProblemStatus
import com.lifetrack.app.data.db.ProgrammingProblemEntity
import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TopicEntity
import com.lifetrack.app.data.db.TopicLevel
import com.lifetrack.app.data.db.TopicStatus
import com.lifetrack.app.habit
import com.lifetrack.app.log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** Pure tests for the v1.3 study timer, study analytics and combined overview. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class StudyAnalyticsTest {

    // ------------------------------------------------------------ study timer

    private val cfg = PomodoroConfig.minutes(25, 5, 15, 4)
    private val m = 60_000L

    @Test fun pausedAndBreakTimeAreNeverStudyTime() {
        var t = StudyTimerState(startedAt = 0)
        t = t.pause(10 * m)                 // 10 min focus
        t = t.resume(30 * m)                // 20 min paused
        t = t.startBreak(40 * m)            // 10 more focus
        t = t.endBreak(55 * m)              // 15 min break
        assertEquals(20 * m, t.focusAt(55 * m))
        assertEquals(15 * m, t.breakAt(55 * m))
        assertEquals(25 * m, t.focusAt(60 * m))  // focus running again
        assertEquals(15 * m, t.breakAt(60 * m))
    }

    @Test fun pomodoroSwitchesPhasesAtExactBoundariesWithLongBreakEveryFourth() {
        val start = StudyTimerState(startedAt = 0, pomodoro = true)
        // After 25 min: short break; 4 full cycles (25+5)*3 + 25 = 115 min -> long break begins.
        val a = start.normalize(26 * m, cfg)
        assertEquals(TimerPhase.SHORT_BREAK, a.phase)
        assertEquals(1, a.pomodoros)
        assertEquals(25 * m, a.focusAt(26 * m))
        assertEquals(1 * m, a.breakAt(26 * m))
        val b = start.normalize(116 * m, cfg)
        assertEquals(TimerPhase.LONG_BREAK, b.phase)
        assertEquals(4, b.pomodoros)
        assertEquals(100 * m, b.focusAt(116 * m))
        // Long break (15) ends at 130 -> focus again.
        val c = start.normalize(131 * m, cfg)
        assertEquals(TimerPhase.FOCUS, c.phase)
        assertEquals(101 * m, c.focusAt(131 * m))
        assertEquals(30 * m, c.breakAt(131 * m))
    }

    @Test fun pausedPomodoroDoesNotAdvance() {
        val t = StudyTimerState(startedAt = 0, pomodoro = true).pause(10 * m)
        val n = t.normalize(500 * m, cfg)
        assertEquals(TimerPhase.FOCUS, n.phase)
        assertEquals(10 * m, n.focusAt(500 * m))
        assertNull(n.phaseEndsAt(cfg))
        val r = n.resume(500 * m)
        assertEquals(500 * m + 15 * m, r.phaseEndsAt(cfg))
    }

    @Test fun timerStateSurvivesJson() {
        val t = StudyTimerState(startedAt = 5, courseId = 3, topicId = 9, taskId = 4, pomodoro = true, phase = TimerPhase.SHORT_BREAK, segmentStart = null, focusMs = 7, breakMs = 8, phaseMs = 2, pomodoros = 1)
        assertEquals(t, StudyTimerState.fromJson(t.toJson()))
        assertNull(StudyTimerState.fromJson("not json"))
    }

    private val mon = d("2026-03-02") // Monday








    // ------------------------------------------------------------ study

    private fun topic(id: Long, parent: Long?, status: TopicStatus = TopicStatus.NOT_STARTED, course: Long = 1) =
        TopicEntity(id = id, courseId = course, parentId = parent, level = if (parent == null) TopicLevel.UNIT else TopicLevel.TOPIC, title = "T$id", status = status)

    @Test fun oneCompletedTopicNeverCompletesASubject() {
        val topics = listOf(
            topic(1, null), topic(2, 1, TopicStatus.COMPLETED), topic(3, 1), topic(4, 1, TopicStatus.NEEDS_REVISION),
            topic(5, null), topic(6, 5, TopicStatus.IN_PROGRESS)
        )
        val p = StudyAnalytics.progress(1, topics)
        assertEquals(4, p.total)               // leaves only: 2, 3, 4, 6
        assertEquals(1, p.completed)
        assertEquals(25, p.percent)
        assertFalse(p.isComplete)
        assertEquals(1, p.needsRevision)
        assertEquals(33, StudyAnalytics.progress(1, topics, rootId = 1).percent) // unit 1: 1 of 3
        // A single-topic subject with that topic in "Needs revision" is not complete either.
        assertEquals(0, StudyAnalytics.progress(1, listOf(topic(1, null, TopicStatus.NEEDS_REVISION))).percent)
        // 99% until literally everything is done.
        val many = (1L..200L).map { topic(it, null, if (it < 200) TopicStatus.COMPLETED else TopicStatus.IN_PROGRESS) }
        assertEquals(99, StudyAnalytics.progress(1, many).percent)
        assertEquals(null, StudyAnalytics.progress(1, emptyList()).percent)
    }

    private fun session(date: LocalDate, minutes: Int, course: Long? = 1, task: Long? = null, brk: Int = 0) =
        StudySessionEntity(courseId = course, date = date, startedAt = 0, minutes = minutes, taskId = task, breakMinutes = brk)

    @Test fun goalsSummaryAndActualTaskTime() {
        val today = mon.plusDays(2) // Wednesday
        val sessions = listOf(session(mon, 60), session(today, 45, 2, task = 7, brk = 10), session(today, 30, null, task = 7), session(mon.minusDays(1), 120))
        val g = StudyAnalytics.dailyGoal(sessions, today, 120)
        assertEquals(75, g.done); assertEquals(45, g.remaining); assertEquals(62, g.percent); assertFalse(g.reached)
        assertEquals(135, StudyAnalytics.weeklyGoal(sessions, today, 600, DayOfWeek.MONDAY).done)
        assertEquals(255, StudyAnalytics.weeklyGoal(sessions, today, 600, DayOfWeek.SUNDAY).done) // Sunday-start week includes the 120
        assertEquals(75, StudyAnalytics.actualMinutes(7, sessions))
        val s = StudyAnalytics.summary(mon, mon.plusDays(6), today, sessions, emptyList(), emptyList(), emptyList())
        assertEquals(135, s.minutes)
        assertEquals(10, s.breakMinutes)        // tracked separately, not in minutes
        assertEquals(2, s.daysStudied)
        assertEquals(3, s.daysElapsed)          // Mon..Wed, future days don't count against you
        assertEquals(66, s.consistency)
        assertEquals(mapOf<Long?, Int>(1L to 60, 2L to 45, null to 30), s.bySubject)
        assertEquals(DayOfWeek.WEDNESDAY, s.mostProductiveDay)
    }

    @Test fun problemStatsCountByDifficultyTopicAndWeek() {
        fun p(name: String, date: LocalDate, diff: ProblemDifficulty, cat: String, status: ProblemStatus = ProblemStatus.SOLVED) =
            ProgrammingProblemEntity(name = name, language = "C++", category = cat, difficulty = diff, date = date, status = status, minutes = 20)
        val today = mon.plusDays(2)
        val list = listOf(
            p("Two Sum", mon, ProblemDifficulty.EASY, "Arrays"), p("LRU", today, ProblemDifficulty.MEDIUM, "Linked Lists"),
            p("Edit distance", today, ProblemDifficulty.HARD, "Dynamic Programming", ProblemStatus.ATTEMPTED), p("Old", mon.minusDays(40), ProblemDifficulty.EASY, "Arrays")
        )
        val s = StudyAnalytics.problemStats(list, today, DayOfWeek.MONDAY)
        assertEquals(4, s.total); assertEquals(3, s.solved); assertEquals(3, s.thisWeek); assertEquals(3, s.thisMonth)
        assertEquals(2, s.byDifficulty[ProblemDifficulty.EASY]); assertEquals(1, s.byDifficulty[ProblemDifficulty.HARD])
        assertEquals("Arrays" to 2, s.byCategory.first())
        assertEquals(2, s.activeDays30); assertEquals(1, s.streak); assertEquals(80, s.minutes)
    }

    @Test fun examPrepCountsRevisedTopics() {
        val exam = TaskEntity(id = 5, title = "Midterm", dueDate = mon, kind = TaskKind.MIDTERM, courseId = 1)
        val topics = listOf(topic(1, null, TopicStatus.COMPLETED), topic(2, null))
        val et = listOf(com.lifetrack.app.data.db.ExamTopicEntity(5, 1, revised = true), com.lifetrack.app.data.db.ExamTopicEntity(5, 2), com.lifetrack.app.data.db.ExamTopicEntity(6, 2, true))
        val p = StudyAnalytics.examPrep(exam, et, topics)
        assertEquals(2, p.total); assertEquals(1, p.revised); assertEquals(50, p.revisedPercent); assertEquals(50, p.syllabus!!.percent)
    }

    // ------------------------------------------------------------ combined overview

    @Test fun overviewNeverCountsStudyItemsAsGeneralTasks() {
        val today = mon
        val tasks = listOf(
            TaskEntity(id = 1, title = "Groceries", dueDate = today, completed = true, completedDate = today),
            TaskEntity(id = 2, title = "Laundry", dueDate = today),
            TaskEntity(id = 3, title = "Read ch. 4", dueDate = today, kind = TaskKind.STUDY, completed = true, completedDate = today),
            TaskEntity(id = 4, title = "OS assignment", dueDate = today, kind = TaskKind.ASSIGNMENT, academicStatus = AcademicStatus.SUBMITTED, completed = true, completedDate = today)
        )
        val habits = listOf(habit(1, start = d("2026-01-01")), habit(2, start = d("2026-01-01")))
        val logs = listOf(log(today, LogStatus.COMPLETED, 1))
        val sessions = listOf(session(today, 90))
        val o = Overview.compute(today, today, today, habits, logs, tasks, emptyList(), sessions)
        val day = o.days.single()
        assertEquals(1, day.tasksDone); assertEquals(2, day.tasksDue)      // only general tasks
        assertEquals(1, day.habitsDone); assertEquals(2, day.habitsDue)
        assertEquals(90, day.studyMinutes); assertEquals(90, o.studyMinutes)
        // Overall score is the existing habit + task score: done 1 habit + 3 tasks of 2 habits + 4 tasks.
        assertEquals(67, day.score)
    }
}
