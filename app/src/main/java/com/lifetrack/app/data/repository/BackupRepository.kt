package com.lifetrack.app.data.repository

import androidx.room.withTransaction
import com.lifetrack.app.data.db.*
import com.lifetrack.app.data.db.CourseEntity
import com.lifetrack.app.data.db.GymDayEntity
import com.lifetrack.app.data.db.GymExerciseEntity
import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TrackerEntity
import com.lifetrack.app.data.db.TrackerEntryEntity
import com.lifetrack.app.data.db.WorkoutEntity
import com.lifetrack.app.data.db.WorkoutSetEntity
import com.lifetrack.app.data.db.DailyStatEntity
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskMissEntity
import com.lifetrack.app.data.prefs.AppSettings
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.prefs.ThemeMode
import com.lifetrack.app.domain.TimeSource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

data class BackupSummary(
    val habits: Int, val habitLogs: Int, val tasks: Int, val missedTasks: Int,
    val courses: Int = 0, val workouts: Int = 0, val trackers: Int = 0
)

class BackupException(message: String) : Exception(message)

/**
 * Exports everything (habits, full history, tasks, missed-task history, daily snapshots, settings) to a
 * single JSON document and restores it. Restoring replaces the current data in one transaction, so a
 * bad file never leaves the database half-imported.
 */
