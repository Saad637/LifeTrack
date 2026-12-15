package com.lifetrack.app.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.AcademicStatus
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.MuscleGroup
import com.lifetrack.app.data.db.ProblemDifficulty
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TopicLevel
import com.lifetrack.app.data.db.TopicStatus
import com.lifetrack.app.data.db.WorkoutCategory
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.repository.CourseInput
import com.lifetrack.app.data.repository.ProblemInput
import com.lifetrack.app.data.repository.ReminderSync
import com.lifetrack.app.data.repository.StudyRepository
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.data.repository.TaskRepository
import com.lifetrack.app.domain.FixedTimeSource
import com.lifetrack.app.domain.StudyAnalytics
import com.lifetrack.app.domain.TimerPhase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Repository behaviour for the v1.3 study features: validation, duplicates, counting rules. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyV3Test {
    private lateinit var db: AppDatabase
    private lateinit var time: FixedTimeSource
    private lateinit var settings: SettingsRepository
    private lateinit var study: StudyRepository
    private lateinit var tasks: TaskRepository
    private val monday = LocalDate.of(2026, 3, 2)

    @Before fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>() as LifeTrackApp
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        time = FixedTimeSource(monday.atTime(9, 0))
        settings = app.container.settings
        study = StudyRepository(db, settings, time)
        tasks = TaskRepository(db, time, ReminderSync.None)
        runBlocking { settings.update { it.copy(studyTimerStartedAt = 0, studyTimerCourseId = 0, studyTimerState = "") } }
    }

    @After fun tearDown() = db.close()

    private inline fun expectError(contains: String, block: () -> Unit) {
        try { block(); fail("Expected an error containing '$contains'") } catch (e: IllegalArgumentException) {
            assertTrue("'${e.message}' should contain '$contains'", e.message!!.contains(contains, ignoreCase = true))
        }
    }

    // ------------------------------------------------------------ study






    // ------------------------------------------------------------ study

    @Test fun subjectsValidateAndRejectDuplicates() = runBlocking<Unit> {
        val id = study.addCourse(CourseInput("Operating Systems", "CS-301", description = "Processes and memory", semester = "Fall 2026", targetDate = monday.plusMonths(3)))
        expectError("already have a subject") { study.addCourse(CourseInput("operating systems")) }
        expectError("subject name") { study.addCourse(CourseInput("  ")) }
        val c = db.courseDao().get(id)!!
        assertEquals("Fall 2026", c.semester); assertEquals(monday.plusMonths(3), c.targetDate)
        study.setArchived(id, true)
        study.addCourse(CourseInput("Operating Systems")) // archived names can be reused
    }

    @Test fun syllabusTreeProgressAndDeletion() = runBlocking<Unit> {
        val course = study.addCourse(CourseInput("DSA"))
        val unit = study.addTopic(course, "Trees", TopicLevel.UNIT)
        val bst = study.addTopic(course, "BST", TopicLevel.TOPIC, unit)
        val avl = study.addTopic(course, "AVL", TopicLevel.TOPIC, unit)
        val rot = study.addTopic(course, "Rotations", TopicLevel.SUBTOPIC, avl)
        expectError("already exists") { study.addTopic(course, "bst", TopicLevel.TOPIC, unit) }
        study.addTopic(course, "BST", TopicLevel.UNIT) // same title under a different parent is fine
        study.setTopicStatus(bst, TopicStatus.COMPLETED)
        var p = StudyAnalytics.progress(course, db.topicDao().getAll())
        assertEquals(3, p.total)        // BST, Rotations, and the new unit "BST"
        assertEquals(33, p.percent)
        assertNotNull(db.topicDao().get(bst)!!.completedAt)
        study.setTopicStatus(bst, TopicStatus.NEEDS_REVISION)
        assertNull(db.topicDao().get(bst)!!.completedAt)
        p = StudyAnalytics.progress(course, db.topicDao().getAll())
        assertEquals(0, p.completed); assertEquals(1, p.needsRevision)
        // A study task linked to a topic keeps existing when the topic is deleted.
        val task = tasks.add(TaskInput("Practise rotations", dueDate = monday, kind = TaskKind.STUDY, courseId = course, topicId = rot, estimatedMinutes = 45))
        study.deleteTopic(avl) // deletes AVL and Rotations
        assertNull(db.topicDao().get(rot))
        assertNull(db.taskDao().get(task)!!.topicId)
        assertEquals(3, db.topicDao().getAll().size)
        // Deleting the subject removes its syllabus (cascade) but keeps its tasks.
        study.deleteCourse(course)
        assertEquals(0, db.topicDao().getAll().size)
        assertNull(db.taskDao().get(task)!!.courseId)
    }

    @Test fun examTopicsAndRevision() = runBlocking<Unit> {
        val course = study.addCourse(CourseInput("OS"))
        val t1 = study.addTopic(course, "Scheduling", TopicLevel.TOPIC)
        val t2 = study.addTopic(course, "Paging", TopicLevel.TOPIC)
        val exam = tasks.add(TaskInput("Midterm", dueDate = monday.plusDays(10), kind = TaskKind.MIDTERM, courseId = course))
        study.setExamTopics(exam, setOf(t1, t2))
        study.setRevised(exam, t1, true)
        study.setExamTopics(exam, setOf(t1)) // removing a topic keeps the others' revised state
        val et = db.topicDao().examTopics(exam).single()
        assertTrue(et.revised)
        val prep = StudyAnalytics.examPrep(db.taskDao().get(exam)!!, db.topicDao().getExamTopics(), db.topicDao().getAll())
        assertEquals(100, prep.revisedPercent); assertEquals(0, prep.syllabus!!.percent)
        tasks.delete(exam)
        assertEquals(0, db.topicDao().getExamTopics().size)
    }

    @Test fun assignmentStatusKeepsCompletionInStep() = runBlocking<Unit> {
        val id = tasks.add(TaskInput("Lab report", dueDate = monday.plusDays(3), kind = TaskKind.ASSIGNMENT, assignedDate = monday))
        assertEquals(AcademicStatus.NOT_STARTED, db.taskDao().get(id)!!.academicStatus)
        tasks.setAcademicStatus(id, AcademicStatus.IN_PROGRESS)
        assertFalse(db.taskDao().get(id)!!.completed)
        tasks.setAcademicStatus(id, AcademicStatus.SUBMITTED)
        assertTrue(db.taskDao().get(id)!!.completed)
        assertEquals(monday, db.taskDao().get(id)!!.completedDate)
        tasks.setCompleted(id, false)
        assertEquals(AcademicStatus.IN_PROGRESS, db.taskDao().get(id)!!.academicStatus)
        tasks.setCompleted(id, true)
        assertEquals(AcademicStatus.COMPLETED, db.taskDao().get(id)!!.academicStatus)
        expectError("Assigned date") { tasks.add(TaskInput("Bad", dueDate = monday, kind = TaskKind.ASSIGNMENT, assignedDate = monday.plusDays(1))) }
        expectError("Estimated time") { tasks.add(TaskInput("Bad", dueDate = monday, kind = TaskKind.STUDY, estimatedMinutes = 0)) }
    }

    @Test fun timerCountsOnlyFocusTimeAndSavesBreaksSeparately() = runBlocking<Unit> {
        val course = study.addCourse(CourseInput("Maths"))
        val topic = study.addTopic(course, "Integrals", TopicLevel.TOPIC)
        val task = tasks.add(TaskInput("Exercises 4.1", dueDate = monday, kind = TaskKind.STUDY, courseId = course, estimatedMinutes = 60))
        study.startTimer(course, topic, task, pomodoro = true)
        expectError("already running") { study.startTimer(null) }
        time.dateTime = time.dateTime.plusMinutes(20)
        study.pauseTimer()
        time.dateTime = time.dateTime.plusMinutes(30)          // paused: not counted
        study.resumeTimer()
        time.dateTime = time.dateTime.plusMinutes(7)           // 25-min block ends after 5 of these -> on a 5 min break
        val st = study.timerState()!!
        assertEquals(TimerPhase.SHORT_BREAK, st.phase)
        assertEquals(1, st.pomodoros)
        time.dateTime = time.dateTime.plusMinutes(5)           // break ends 3 min later, then 2 more focus
        val minutes = study.stopTimer("good session")
        assertEquals(27, minutes)                               // 20 + 5 + 2
        val s = db.studySessionDao().getAll().single()
        assertEquals(27, s.minutes); assertEquals(5, s.breakMinutes); assertEquals(1, s.pomodoros)
        assertEquals(topic, s.topicId); assertEquals(task, s.taskId); assertEquals("good session", s.note)
        assertEquals(27, StudyAnalytics.actualMinutes(task, db.studySessionDao().getAll()))
        assertNull(study.timerState())
        // Less than a minute of focus is not saved.
        study.startTimer(null)
        time.dateTime = time.dateTime.plusSeconds(40)
        assertEquals(0, study.stopTimer())
        assertEquals(1, db.studySessionDao().getAll().size)
    }

    @Test fun manualSessionsAreValidated() = runBlocking<Unit> {
        expectError("future") { study.logSession(null, monday.plusDays(1), 30) }
        expectError("between 1 minute") { study.logSession(null, monday, 0) }
        study.logSession(null, monday, 16 * 60)
        expectError("24 hours") { study.logSession(null, monday, 9 * 60) }
    }

    @Test fun programmingProblemsRejectDuplicatesAndFutureDates() = runBlocking<Unit> {
        study.addProblem(ProblemInput("Two Sum", "C++", "Arrays", ProblemDifficulty.EASY, monday, 15))
        expectError("already logged") { study.addProblem(ProblemInput("two sum", "c++", "Arrays", date = monday)) }
        study.addProblem(ProblemInput("Two Sum", "Python", "Arrays", date = monday)) // other language is fine
        study.addProblem(ProblemInput("Two Sum", "C++", "Arrays", date = monday.minusDays(1))) // other day is fine
        study.addProblem(ProblemInput("Segment tree", "Rust", "Range queries", ProblemDifficulty.HARD, monday)) // custom language and topic
        expectError("future") { study.addProblem(ProblemInput("X", "C++", "Arrays", date = monday.plusDays(1))) }
        expectError("Attempts") { study.addProblem(ProblemInput("Y", "C++", "Arrays", date = monday, attempts = 0)) }
        val stats = StudyAnalytics.problemStats(db.problemDao().getAll(), monday, java.time.DayOfWeek.MONDAY)
        assertEquals(4, stats.total)
        assertEquals(3, stats.thisWeek)
        assertTrue(stats.byCategory.any { it.first == "Range queries" })
    }
}
