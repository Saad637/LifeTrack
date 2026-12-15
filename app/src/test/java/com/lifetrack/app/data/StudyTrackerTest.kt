package com.lifetrack.app.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.repository.CourseInput
import com.lifetrack.app.data.repository.ReminderSync
import com.lifetrack.app.data.repository.StudyRepository
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.data.repository.TaskRepository
import com.lifetrack.app.data.repository.TrackerInput
import com.lifetrack.app.data.repository.TrackerRepository
import com.lifetrack.app.domain.FixedTimeSource
import com.lifetrack.app.domain.StudyStats
import com.lifetrack.app.domain.TrackerStats
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyTrackerTest {
    private lateinit var db: AppDatabase
    private lateinit var time: FixedTimeSource
    private lateinit var study: StudyRepository
    private lateinit var trackers: TrackerRepository
    private lateinit var tasks: TaskRepository
    private val monday = LocalDate.of(2026, 3, 2)

    @Before fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>() as LifeTrackApp
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        time = FixedTimeSource(monday.atTime(9, 0))
        study = StudyRepository(db, app.container.settings, time)
        trackers = TrackerRepository(db, time)
        tasks = TaskRepository(db, time, ReminderSync.None)
        runBlocking { app.container.settings.update { it.copy(studyTimerStartedAt = 0, studyTimerCourseId = 0) } }
    }

    @After fun tearDown() = db.close()

    private inline fun expectError(block: () -> Unit) {
        try { block(); fail("Expected a validation error") } catch (_: IllegalArgumentException) { }
    }

    @Test fun coursesAndAcademicItems() = runBlocking {
        expectError { study.addCourse(CourseInput("  ")) }
        val os = study.addCourse(CourseInput(" Operating Systems ", "CS-301", creditHours = 3))
        assertEquals("Operating Systems", db.courseDao().get(os)!!.name)
        val a = tasks.add(TaskInput("Assignment 3", dueDate = monday.plusDays(2), kind = TaskKind.ASSIGNMENT, courseId = os, reminderEnabled = true, reminderMinutes = 20 * 60, reminderDaysBefore = 1, alarm = true))
        val q = tasks.add(TaskInput("Quiz 1", dueDate = monday, kind = TaskKind.QUIZ, courseId = os))
        val t = tasks.get(a)!!
        assertEquals(TaskKind.ASSIGNMENT, t.kind); assertEquals(1, t.reminderDaysBefore); assertTrue(t.alarm)
        // Marks validation and average.
        expectError { tasks.setScore(q, 12.0, 10.0) }
        expectError { tasks.setScore(q, 5.0, 0.0) }
        tasks.setScore(q, 8.0, 10.0)
        tasks.setScore(a, 15.0, 20.0)
        assertEquals(78, StudyStats.averageScore(db.taskDao().getAll())) // (80% + 75%) / 2 = 77.5 -> 78
        // Deleting the course keeps its items, just without a course.
        study.deleteCourse(os)
        assertNull(db.courseDao().get(os))
        assertEquals(2, db.taskDao().getAll().size)
        assertTrue(db.taskDao().getAll().all { it.courseId == null })
    }

    @Test fun studyTimerSurvivesAndRecordsSession() = runBlocking {
        val os = study.addCourse(CourseInput("OS"))
        study.startTimer(os)
        time.dateTime = monday.atTime(10, 25)            // 85 minutes later (app may have been closed meanwhile)
        assertEquals(85, study.stopTimer())
        val s = db.studySessionDao().getAll().single()
        assertEquals(os, s.courseId); assertEquals(monday, s.date); assertEquals(85, s.minutes)
        // Under a minute is not saved; stopping twice does nothing.
        study.startTimer(null)
        time.dateTime = monday.atTime(10, 25, 30)
        assertEquals(0, study.stopTimer())
        assertEquals(0, study.stopTimer())
        assertEquals(1, db.studySessionDao().getAll().size)
        // Manual logging validates.
        expectError { study.logSession(null, monday.plusDays(1), 30) }
        expectError { study.logSession(null, monday, 0) }
        study.logSession(null, monday.minusDays(1), 40)
        val all = db.studySessionDao().getAll()
        assertEquals(125, StudyStats.minutesBetween(all, monday.minusDays(6), monday))
        assertEquals(85, StudyStats.minutesBetween(all, monday, monday, os))
        assertEquals(2, StudyStats.streak(all, monday))
    }



    @Test fun trackersComputeProgress() = runBlocking {
        val w = trackers.add(TrackerInput("Body weight", "kg", target = 70.0, higherIsBetter = false))
        trackers.addEntry(w, 80.0, monday.minusDays(10))
        trackers.addEntry(w, 75.0, monday)
        expectError { trackers.addEntry(w, 74.0, monday.plusDays(1)) }
        val t = db.trackerDao().get(w)!!
        val sum = TrackerStats.summary(t, db.trackerDao().getAllEntries())
        assertEquals(75.0, sum.current!!, 0.0); assertEquals(-5.0, sum.change!!, 0.0); assertEquals(50, sum.progress)

        val sv = trackers.add(TrackerInput("Savings", "Rs", target = 10000.0, cumulative = true))
        trackers.addEntry(sv, 2500.0); trackers.addEntry(sv, 1500.0)
        val s2 = TrackerStats.summary(db.trackerDao().get(sv)!!, db.trackerDao().getAllEntries())
        assertEquals(4000.0, s2.current!!, 0.0); assertEquals(40, s2.progress)
        assertEquals(listOf(4000.0), TrackerStats.series(db.trackerDao().get(sv)!!, db.trackerDao().getAllEntries()).map { it.second })
    }
}