class BackupRepository(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val time: TimeSource
) {
    companion object {
        const val FORMAT = "lifetrack-backup"
        const val VERSION = 4
    }

    suspend fun export(): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("exportedAt", time.currentMillis())
        root.put("habits", JSONArray(db.habitDao().getAll().map { h ->
            JSONObject().apply {
                put("id", h.id); put("name", h.name); put("description", h.description)
                put("frequency", h.frequency.name); put("daysOfWeekMask", h.daysOfWeekMask); put("intervalDays", h.intervalDays)
                put("startDate", h.startDate.toString()); put("scheduleAnchor", h.scheduleAnchor.toString())
                put("reminderEnabled", h.reminderEnabled); putOpt("reminderMinutes", h.reminderMinutes)
                put("colorIndex", h.colorIndex); put("state", h.state.name); put("alarm", h.alarm)
                putOpt("evaluatedThrough", h.evaluatedThrough?.toString()); put("createdAt", h.createdAt)
                put("targetCount", h.targetCount); put("unit", h.unit); put("position", h.position)
            }
        }))
        root.put("habitLogs", JSONArray(db.habitLogDao().getAll().map { l ->
            JSONObject().apply {
                put("habitId", l.habitId); put("date", l.date.toString()); put("status", l.status.name)
                put("auto", l.auto); put("updatedAt", l.updatedAt)
            }
        }))
        root.put("tasks", JSONArray(db.taskDao().getAll().map { t ->
            JSONObject().apply {
                put("id", t.id); put("title", t.title); put("description", t.description); put("priority", t.priority.name)
                put("dueDate", t.dueDate.toString()); putOpt("dueMinutes", t.dueMinutes)
                put("reminderEnabled", t.reminderEnabled); putOpt("reminderMinutes", t.reminderMinutes)
                put("reminderDaysBefore", t.reminderDaysBefore); put("alarm", t.alarm); put("kind", t.kind.name)
                putOpt("courseId", t.courseId); putOpt("score", t.score); putOpt("maxScore", t.maxScore)
                put("completed", t.completed); putOpt("completedDate", t.completedDate?.toString()); putOpt("completedAt", t.completedAt)
                put("createdAt", t.createdAt)
                putOpt("topicId", t.topicId); putOpt("estimatedMinutes", t.estimatedMinutes); put("academicStatus", t.academicStatus.name)
                putOpt("assignedDate", t.assignedDate?.toString())
            }
        }))
        root.put("taskMisses", JSONArray(db.taskMissDao().getAll().map { m ->
            JSONObject().apply { put("taskId", m.taskId); put("date", m.date.toString()); put("createdAt", m.createdAt) }
        }))
        root.put("dailyStats", JSONArray(db.dailyStatDao().getAll().map { d ->
            JSONObject().apply {
                put("date", d.date.toString()); put("habitsCompleted", d.habitsCompleted); put("habitsMissed", d.habitsMissed)
                put("habitsSkipped", d.habitsSkipped); put("tasksCompleted", d.tasksCompleted); put("tasksMissed", d.tasksMissed)
                put("score", d.score); put("updatedAt", d.updatedAt)
            }
        }))
        root.put("courses", JSONArray(db.courseDao().getAll().map { c ->
            JSONObject().apply {
                put("id", c.id); put("name", c.name); put("code", c.code); put("instructor", c.instructor)
                put("creditHours", c.creditHours); put("colorIndex", c.colorIndex); put("weeklyGoalMinutes", c.weeklyGoalMinutes)
                put("archived", c.archived); put("createdAt", c.createdAt)
                put("description", c.description); put("semester", c.semester); putOpt("targetDate", c.targetDate?.toString())
                putOpt("gradePoints", c.gradePoints)
            }
        }))
        root.put("habitCounts", JSONArray(db.habitCountDao().getAll().map { x ->
            JSONObject().apply { put("habitId", x.habitId); put("date", x.date.toString()); put("count", x.count) }
        }))
        root.put("classSlots", JSONArray(db.timetableDao().getSlots().map { x ->
            JSONObject().apply {
                put("id", x.id); put("courseId", x.courseId); put("dayOfWeek", x.dayOfWeek); put("startMinutes", x.startMinutes)
                put("endMinutes", x.endMinutes); put("room", x.room); put("kind", x.kind.name)
            }
        }))
        root.put("attendance", JSONArray(db.timetableDao().getAttendance().map { x ->
            JSONObject().apply {
                put("id", x.id); put("courseId", x.courseId); put("date", x.date.toString()); put("startMinutes", x.startMinutes)
                put("status", x.status.name); put("updatedAt", x.updatedAt)
            }
        }))
        root.put("studySessions", JSONArray(db.studySessionDao().getAll().map { x ->
            JSONObject().apply {
                put("id", x.id); putOpt("courseId", x.courseId); put("date", x.date.toString()); put("startedAt", x.startedAt)
                put("minutes", x.minutes); put("note", x.note)
                putOpt("topicId", x.topicId); putOpt("taskId", x.taskId); put("breakMinutes", x.breakMinutes); put("pomodoros", x.pomodoros)
            }
        }))
        val gym = db.gymDao()
        root.put("gymDays", JSONArray(gym.getDays().map { d -> JSONObject().apply { put("id", d.id); put("name", d.name); put("position", d.position); put("rest", d.rest); put("category", d.category.name); put("notes", d.notes) } }))
        root.put("gymExercises", JSONArray(gym.getAllExercises().map { e ->
            JSONObject().apply {
                put("id", e.id); put("dayId", e.dayId); put("name", e.name); put("position", e.position); put("targetSets", e.targetSets)
                put("targetReps", e.targetReps); putOpt("targetWeight", e.targetWeight); put("restSeconds", e.restSeconds)
                put("notes", e.notes); putOpt("durationMinutes", e.durationMinutes)
            }
        }))
        root.put("workouts", JSONArray(gym.getWorkouts().map { w ->
            JSONObject().apply {
                put("id", w.id); putOpt("dayId", w.dayId); put("dayName", w.dayName); put("date", w.date.toString())
                put("startedAt", w.startedAt); putOpt("endedAt", w.endedAt); put("notes", w.notes); put("skipped", w.skipped)
            }
        }))
        root.put("workoutSets", JSONArray(gym.getAllSets().map { x ->
            JSONObject().apply {
                put("id", x.id); put("workoutId", x.workoutId); put("exerciseName", x.exerciseName); put("exerciseOrder", x.exerciseOrder)
                put("setIndex", x.setIndex); put("weight", x.weight); put("reps", x.reps); put("done", x.done); putOpt("doneAt", x.doneAt)
                put("restSeconds", x.restSeconds); put("durationSeconds", x.durationSeconds)
            }
        }))
        root.put("customExercises", JSONArray(db.libraryDao().getAll().filter { it.custom }.map { e ->
            JSONObject().apply {
                put("name", e.name); put("muscleGroup", e.muscleGroup.name); put("equipment", e.equipment); put("instructions", e.instructions)
                put("recommendedSets", e.recommendedSets); put("recommendedReps", e.recommendedReps)
            }
        }))
        root.put("measurements", JSONArray(db.measurementDao().getAll().map { m ->
            JSONObject().apply {
                put("id", m.id); put("date", m.date.toString()); putOpt("weightKg", m.weightKg); putOpt("heightCm", m.heightCm)
                putOpt("chestCm", m.chestCm); putOpt("waistCm", m.waistCm); putOpt("armCm", m.armCm); putOpt("thighCm", m.thighCm)
                putOpt("shoulderCm", m.shoulderCm); putOpt("bodyFatPercent", m.bodyFatPercent); put("note", m.note); put("createdAt", m.createdAt)
            }
        }))
        root.put("topics", JSONArray(db.topicDao().getAll().map { t ->
            JSONObject().apply {
                put("id", t.id); put("courseId", t.courseId); putOpt("parentId", t.parentId); put("level", t.level.name); put("title", t.title)
                put("status", t.status.name); put("notes", t.notes); put("position", t.position); putOpt("completedAt", t.completedAt); put("updatedAt", t.updatedAt)
            }
        }))
        root.put("examTopics", JSONArray(db.topicDao().getExamTopics().map { e ->
            JSONObject().apply { put("taskId", e.taskId); put("topicId", e.topicId); put("revised", e.revised); putOpt("revisedAt", e.revisedAt) }
        }))
        root.put("problems", JSONArray(db.problemDao().getAll().map { p ->
            JSONObject().apply {
                put("id", p.id); put("name", p.name); put("language", p.language); put("category", p.category); put("difficulty", p.difficulty.name)
                put("date", p.date.toString()); put("minutes", p.minutes); put("attempts", p.attempts); put("status", p.status.name)
                put("notes", p.notes); put("link", p.link); put("createdAt", p.createdAt)
            }
        }))
        root.put("trackers", JSONArray(db.trackerDao().getAll().map { t ->
            JSONObject().apply {
                put("id", t.id); put("name", t.name); put("unit", t.unit); putOpt("target", t.target); put("higherIsBetter", t.higherIsBetter)
                put("cumulative", t.cumulative); put("colorIndex", t.colorIndex); put("createdAt", t.createdAt)
            }
        }))
        root.put("trackerEntries", JSONArray(db.trackerDao().getAllEntries().map { e ->
            JSONObject().apply { put("id", e.id); put("trackerId", e.trackerId); put("date", e.date.toString()); put("value", e.value); put("note", e.note); put("createdAt", e.createdAt) }
        }))
        val s = settings.current()
        root.put("settings", JSONObject().apply {
            put("themeMode", s.themeMode.name); put("dynamicColor", s.dynamicColor)
            put("notificationsEnabled", s.notificationsEnabled); put("habitReminders", s.habitReminders)
            put("taskReminders", s.taskReminders); put("deadlineAlerts", s.deadlineAlerts); put("deadlineLeadMinutes", s.deadlineLeadMinutes)
            put("morningPlan", s.morningPlan); put("morningMinutes", s.morningMinutes); put("missedAlerts", s.missedAlerts)
            put("pendingReminder", s.pendingReminder); put("pendingMinutes", s.pendingMinutes)
            put("dailySummary", s.dailySummary); put("summaryMinutes", s.summaryMinutes)
            put("snoozeMinutes", s.snoozeMinutes); put("weightUnit", s.weightUnit); put("restTimerAlerts", s.restTimerAlerts)
            put("dailyStudyGoalMinutes", s.dailyStudyGoalMinutes); put("weeklyStudyGoalMinutes", s.weeklyStudyGoalMinutes)
            put("pomodoroFocus", s.pomodoroFocus); put("pomodoroShortBreak", s.pomodoroShortBreak); put("pomodoroLongBreak", s.pomodoroLongBreak)
            put("pomodoroLongEvery", s.pomodoroLongEvery); put("trainingDaysMask", s.trainingDaysMask); put("trainingScheduleSince", s.trainingScheduleSince)
            put("workoutReminder", s.workoutReminder); put("workoutReminderMinutes", s.workoutReminderMinutes); put("restDayNotice", s.restDayNotice)
            put("missedWorkoutAlerts", s.missedWorkoutAlerts); put("studyGoalReminder", s.studyGoalReminder); put("studyGoalReminderMinutes", s.studyGoalReminderMinutes)
            put("revisionReminders", s.revisionReminders); put("weekStart", s.weekStart); put("lengthUnit", s.lengthUnit)
            put("classReminders", s.classReminders); put("classReminderLeadMinutes", s.classReminderLeadMinutes)
            put("attendancePrompts", s.attendancePrompts); put("attendanceTarget", s.attendanceTarget)
        })
        return root.toString(2)
    }

    /** Parses and validates the whole file first, then replaces all data. */
    suspend fun import(json: String): BackupSummary {
        val parsed = try { parse(json) } catch (e: JSONException) {
            throw BackupException("This file isn't a valid LifeTrack backup.")
        } catch (e: IllegalArgumentException) {
            throw BackupException("This backup file is damaged: ${e.message}")
        } catch (e: java.time.DateTimeException) {
            throw BackupException("This backup file contains an invalid date.")
        }
        db.withTransaction {
            db.habitDao().deleteAll()
            db.taskDao().deleteAll()
            db.dailyStatDao().deleteAll()
            db.courseDao().deleteAll()
            db.studySessionDao().deleteAll()
            db.gymDao().deleteAllDays()
            db.gymDao().deleteAllWorkouts()
            db.trackerDao().deleteAll()
            db.measurementDao().deleteAll()
            db.problemDao().deleteAll()
            db.libraryDao().deleteAllCustom()
            db.courseDao().insertAll(parsed.courses)
            db.topicDao().insertAll(parsed.topics)
            db.studySessionDao().insertAll(parsed.sessions)
            db.gymDao().insertDays(parsed.gymDays)
            db.gymDao().insertExercises(parsed.gymExercises)
            db.gymDao().insertWorkouts(parsed.workouts)
            db.gymDao().insertSets(parsed.workoutSets)
            db.trackerDao().insertAll(parsed.trackers)
            db.trackerDao().insertEntries(parsed.trackerEntries)
            db.habitDao().insertAll(parsed.habits)
            db.habitLogDao().insertIgnore(parsed.logs)
            db.taskDao().insertAll(parsed.tasks)
            db.taskMissDao().insertIgnore(parsed.misses)
            db.dailyStatDao().upsert(parsed.stats)
            db.topicDao().insertExamTopics(parsed.examTopics)
            db.measurementDao().insertAll(parsed.measurements)
            db.problemDao().insertAll(parsed.problems)
            db.libraryDao().insertIgnore(parsed.customExercises)
            db.habitCountDao().insertAll(parsed.habitCounts)
            db.timetableDao().insertSlots(parsed.classSlots)
            db.timetableDao().insertAttendance(parsed.attendance)
        }
        parsed.settings?.let { restored ->
            settings.update { cur ->
                restored.copy(
                    permissionPromptShown = cur.permissionPromptShown,
                    driveSyncEnabled = cur.driveSyncEnabled, lastDriveSyncAt = cur.lastDriveSyncAt, lastFileBackupAt = cur.lastFileBackupAt,
                    studyTimerStartedAt = 0, studyTimerCourseId = 0, studyTimerState = "", reliabilityBannerDismissed = cur.reliabilityBannerDismissed
                )
            }
        }
        return BackupSummary(parsed.habits.size, parsed.logs.size, parsed.tasks.size, parsed.misses.size, parsed.courses.size, parsed.workouts.size, parsed.trackers.size)
    }

    private class Parsed(
        val habits: List<HabitEntity>, val logs: List<HabitLogEntity>, val tasks: List<TaskEntity>,
        val misses: List<TaskMissEntity>, val stats: List<DailyStatEntity>, val settings: AppSettings?,
        val courses: List<CourseEntity>, val sessions: List<StudySessionEntity>,
        val gymDays: List<GymDayEntity>, val gymExercises: List<GymExerciseEntity>,
        val workouts: List<WorkoutEntity>, val workoutSets: List<WorkoutSetEntity>,
        val trackers: List<TrackerEntity>, val trackerEntries: List<TrackerEntryEntity>,
        val topics: List<TopicEntity>, val examTopics: List<ExamTopicEntity>, val measurements: List<BodyMeasurementEntity>,
        val problems: List<ProgrammingProblemEntity>, val customExercises: List<LibraryExerciseEntity>,
        val habitCounts: List<HabitCountEntity>, val classSlots: List<ClassSlotEntity>, val attendance: List<AttendanceEntity>
    )
    private fun JSONObject.optDoubleOrNull(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null

    private fun JSONObject.optIntOrNull(k: String): Int? = if (has(k) && !isNull(k)) getInt(k) else null
    private fun JSONObject.optLongOrNull(k: String): Long? = if (has(k) && !isNull(k)) getLong(k) else null
    private fun JSONObject.optDate(k: String): LocalDate? = if (has(k) && !isNull(k)) LocalDate.parse(getString(k)) else null
    private inline fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T): List<T> =
        if (this == null) emptyList() else (0 until length()).map { f(getJSONObject(it)) }

    private fun parse(json: String): Parsed {
        val root = JSONObject(json)
        if (root.optString("format") != FORMAT) throw BackupException("This file isn't a LifeTrack backup.")
        if (root.optInt("version", 0) > VERSION) throw BackupException("This backup was made by a newer version of LifeTrack. Please update the app.")

        val habits = root.optJSONArray("habits").mapObjects { o ->
            HabitEntity(
                id = o.getLong("id"), name = o.getString("name"), description = o.optString("description", ""),
                frequency = Frequency.valueOf(o.getString("frequency")), daysOfWeekMask = o.optInt("daysOfWeekMask", HabitEntity.ALL_DAYS_MASK),
                intervalDays = o.optInt("intervalDays", 1), startDate = LocalDate.parse(o.getString("startDate")),
                scheduleAnchor = o.optDate("scheduleAnchor") ?: LocalDate.parse(o.getString("startDate")),
                reminderEnabled = o.optBoolean("reminderEnabled", false), reminderMinutes = o.optIntOrNull("reminderMinutes"),
                colorIndex = o.optInt("colorIndex", 0), state = HabitState.valueOf(o.optString("state", "ACTIVE")),
                alarm = o.optBoolean("alarm", false),
                evaluatedThrough = o.optDate("evaluatedThrough"), createdAt = o.optLong("createdAt", 0),
                targetCount = o.optInt("targetCount", 1).coerceAtLeast(1), unit = o.optString("unit", ""), position = o.optInt("position", 0)
            )
        }
        val habitIds = habits.map { it.id }.toSet()
        val logs = root.optJSONArray("habitLogs").mapObjects { o ->
            HabitLogEntity(o.getLong("habitId"), LocalDate.parse(o.getString("date")), LogStatus.valueOf(o.getString("status")), o.optBoolean("auto", false), o.optLong("updatedAt", 0))
        }.filter { it.habitId in habitIds }
        val tasks = root.optJSONArray("tasks").mapObjects { o ->
            TaskEntity(
                id = o.getLong("id"), title = o.getString("title"), description = o.optString("description", ""),
                priority = Priority.valueOf(o.optString("priority", "MEDIUM")), dueDate = LocalDate.parse(o.getString("dueDate")),
                dueMinutes = o.optIntOrNull("dueMinutes"), reminderEnabled = o.optBoolean("reminderEnabled", false),
                reminderMinutes = o.optIntOrNull("reminderMinutes"), completed = o.optBoolean("completed", false),
                reminderDaysBefore = o.optInt("reminderDaysBefore", 0), alarm = o.optBoolean("alarm", false),
                kind = runCatching { TaskKind.valueOf(o.optString("kind", "GENERAL")) }.getOrDefault(TaskKind.GENERAL),
                courseId = o.optLongOrNull("courseId"), score = o.optDoubleOrNull("score"), maxScore = o.optDoubleOrNull("maxScore"),
                completedDate = o.optDate("completedDate"), completedAt = o.optLongOrNull("completedAt"), createdAt = o.optLong("createdAt", 0),
                topicId = o.optLongOrNull("topicId"), estimatedMinutes = o.optIntOrNull("estimatedMinutes"),
                academicStatus = runCatching { AcademicStatus.valueOf(o.getString("academicStatus")) }
                    .getOrDefault(if (o.optBoolean("completed", false)) AcademicStatus.COMPLETED else AcademicStatus.NOT_STARTED),
                assignedDate = o.optDate("assignedDate")
            )
        }
        val taskIds = tasks.map { it.id }.toSet()
        val misses = root.optJSONArray("taskMisses").mapObjects { o ->
            TaskMissEntity(o.getLong("taskId"), LocalDate.parse(o.getString("date")), o.optLong("createdAt", 0))
        }.filter { it.taskId in taskIds }
        val stats = root.optJSONArray("dailyStats").mapObjects { o ->
            DailyStatEntity(
                LocalDate.parse(o.getString("date")), o.optInt("habitsCompleted"), o.optInt("habitsMissed"), o.optInt("habitsSkipped"),
                o.optInt("tasksCompleted"), o.optInt("tasksMissed"), o.optInt("score", -1), o.optLong("updatedAt", 0)
            )
        }
        val s = root.optJSONObject("settings")?.let { o ->
            val d = AppSettings()
            AppSettings(
                themeMode = runCatching { ThemeMode.valueOf(o.optString("themeMode")) }.getOrDefault(d.themeMode),
                dynamicColor = o.optBoolean("dynamicColor", d.dynamicColor),
                notificationsEnabled = o.optBoolean("notificationsEnabled", d.notificationsEnabled),
                habitReminders = o.optBoolean("habitReminders", d.habitReminders),
                taskReminders = o.optBoolean("taskReminders", d.taskReminders),
                deadlineAlerts = o.optBoolean("deadlineAlerts", d.deadlineAlerts),
                deadlineLeadMinutes = o.optInt("deadlineLeadMinutes", d.deadlineLeadMinutes),
                morningPlan = o.optBoolean("morningPlan", d.morningPlan),
                morningMinutes = o.optInt("morningMinutes", d.morningMinutes),
                missedAlerts = o.optBoolean("missedAlerts", d.missedAlerts),
                pendingReminder = o.optBoolean("pendingReminder", d.pendingReminder),
                pendingMinutes = o.optInt("pendingMinutes", d.pendingMinutes),
                dailySummary = o.optBoolean("dailySummary", d.dailySummary),
                summaryMinutes = o.optInt("summaryMinutes", d.summaryMinutes),
                snoozeMinutes = o.optInt("snoozeMinutes", d.snoozeMinutes),
                weightUnit = o.optString("weightUnit", d.weightUnit),
                restTimerAlerts = o.optBoolean("restTimerAlerts", d.restTimerAlerts),
                dailyStudyGoalMinutes = o.optInt("dailyStudyGoalMinutes", d.dailyStudyGoalMinutes),
                weeklyStudyGoalMinutes = o.optInt("weeklyStudyGoalMinutes", d.weeklyStudyGoalMinutes),
                pomodoroFocus = o.optInt("pomodoroFocus", d.pomodoroFocus), pomodoroShortBreak = o.optInt("pomodoroShortBreak", d.pomodoroShortBreak),
                pomodoroLongBreak = o.optInt("pomodoroLongBreak", d.pomodoroLongBreak), pomodoroLongEvery = o.optInt("pomodoroLongEvery", d.pomodoroLongEvery),
                trainingDaysMask = o.optInt("trainingDaysMask", d.trainingDaysMask), trainingScheduleSince = o.optLong("trainingScheduleSince", d.trainingScheduleSince),
                workoutReminder = o.optBoolean("workoutReminder", d.workoutReminder), workoutReminderMinutes = o.optInt("workoutReminderMinutes", d.workoutReminderMinutes),
                restDayNotice = o.optBoolean("restDayNotice", d.restDayNotice), missedWorkoutAlerts = o.optBoolean("missedWorkoutAlerts", d.missedWorkoutAlerts),
                studyGoalReminder = o.optBoolean("studyGoalReminder", d.studyGoalReminder), studyGoalReminderMinutes = o.optInt("studyGoalReminderMinutes", d.studyGoalReminderMinutes),
                revisionReminders = o.optBoolean("revisionReminders", d.revisionReminders), weekStart = o.optString("weekStart", d.weekStart),
                lengthUnit = o.optString("lengthUnit", d.lengthUnit),
                classReminders = o.optBoolean("classReminders", d.classReminders), classReminderLeadMinutes = o.optInt("classReminderLeadMinutes", d.classReminderLeadMinutes),
                attendancePrompts = o.optBoolean("attendancePrompts", d.attendancePrompts), attendanceTarget = o.optInt("attendanceTarget", d.attendanceTarget)
            )
        }
        val courses = root.optJSONArray("courses").mapObjects { o ->
            CourseEntity(
                id = o.getLong("id"), name = o.getString("name"), code = o.optString("code", ""), instructor = o.optString("instructor", ""),
                creditHours = o.optInt("creditHours", 3), colorIndex = o.optInt("colorIndex", 0), weeklyGoalMinutes = o.optInt("weeklyGoalMinutes", 0),
                archived = o.optBoolean("archived", false), createdAt = o.optLong("createdAt", 0),
                description = o.optString("description", ""), semester = o.optString("semester", ""), targetDate = o.optDate("targetDate"),
                gradePoints = o.optDoubleOrNull("gradePoints")?.takeIf { it in 0.0..4.0 }
            )
        }
        val courseIds = courses.map { it.id }.toSet()
        val habitCounts = root.optJSONArray("habitCounts").mapObjects { o ->
            HabitCountEntity(o.getLong("habitId"), LocalDate.parse(o.getString("date")), o.getInt("count"))
        }.filter { it.habitId in habitIds }
        val classSlots = root.optJSONArray("classSlots").mapObjects { o ->
            ClassSlotEntity(
                id = o.getLong("id"), courseId = o.getLong("courseId"), dayOfWeek = o.getInt("dayOfWeek"), startMinutes = o.getInt("startMinutes"),
                endMinutes = o.getInt("endMinutes"), room = o.optString("room", ""), kind = runCatching { ClassKind.valueOf(o.getString("kind")) }.getOrDefault(ClassKind.LECTURE)
            )
        }.filter { it.courseId in courseIds }
        val attendance = root.optJSONArray("attendance").mapObjects { o ->
            AttendanceEntity(
                id = o.getLong("id"), courseId = o.getLong("courseId"), date = LocalDate.parse(o.getString("date")), startMinutes = o.getInt("startMinutes"),
                status = AttendanceStatus.valueOf(o.getString("status")), updatedAt = o.optLong("updatedAt", 0)
            )
        }.filter { it.courseId in courseIds }
        val rawTopics = root.optJSONArray("topics").mapObjects { o ->
            TopicEntity(
                id = o.getLong("id"), courseId = o.getLong("courseId"), parentId = o.optLongOrNull("parentId"),
                level = TopicLevel.valueOf(o.optString("level", "TOPIC")), title = o.getString("title"),
                status = TopicStatus.valueOf(o.optString("status", "NOT_STARTED")), notes = o.optString("notes", ""), position = o.optInt("position"),
                completedAt = o.optLongOrNull("completedAt"), updatedAt = o.optLong("updatedAt", 0)
            )
        }.filter { it.courseId in courseIds }
        val rawTopicIds = rawTopics.map { it.id }.toSet()
        val topics = rawTopics.map { if (it.parentId != null && it.parentId !in rawTopicIds) it.copy(parentId = null) else it }
        val topicIds = topics.map { it.id }.toSet()
        val fixedTasks = tasks.map {
            var t = it
            if (t.courseId != null && t.courseId !in courseIds) t = t.copy(courseId = null)
            if (t.topicId != null && t.topicId !in topicIds) t = t.copy(topicId = null)
            t
        }
        val fixedTaskIds = fixedTasks.map { it.id }.toSet()
        val examTopics = root.optJSONArray("examTopics").mapObjects { o ->
            ExamTopicEntity(o.getLong("taskId"), o.getLong("topicId"), o.optBoolean("revised", false), o.optLongOrNull("revisedAt"))
        }.filter { it.taskId in fixedTaskIds && it.topicId in topicIds }
        val measurements = root.optJSONArray("measurements").mapObjects { o ->
            BodyMeasurementEntity(
                id = o.getLong("id"), date = LocalDate.parse(o.getString("date")), weightKg = o.optDoubleOrNull("weightKg"), heightCm = o.optDoubleOrNull("heightCm"),
                chestCm = o.optDoubleOrNull("chestCm"), waistCm = o.optDoubleOrNull("waistCm"), armCm = o.optDoubleOrNull("armCm"), thighCm = o.optDoubleOrNull("thighCm"),
                shoulderCm = o.optDoubleOrNull("shoulderCm"), bodyFatPercent = o.optDoubleOrNull("bodyFatPercent"), note = o.optString("note", ""), createdAt = o.optLong("createdAt", 0)
            )
        }
        val problems = root.optJSONArray("problems").mapObjects { o ->
            ProgrammingProblemEntity(
                id = o.getLong("id"), name = o.getString("name"), language = o.getString("language"), category = o.getString("category"),
                difficulty = ProblemDifficulty.valueOf(o.optString("difficulty", "MEDIUM")), date = LocalDate.parse(o.getString("date")),
                minutes = o.optInt("minutes"), attempts = o.optInt("attempts", 1), status = ProblemStatus.valueOf(o.optString("status", "SOLVED")),
                notes = o.optString("notes", ""), link = o.optString("link", ""), createdAt = o.optLong("createdAt", 0)
            )
        }
        val customExercises = root.optJSONArray("customExercises").mapObjects { o ->
            LibraryExerciseEntity(
                name = o.getString("name"), muscleGroup = MuscleGroup.valueOf(o.getString("muscleGroup")), equipment = o.optString("equipment", ""),
                instructions = o.optString("instructions", ""), recommendedSets = o.optInt("recommendedSets", 3), recommendedReps = o.optString("recommendedReps", "8-12"), custom = true
            )
        }
        val sessions = root.optJSONArray("studySessions").mapObjects { o ->
            StudySessionEntity(
                id = o.getLong("id"), courseId = o.optLongOrNull("courseId")?.takeIf { it in courseIds }, date = LocalDate.parse(o.getString("date")),
                startedAt = o.optLong("startedAt", 0), minutes = o.getInt("minutes"), note = o.optString("note", ""),
                topicId = o.optLongOrNull("topicId")?.takeIf { it in topicIds }, taskId = o.optLongOrNull("taskId")?.takeIf { it in fixedTaskIds },
                breakMinutes = o.optInt("breakMinutes", 0), pomodoros = o.optInt("pomodoros", 0)
            )
        }
        val gymDays = root.optJSONArray("gymDays").mapObjects { o -> GymDayEntity(
                o.getLong("id"), o.getString("name"), o.optInt("position"), o.optBoolean("rest", false),
                runCatching { WorkoutCategory.valueOf(o.getString("category")) }.getOrDefault(WorkoutCategory.CUSTOM), o.optString("notes", "")
            ) }
        val dayIds = gymDays.map { it.id }.toSet()
        val gymExercises = root.optJSONArray("gymExercises").mapObjects { o ->
            GymExerciseEntity(
                id = o.getLong("id"), dayId = o.getLong("dayId"), name = o.getString("name"), position = o.optInt("position"),
                targetSets = o.optInt("targetSets", 3), targetReps = o.optInt("targetReps", 10), targetWeight = o.optDoubleOrNull("targetWeight"),
                restSeconds = o.optInt("restSeconds", 90), notes = o.optString("notes", ""), durationMinutes = o.optIntOrNull("durationMinutes")
            )
        }.filter { it.dayId in dayIds }
        val workouts = root.optJSONArray("workouts").mapObjects { o ->
            WorkoutEntity(
                id = o.getLong("id"), dayId = o.optLongOrNull("dayId"), dayName = o.optString("dayName", "Workout"),
                date = LocalDate.parse(o.getString("date")), startedAt = o.getLong("startedAt"), endedAt = o.optLongOrNull("endedAt"),
                notes = o.optString("notes", ""), skipped = o.optBoolean("skipped", false)
            )
        }
        val workoutIds = workouts.map { it.id }.toSet()
        val workoutSets = root.optJSONArray("workoutSets").mapObjects { o ->
            WorkoutSetEntity(
                id = o.getLong("id"), workoutId = o.getLong("workoutId"), exerciseName = o.getString("exerciseName"),
                exerciseOrder = o.optInt("exerciseOrder"), setIndex = o.optInt("setIndex"), weight = o.optDouble("weight", 0.0),
                reps = o.optInt("reps"), done = o.optBoolean("done", false), doneAt = o.optLongOrNull("doneAt"), restSeconds = o.optInt("restSeconds", 90),
                durationSeconds = o.optInt("durationSeconds", 0)
            )
        }.filter { it.workoutId in workoutIds }
        val trackers = root.optJSONArray("trackers").mapObjects { o ->
            TrackerEntity(
                id = o.getLong("id"), name = o.getString("name"), unit = o.optString("unit", ""), target = o.optDoubleOrNull("target"),
                higherIsBetter = o.optBoolean("higherIsBetter", true), cumulative = o.optBoolean("cumulative", false),
                colorIndex = o.optInt("colorIndex", 0), createdAt = o.optLong("createdAt", 0)
            )
        }
        val trackerIds = trackers.map { it.id }.toSet()
        val trackerEntries = root.optJSONArray("trackerEntries").mapObjects { o ->
            TrackerEntryEntity(o.getLong("id"), o.getLong("trackerId"), LocalDate.parse(o.getString("date")), o.getDouble("value"), o.optString("note", ""), o.optLong("createdAt", 0))
        }.filter { it.trackerId in trackerIds }
        return Parsed(
            habits, logs, fixedTasks, misses, stats, s, courses, sessions, gymDays, gymExercises, workouts, workoutSets, trackers, trackerEntries,
            topics, examTopics, measurements, problems, customExercises, habitCounts, classSlots, attendance
        )
    }
}
