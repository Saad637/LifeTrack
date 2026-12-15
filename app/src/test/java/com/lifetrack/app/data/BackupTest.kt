package com.lifetrack.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.prefs.ThemeMode
import com.lifetrack.app.data.repository.BackupException
import com.lifetrack.app.data.repository.BackupRepository
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.HabitRepository
import com.lifetrack.app.data.repository.MaintenanceRepository
import com.lifetrack.app.data.repository.ReminderSync
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.data.repository.TaskRepository
import com.lifetrack.app.domain.FixedTimeSource
import com.lifetrack.app.domain.HabitStats
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class BackupTest {
    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsRepository
    private val time = FixedTimeSource(LocalDate.of(2026, 3, 2).atTime(9, 0))
    private lateinit var habits: HabitRepository
    private lateinit var tasks: TaskRepository
    private lateinit var maintenance: MaintenanceRepository
    private lateinit var backup: BackupRepository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        settings = (ctx as com.lifetrack.app.LifeTrackApp).container.settings
        maintenance = MaintenanceRepository(db, time)
        habits = HabitRepository(db, time, maintenance, ReminderSync.None)
        tasks = TaskRepository(db, time, ReminderSync.None)
        backup = BackupRepository(db, settings, time)
    }

    @After fun tearDown() = db.close()

    @Test fun exportWipeImportRestoresEverything() = runBlocking {
        val a = habits.add(HabitInput(name = "Practice DSA", description = "2 problems", frequency = Frequency.WEEKDAYS, daysOfWeekMask = 0b0011111, reminderEnabled = true, reminderMinutes = 480, colorIndex = 3))
        val b = habits.add(HabitInput(name = "Read"))
        habits.toggleToday(a)
        val t1 = tasks.add(TaskInput(title = "Assignment", priority = Priority.HIGH, dueDate = time.today(), dueMinutes = 1020))
        tasks.add(TaskInput(title = "Future", dueDate = time.today().plusDays(3)))
        time.dateTime = time.dateTime.plusDays(3)
        maintenance.run()
        habits.setState(b, HabitState.PAUSED)
        settings.update { it.copy(themeMode = ThemeMode.DARK, morningMinutes = 400) }

        val habitsBefore = db.habitDao().getAll()
        val logsBefore = db.habitLogDao().getAll()
        val tasksBefore = db.taskDao().getAll()
        val missesBefore = db.taskMissDao().getAll()
        val statsBefore = db.dailyStatDao().getAll()
        assertTrue(logsBefore.size > 3)
        assertEquals(1, missesBefore.size)
        val json = backup.export()

        // Simulate uninstall: everything gone, settings back to defaults.
        db.habitDao().deleteAll(); db.taskDao().deleteAll(); db.dailyStatDao().deleteAll()
        settings.update { com.lifetrack.app.data.prefs.AppSettings() }
        assertTrue(db.habitLogDao().getAll().isEmpty())

        val summary = backup.import(json)
        assertEquals(2, summary.habits)
        assertEquals(habitsBefore, db.habitDao().getAll())
        assertEquals(logsBefore, db.habitLogDao().getAll())
        assertEquals(tasksBefore, db.taskDao().getAll())
        assertEquals(missesBefore, db.taskMissDao().getAll())
        assertEquals(statsBefore, db.dailyStatDao().getAll())
        assertEquals(ThemeMode.DARK, settings.current().themeMode)
        assertEquals(400, settings.current().morningMinutes)
        // Streaks and statistics come back identical.
        assertEquals(HabitStats.summary(logsBefore.filter { it.habitId == a }), HabitStats.summary(db.habitLogDao().getForHabit(a)))
        // Continues normally afterwards: detection after restore doesn't duplicate anything.
        maintenance.run()
        assertEquals(logsBefore.size, db.habitLogDao().getAll().size)
        assertEquals(t1, db.taskDao().getAll().first { it.title == "Assignment" }.id)
    }

    @Test fun importReplacesExistingData() = runBlocking {
        habits.add(HabitInput(name = "Old"))
        val json = backup.export()
        habits.add(HabitInput(name = "Added later"))
        backup.import(json)
        assertEquals(listOf("Old"), db.habitDao().getAll().map { it.name })
    }

    @Test fun invalidFilesAreRejectedWithoutTouchingData() = runBlocking {
        val id = habits.add(HabitInput(name = "Keep me"))
        habits.toggleToday(id)
        for (bad in listOf("not json", "{}", """{"format":"other"}""",
            """{"format":"lifetrack-backup","version":99}""",
            """{"format":"lifetrack-backup","version":1,"habits":[{"id":1,"name":"x","frequency":"WEEKLY","startDate":"2026-01-01"}]}""")) {
            try { backup.import(bad); fail("accepted: $bad") } catch (_: BackupException) {}
        }
        assertEquals("Keep me", db.habitDao().getAll().single().name)
        assertEquals(LogStatus.COMPLETED, db.habitLogDao().getAll().single().status)
    }

    @Test fun studyGymAndTrackersSurviveBackupRoundTrip() = runBlocking {
        val study = com.lifetrack.app.data.repository.StudyRepository(db, settings, time)
        val trackers = com.lifetrack.app.data.repository.TrackerRepository(db, time)
        val os = study.addCourse(com.lifetrack.app.data.repository.CourseInput("Operating Systems", "CS-301", "Dr. A", 3, 2, 300))
        val q = tasks.add(TaskInput(title = "Quiz 1", dueDate = time.today(), kind = com.lifetrack.app.data.db.TaskKind.QUIZ, courseId = os, reminderEnabled = true, reminderMinutes = 1200, reminderDaysBefore = 1, alarm = true))
        tasks.setScore(q, 8.5, 10.0)
        study.logSession(os, time.today(), 45, "Chapter 5")
        // Gym data from 1.2/1.3 is no longer shown, but it is kept and must survive a backup.
        seedOldGymData()
        val tr = trackers.add(com.lifetrack.app.data.repository.TrackerInput("Body weight", "kg", 70.0, higherIsBetter = false))
        trackers.addEntry(tr, 76.4)
        settings.update { it.copy(weightUnit = "lb", snoozeMinutes = 15) }

        val before = listOf(db.courseDao().getAll(), db.taskDao().getAll(), db.studySessionDao().getAll(), db.gymDao().getDays(),
            db.gymDao().getAllExercises(), db.gymDao().getWorkouts(), db.gymDao().getAllSets(), db.trackerDao().getAll(), db.trackerDao().getAllEntries())
        val json = backup.export()

        db.courseDao().deleteAll(); db.taskDao().deleteAll(); db.studySessionDao().deleteAll(); db.gymDao().deleteAllDays()
        db.gymDao().deleteAllWorkouts(); db.trackerDao().deleteAll()
        settings.update { com.lifetrack.app.data.prefs.AppSettings() }

        val summary = backup.import(json)
        assertEquals(1, summary.courses); assertEquals(1, summary.workouts); assertEquals(1, summary.trackers)
        val after = listOf(db.courseDao().getAll(), db.taskDao().getAll(), db.studySessionDao().getAll(), db.gymDao().getDays(),
            db.gymDao().getAllExercises(), db.gymDao().getWorkouts(), db.gymDao().getAllSets(), db.trackerDao().getAll(), db.trackerDao().getAllEntries())
        assertEquals(before.map { l -> l.map { it.toString() }.sorted() }, after.map { l -> l.map { it.toString() }.sorted() })
        assertEquals("lb", settings.current().weightUnit)
        assertEquals(15, settings.current().snoozeMinutes)
    }

    @Test fun versionOneBackupStillImports() = runBlocking {
        val v1 = """{"format":"lifetrack-backup","version":1,"habits":[{"id":1,"name":"Read","frequency":"DAILY","startDate":"2026-02-01","state":"ACTIVE"}],
            "habitLogs":[{"habitId":1,"date":"2026-02-02","status":"COMPLETED"}],
            "tasks":[{"id":3,"title":"Old task","priority":"LOW","dueDate":"2026-02-03","completed":true,"completedDate":"2026-02-03"}]}"""
        val s = backup.import(v1)
        assertEquals(1, s.habits); assertEquals(1, s.tasks)
        val t = db.taskDao().getAll().single()
        assertEquals(com.lifetrack.app.data.db.TaskKind.GENERAL, t.kind)
        assertEquals(false, t.alarm)
        assertEquals(false, db.habitDao().getAll().single().alarm)
    }

    @Test fun versionThreeTablesSurviveBackupRoundTrip() = runBlocking<Unit> {
        val study = com.lifetrack.app.data.repository.StudyRepository(db, settings, time)
        val dsa = study.addCourse(com.lifetrack.app.data.repository.CourseInput("DSA", description = "Trees and graphs", semester = "Fall 2026", targetDate = time.today().plusMonths(2)))
        val unit = study.addTopic(dsa, "Trees", com.lifetrack.app.data.db.TopicLevel.UNIT)
        val bst = study.addTopic(dsa, "BST", com.lifetrack.app.data.db.TopicLevel.TOPIC, unit)
        study.setTopicStatus(bst, com.lifetrack.app.data.db.TopicStatus.COMPLETED); study.setTopicNotes(bst, "Insert/delete done")
        val exam = tasks.add(TaskInput("Final", dueDate = time.today().plusDays(20), kind = com.lifetrack.app.data.db.TaskKind.FINAL, courseId = dsa))
        study.setExamTopics(exam, setOf(bst)); study.setRevised(exam, bst, true)
        val st = tasks.add(TaskInput("Practise BST", dueDate = time.today(), kind = com.lifetrack.app.data.db.TaskKind.STUDY, courseId = dsa, topicId = bst, estimatedMinutes = 40))
        study.logSession(dsa, time.today(), 35, "BST", topicId = bst, taskId = st, breakMinutes = 5)
        study.addProblem(com.lifetrack.app.data.repository.ProblemInput("Validate BST", "Java", "Trees", com.lifetrack.app.data.db.ProblemDifficulty.MEDIUM, time.today(), 20))
        seedOldGymData()
        settings.update { it.copy(dailyStudyGoalMinutes = 180, trainingDaysMask = 0b0010101, weekStart = "SUNDAY", lengthUnit = "in", pomodoroFocus = 50) }

        fun snapshot() = runBlocking { listOf(db.courseDao().getAll(), db.topicDao().getAll(), db.topicDao().getExamTopics(), db.taskDao().getAll(),
            db.studySessionDao().getAll(), db.problemDao().getAll(), db.libraryDao().getAll().filter { it.custom }.map { it.copy(id = 0) } /* ids of custom exercises are not referenced anywhere */, db.measurementDao().getAll(),
            db.gymDao().getDays(), db.gymDao().getAllExercises(), db.gymDao().getWorkouts()).map { l -> l.map { it.toString() }.sorted() } }
        val before = snapshot()
        val json = backup.export()
        study.addProblem(com.lifetrack.app.data.repository.ProblemInput("Extra", "C", "Arrays", date = time.today()))
        study.deleteCourse(dsa)
        settings.update { com.lifetrack.app.data.prefs.AppSettings() }
        backup.import(json)
        assertEquals(before, snapshot())
        val s = settings.current()
        assertEquals(180, s.dailyStudyGoalMinutes); assertEquals(0b0010101, s.trainingDaysMask)
        assertEquals("SUNDAY", s.weekStart); assertEquals("in", s.lengthUnit); assertEquals(50, s.pomodoroFocus)
    }

    @Test fun versionFourDataSurvivesBackupRoundTrip() = runBlocking<Unit> {
        val study = com.lifetrack.app.data.repository.StudyRepository(db, settings, time)
        val timetable = com.lifetrack.app.data.repository.TimetableRepository(db, time)
        val water = habits.add(HabitInput("Water", targetCount = 8, unit = "glasses"))
        val pray = habits.add(HabitInput("Pray"))
        habits.move(pray, -1)
        habits.addCount(water); habits.addCount(water); habits.addCount(water)
        val os = study.addCourse(com.lifetrack.app.data.repository.CourseInput("OS", semester = "Fall 2026", creditHours = 3))
        study.setGrade(os, 3.67)
        timetable.addSlot(com.lifetrack.app.data.repository.SlotInput(os, 1, 540, 630, "B-12", com.lifetrack.app.data.db.ClassKind.LAB))
        timetable.mark(os, time.today(), 540, com.lifetrack.app.data.db.AttendanceStatus.LATE)
        settings.update { it.copy(classReminders = false, classReminderLeadMinutes = 20, attendancePrompts = false, attendanceTarget = 80) }

        fun snapshot() = runBlocking { listOf(db.habitDao().getAll(), db.habitCountDao().getAll(), db.courseDao().getAll(),
            db.timetableDao().getSlots(), db.timetableDao().getAttendance()).map { l -> l.map { it.toString() } } }
        val before = snapshot()
        val json = backup.export()
        assertTrue(json.contains("\"version\": 4"))
        habits.delete(water); study.deleteCourse(os)
        settings.update { com.lifetrack.app.data.prefs.AppSettings() }
        backup.import(json)
        assertEquals(before, snapshot())
        assertEquals(listOf("Pray", "Water"), db.habitDao().getAll().map { it.name })
        val s = settings.current()
        assertEquals(false, s.classReminders); assertEquals(20, s.classReminderLeadMinutes); assertEquals(false, s.attendancePrompts); assertEquals(80, s.attendanceTarget)
    }

    /** Gym rows as 1.3 left them (the gym screens were removed in 1.4, the data is kept). */
    private suspend fun seedOldGymData() {
        val g = db.gymDao()
        val day = g.insertDay(com.lifetrack.app.data.db.GymDayEntity(name = "Push", position = 0, category = com.lifetrack.app.data.db.WorkoutCategory.PUSH, notes = "Heavy"))
        g.insertExercise(com.lifetrack.app.data.db.GymExerciseEntity(dayId = day, name = "Bench press", position = 0, notes = "Pause"))
        val start = time.currentMillis() - 3_600_000
        val w = g.insertWorkout(com.lifetrack.app.data.db.WorkoutEntity(dayId = day, dayName = "Push", date = time.today(), startedAt = start, endedAt = start + 3_000_000))
        g.insertSets(listOf(com.lifetrack.app.data.db.WorkoutSetEntity(workoutId = w, exerciseName = "Bench press", exerciseOrder = 0, setIndex = 0, weight = 62.5, reps = 8, done = true)))
        db.libraryDao().insert(com.lifetrack.app.data.db.LibraryExerciseEntity(name = "Sled push", muscleGroup = com.lifetrack.app.data.db.MuscleGroup.LEGS, custom = true))
        db.measurementDao().insert(com.lifetrack.app.data.db.BodyMeasurementEntity(date = time.today(), weightKg = 71.2, chestCm = 98.0))
    }
}
