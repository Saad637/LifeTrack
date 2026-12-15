package com.lifetrack.app.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.Migrations
import com.lifetrack.app.data.db.TaskKind
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Upgrading from v1.x (database version 1) keeps every habit, log and task. Builds a real version-1
 * database from the exported schema (schemas/1.json), then opens it with the current app database:
 * Room runs the migration and validates the resulting schema against version 2, or throws.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {
    private val name = "migration-test.db"

    private fun createV1(ctx: Context) = create(ctx, 1, listOf(
        "INSERT INTO habits (id, name, description, frequency, daysOfWeekMask, intervalDays, startDate, scheduleAnchor, reminderEnabled, reminderMinutes, colorIndex, state, evaluatedThrough, createdAt) VALUES (1, 'Practice DSA', '', 'DAILY', 127, 1, 20500, 20500, 1, 480, 0, 'ACTIVE', 20510, 0)",
        "INSERT INTO habit_logs (habitId, date, status, auto, updatedAt) VALUES (1, 20505, 'COMPLETED', 0, 0)",
        "INSERT INTO tasks (id, title, description, priority, dueDate, dueMinutes, reminderEnabled, reminderMinutes, completed, completedDate, completedAt, createdAt) VALUES (7, 'Submit OS assignment', '', 'HIGH', 20512, 1020, 1, 540, 0, NULL, NULL, 0)"
    ))

    /** A version-2 (app 1.2) database with study and gym data, including a rest day logged the 1.2 way. */
    private fun createV2(ctx: Context) = create(ctx, 2, listOf(
        "INSERT INTO courses (id, name, code, instructor, creditHours, colorIndex, weeklyGoalMinutes, archived, createdAt) VALUES (1, 'Operating Systems', 'CS-301', '', 3, 2, 300, 0, 0)",
        "INSERT INTO tasks (id, title, description, priority, dueDate, dueMinutes, reminderEnabled, reminderMinutes, reminderDaysBefore, alarm, kind, courseId, score, maxScore, completed, completedDate, completedAt, createdAt) VALUES (1, 'Assignment 1', '', 'HIGH', 20510, NULL, 1, 1200, 1, 1, 'ASSIGNMENT', 1, 8, 10, 1, 20509, 5, 0)",
        "INSERT INTO tasks (id, title, description, priority, dueDate, dueMinutes, reminderEnabled, reminderMinutes, reminderDaysBefore, alarm, kind, courseId, score, maxScore, completed, completedDate, completedAt, createdAt) VALUES (2, 'Midterm', '', 'MEDIUM', 20520, NULL, 0, NULL, 0, 0, 'MIDTERM', 1, NULL, NULL, 0, NULL, NULL, 0)",
        "INSERT INTO study_sessions (id, courseId, date, startedAt, minutes, note) VALUES (1, 1, 20509, 0, 95, 'chapter 3')",
        "INSERT INTO gym_days (id, name, position, rest) VALUES (1, 'Push', 0, 0)",
        "INSERT INTO gym_days (id, name, position, rest) VALUES (2, 'Rest', 1, 1)",
        "INSERT INTO gym_exercises (id, dayId, name, position, targetSets, targetReps, targetWeight, restSeconds) VALUES (1, 1, 'Bench press', 0, 3, 8, 60.0, 120)",
        "INSERT INTO workouts (id, dayId, dayName, date, startedAt, endedAt, notes) VALUES (1, 1, 'Push', 20508, 1000, 3601000, '')",
        "INSERT INTO workout_sets (id, workoutId, exerciseName, exerciseOrder, setIndex, weight, reps, done, doneAt, restSeconds) VALUES (1, 1, 'Bench press', 0, 0, 60.0, 8, 1, 2000, 120)",
        "INSERT INTO workouts (id, dayId, dayName, date, startedAt, endedAt, notes) VALUES (2, 2, 'Rest', 20509, 5000, 5000, '')"
    ))

    private fun create(ctx: Context, version: Int, seed: List<String>) {
        val schema = JSONObject(File("schemas/com.lifetrack.app.data.db.AppDatabase/$version.json").readText()).getJSONObject("database")
        val config = SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val e = entities.getJSONObject(i)
                    val table = e.getString("tableName")
                    db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                    val idx = e.optJSONArray("indices")
                    if (idx != null) for (j in 0 until idx.length()) db.execSQL(idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
                seed.forEach { db.execSQL(it) }
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }).build()
        FrameworkSQLiteOpenHelperFactory().create(config).apply { writableDatabase; close() }
    }

    @Test fun migrate2To3KeepsStudyAndGymDataAndAddsV3Defaults() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase(name)
        createV2(ctx)
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            val course = db.courseDao().getAll().single()
            assertEquals("Operating Systems", course.name); assertEquals(300, course.weeklyGoalMinutes)
            assertEquals("", course.description); assertEquals("", course.semester); assertNull(course.targetDate)
            val tasks = db.taskDao().getAll().sortedBy { it.id }
            assertEquals(2, tasks.size)
            assertEquals(com.lifetrack.app.data.db.AcademicStatus.COMPLETED, tasks[0].academicStatus) // completed items stay consistent
            assertEquals(8.0, tasks[0].score!!, 0.0)
            assertEquals(com.lifetrack.app.data.db.AcademicStatus.NOT_STARTED, tasks[1].academicStatus)
            assertNull(tasks[1].topicId); assertNull(tasks[1].estimatedMinutes)
            val session = db.studySessionDao().getAll().single()
            assertEquals(95, session.minutes); assertEquals(0, session.breakMinutes); assertNull(session.topicId)
            val days = db.gymDao().getDays()
            assertEquals(com.lifetrack.app.data.db.WorkoutCategory.CUSTOM, days[0].category)
            assertEquals(1, db.gymDao().getAllExercises().size)
            val workouts = db.gymDao().getWorkouts().associateBy { it.id }
            assertFalse(workouts.getValue(1).skipped)                 // the real workout is untouched
            assert(workouts.getValue(2).isRestLog)                    // 1.2's empty "rest" workout becomes a rest record
            assertEquals(1, workouts.values.count { it.endedAt != null && !it.skipped })
            assertEquals(1, db.gymDao().getAllSets().size)
            // New v3 tables work.
            val topic = db.topicDao().insert(com.lifetrack.app.data.db.TopicEntity(courseId = 1, title = "Scheduling"))
            db.topicDao().insertExamTopics(listOf(com.lifetrack.app.data.db.ExamTopicEntity(2, topic)))
            db.measurementDao().insert(com.lifetrack.app.data.db.BodyMeasurementEntity(date = java.time.LocalDate.of(2026, 3, 1), weightKg = 70.0))
            db.problemDao().insert(com.lifetrack.app.data.db.ProgrammingProblemEntity(name = "Two Sum", language = "C++", category = "Arrays", date = java.time.LocalDate.of(2026, 3, 1)))
            db.libraryDao().insertIgnore(listOf(com.lifetrack.app.data.db.LibraryExerciseEntity(name = "Bench press", muscleGroup = com.lifetrack.app.data.db.MuscleGroup.CHEST)))
            assertEquals(1, db.topicDao().getExamTopics().size)
            assertEquals(1, db.libraryDao().getAll().size)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }

    @Test fun migrateToV4KeepsDataAndAddsCountsTimetableAndGrades() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase(name)
        create(ctx, 1, listOf(
            "INSERT INTO habits (id, name, description, frequency, daysOfWeekMask, intervalDays, startDate, scheduleAnchor, reminderEnabled, reminderMinutes, colorIndex, state, evaluatedThrough, createdAt) VALUES (1, 'Practice DSA', '', 'DAILY', 127, 1, 20500, 20500, 1, 480, 0, 'ACTIVE', 20510, 500)",
            "INSERT INTO habits (id, name, description, frequency, daysOfWeekMask, intervalDays, startDate, scheduleAnchor, reminderEnabled, reminderMinutes, colorIndex, state, evaluatedThrough, createdAt) VALUES (2, 'Read Quran', '', 'DAILY', 127, 1, 20500, 20500, 0, NULL, 1, 'ACTIVE', 20510, 100)",
            "INSERT INTO habit_logs (habitId, date, status, auto, updatedAt) VALUES (1, 20505, 'COMPLETED', 0, 0)"
        ))
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            val habits = db.habitDao().getAll()
            assertEquals("existing habits keep their creation order", listOf("Read Quran", "Practice DSA"), habits.map { it.name })
            assertEquals(listOf(0, 1), habits.map { it.position })
            assertEquals(listOf(1, 1), habits.map { it.targetCount })
            assertFalse(habits.any { it.measurable })
            assertEquals(1, db.habitLogDao().getForHabit(1).size)
            // New v4 tables work.
            val course = db.courseDao().insert(com.lifetrack.app.data.db.CourseEntity(name = "OS"))
            assertNull(db.courseDao().get(course)!!.gradePoints)
            db.timetableDao().insertSlot(com.lifetrack.app.data.db.ClassSlotEntity(courseId = course, dayOfWeek = 1, startMinutes = 540, endMinutes = 630))
            db.timetableDao().upsertAttendance(com.lifetrack.app.data.db.AttendanceEntity(courseId = course, date = java.time.LocalDate.of(2026, 3, 2), startMinutes = 540, status = com.lifetrack.app.data.db.AttendanceStatus.PRESENT))
            db.habitCountDao().upsert(com.lifetrack.app.data.db.HabitCountEntity(1, java.time.LocalDate.of(2026, 3, 2), 3))
            assertEquals(1, db.timetableDao().getSlots().size)
            assertEquals(1, db.timetableDao().getAttendance().size)
            assertEquals(3, db.habitCountDao().get(1, java.time.LocalDate.of(2026, 3, 2))!!.count)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }

    @Test fun migrate3To4KeepsHabitsAndSubjects() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase(name)
        create(ctx, 3, listOf(
            "INSERT INTO habits (id, name, description, frequency, daysOfWeekMask, intervalDays, startDate, scheduleAnchor, reminderEnabled, reminderMinutes, colorIndex, state, alarm, evaluatedThrough, createdAt) VALUES (5, 'Fajr', '', 'DAILY', 127, 1, 20500, 20500, 1, 300, 0, 'ACTIVE', 1, 20510, 10)",
            "INSERT INTO courses (id, name, code, instructor, creditHours, colorIndex, weeklyGoalMinutes, archived, description, semester, targetDate, createdAt) VALUES (1, 'Operating Systems', 'CS-301', '', 3, 2, 300, 0, '', 'Fall 2026', NULL, 0)",
            "INSERT INTO gym_days (id, name, position, rest, category, notes) VALUES (1, 'Push', 0, 0, 'PUSH', '')"
        ))
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            val h = db.habitDao().getAll().single()
            assertEquals("Fajr", h.name); assertTrue(h.alarm); assertEquals(0, h.position); assertEquals(1, h.targetCount); assertEquals("", h.unit)
            val course = db.courseDao().getAll().single()
            assertEquals("Fall 2026", course.semester); assertNull(course.gradePoints)
            assertEquals("old gym data is kept (it's still in backups)", 1, db.gymDao().getDays().size)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }

    @Test fun migrate1To3InOneGo() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase(name)
        createV1(ctx)
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            assertEquals("Practice DSA", db.habitDao().getAll().single().name)
            val t = db.taskDao().getAll().single()
            assertEquals("Submit OS assignment", t.title)
            assertEquals(com.lifetrack.app.data.db.AcademicStatus.NOT_STARTED, t.academicStatus)
            assertEquals(0, db.topicDao().getAll().size)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }

    @Test fun migrate1To2KeepsDataAndAddsDefaults() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase(name)
        createV1(ctx)
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            val h = db.habitDao().getAll().single()
            assertEquals("Practice DSA", h.name); assertEquals(Frequency.DAILY, h.frequency); assertEquals(480, h.reminderMinutes)
            assertFalse(h.alarm)
            assertEquals(1, db.habitLogDao().getAll().size)
            val t = db.taskDao().getAll().single()
            assertEquals("Submit OS assignment", t.title)
            assertEquals(TaskKind.GENERAL, t.kind); assertFalse(t.alarm); assertEquals(0, t.reminderDaysBefore); assertNull(t.courseId)
            // New tables work after the upgrade.
            db.courseDao().insert(com.lifetrack.app.data.db.CourseEntity(name = "OS"))
            db.gymDao().insertDay(com.lifetrack.app.data.db.GymDayEntity(name = "Push", position = 0))
            assertEquals(1, db.courseDao().getAll().size)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }
}
