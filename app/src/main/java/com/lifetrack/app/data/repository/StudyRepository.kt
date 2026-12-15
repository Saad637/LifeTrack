package com.lifetrack.app.data.repository

import androidx.room.withTransaction
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.CourseEntity
import com.lifetrack.app.data.db.ExamTopicEntity
import com.lifetrack.app.data.db.ProblemDifficulty
import com.lifetrack.app.data.db.ProblemStatus
import com.lifetrack.app.data.db.ProgrammingProblemEntity
import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TopicEntity
import com.lifetrack.app.data.db.TopicLevel
import com.lifetrack.app.data.db.TopicStatus
import com.lifetrack.app.data.prefs.AppSettings
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.domain.PomodoroConfig
import com.lifetrack.app.domain.StudyTimerState
import com.lifetrack.app.domain.TimeSource
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

data class CourseInput(
    val name: String,
    val code: String = "",
    val instructor: String = "",
    val creditHours: Int = 3,
    val colorIndex: Int = 0,
    val weeklyGoalMinutes: Int = 0,
    val description: String = "",
    val semester: String = "",
    val targetDate: LocalDate? = null
)

data class ProblemInput(
    val name: String,
    val language: String,
    val category: String,
    val difficulty: ProblemDifficulty = ProblemDifficulty.MEDIUM,
    val date: LocalDate,
    val minutes: Int = 0,
    val attempts: Int = 1,
    val status: ProblemStatus = ProblemStatus.SOLVED,
    val notes: String = "",
    val link: String = ""
)

/** Called whenever the study timer changes, so reminders (Pomodoro phase ends) can follow it. */
fun interface TimerListener {
    suspend fun timerChanged(state: StudyTimerState?, settings: AppSettings)
}

/**
 * Subjects (courses), syllabus topics, study sessions, the study timer, exam topics and programming
 * practice. Assignments, quizzes, exams and study tasks are tasks with a course and a kind.
 */
class StudyRepository(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val time: TimeSource,
    var timerListener: TimerListener? = null
) {
    private val courseDao = db.courseDao()
    private val sessionDao = db.studySessionDao()
    private val topicDao = db.topicDao()
    private val problemDao = db.problemDao()

    val courses: Flow<List<CourseEntity>> = courseDao.observeAll()
    val sessions: Flow<List<StudySessionEntity>> = sessionDao.observeAll()
    val topics: Flow<List<TopicEntity>> = topicDao.observeAll()
    val examTopics: Flow<List<ExamTopicEntity>> = topicDao.observeExamTopics()
    val problems: Flow<List<ProgrammingProblemEntity>> = problemDao.observeAll()
    fun course(id: Long) = courseDao.observe(id)

    // ------------------------------------------------------------ subjects

    private fun validate(input: CourseInput) {
        val name = input.name.trim()
        if (name.isEmpty()) throw ValidationException("Please enter a subject name")
        if (name.length > 80) throw ValidationException("Subject name must be 80 characters or fewer")
        if (input.code.length > 20) throw ValidationException("Course code must be 20 characters or fewer")
        if (input.creditHours !in 0..10) throw ValidationException("Credit hours must be between 0 and 10")
        if (input.weeklyGoalMinutes !in 0..(7 * 24 * 60)) throw ValidationException("Weekly target is too large")
        if (input.description.length > 500) throw ValidationException("Description must be 500 characters or fewer")
        if (input.semester.length > 40) throw ValidationException("Semester must be 40 characters or fewer")
    }

    private suspend fun checkDuplicate(name: String, exceptId: Long = -1) {
        if (courseDao.getAll().any { it.id != exceptId && !it.archived && it.name.equals(name.trim(), ignoreCase = true) })
            throw ValidationException("You already have a subject called \"${name.trim()}\"")
    }

    suspend fun addCourse(input: CourseInput): Long {
        validate(input)
        checkDuplicate(input.name)
        return courseDao.insert(
            CourseEntity(
                name = input.name.trim(), code = input.code.trim(), instructor = input.instructor.trim(),
                creditHours = input.creditHours, colorIndex = input.colorIndex, weeklyGoalMinutes = input.weeklyGoalMinutes,
                description = input.description.trim(), semester = input.semester.trim(), targetDate = input.targetDate,
                createdAt = time.currentMillis()
            )
        )
    }

    suspend fun updateCourse(id: Long, input: CourseInput) {
        validate(input)
        checkDuplicate(input.name, id)
        val old = courseDao.get(id) ?: throw ValidationException("Subject no longer exists")
        courseDao.update(
            old.copy(
                name = input.name.trim(), code = input.code.trim(), instructor = input.instructor.trim(),
                creditHours = input.creditHours, colorIndex = input.colorIndex, weeklyGoalMinutes = input.weeklyGoalMinutes,
                description = input.description.trim(), semester = input.semester.trim(), targetDate = input.targetDate
            )
        )
    }

    /** Sets the subject's grade points (0.0–4.0) for GPA/CGPA; null clears it. */
    suspend fun setGrade(id: Long, points: Double?) {
        if (points != null && points !in 0.0..4.0) throw ValidationException("Grade points must be between 0.0 and 4.0")
        courseDao.get(id)?.let { courseDao.update(it.copy(gradePoints = points)) }
    }

    suspend fun setArchived(id: Long, archived: Boolean) {
        courseDao.get(id)?.let { courseDao.update(it.copy(archived = archived)) }
    }

    /** Deletes the subject and its syllabus. Its assignments/exams and study time are kept, just without a subject. */
    suspend fun deleteCourse(id: Long) {
        db.withTransaction {
            db.taskDao().detachCourse(id)
            sessionDao.detachCourse(id)
            courseDao.delete(id) // topics and their exam links cascade
        }
        timerState()?.let { if (it.courseId == id) saveTimer(it.copy(courseId = null, topicId = null)) }
    }

    // ------------------------------------------------------------ syllabus

    /** Adds a unit, chapter, topic or subtopic. Titles must be unique under the same parent. */
    suspend fun addTopic(courseId: Long, title: String, level: TopicLevel, parentId: Long? = null): Long {
        val t = title.trim()
        if (t.isEmpty()) throw ValidationException("Please enter a title")
        if (t.length > 120) throw ValidationException("Title must be 120 characters or fewer")
        courseDao.get(courseId) ?: throw ValidationException("Subject no longer exists")
        val siblings = topicDao.forCourse(courseId).filter { it.parentId == parentId }
        if (parentId != null && topicDao.get(parentId)?.courseId != courseId) throw ValidationException("Parent not found")
        if (siblings.any { it.title.equals(t, ignoreCase = true) }) throw ValidationException("\"$t\" already exists here")
        val pos = (siblings.maxOfOrNull { it.position } ?: -1) + 1
        return topicDao.insert(TopicEntity(courseId = courseId, parentId = parentId, level = level, title = t, position = pos, updatedAt = time.currentMillis()))
    }

    suspend fun renameTopic(id: Long, title: String) {
        val t = title.trim()
        if (t.isEmpty()) throw ValidationException("Please enter a title")
        val old = topicDao.get(id) ?: return
        if (topicDao.forCourse(old.courseId).any { it.id != id && it.parentId == old.parentId && it.title.equals(t, ignoreCase = true) })
            throw ValidationException("\"$t\" already exists here")
        topicDao.update(old.copy(title = t.take(120), updatedAt = time.currentMillis()))
    }

    suspend fun setTopicStatus(id: Long, status: TopicStatus) {
        val old = topicDao.get(id) ?: return
        val now = time.currentMillis()
        topicDao.update(old.copy(status = status, completedAt = if (status == TopicStatus.COMPLETED) old.completedAt ?: now else null, updatedAt = now))
    }

    suspend fun setTopicNotes(id: Long, notes: String) {
        val old = topicDao.get(id) ?: return
        topicDao.update(old.copy(notes = notes.trim().take(2000), updatedAt = time.currentMillis()))
    }

    /** Deletes a topic and everything under it. Tasks/sessions linked to them are kept without a topic. */
    suspend fun deleteTopic(id: Long) = db.withTransaction {
        val t = topicDao.get(id) ?: return@withTransaction
        val all = topicDao.forCourse(t.courseId)
        val ids = mutableListOf(id)
        var i = 0
        while (i < ids.size) { ids += all.filter { it.parentId == ids[i] }.map { it.id }; i++ }
        topicDao.detachTasks(ids)
        topicDao.detachSessions(ids)
        topicDao.deleteAll(ids)
    }

    suspend fun moveTopic(id: Long, delta: Int) = db.withTransaction {
        val t = topicDao.get(id) ?: return@withTransaction
        val list = topicDao.forCourse(t.courseId).filter { it.parentId == t.parentId }.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return@withTransaction
        list.add(j, list.removeAt(i))
        list.forEachIndexed { k, x -> if (x.position != k) topicDao.update(x.copy(position = k)) }
    }

    // ------------------------------------------------------------ exam preparation

    /** Sets which syllabus topics an exam covers (keeps "revised" for topics that stay). */
    suspend fun setExamTopics(taskId: Long, topicIds: Set<Long>) = db.withTransaction {
        val existing = topicDao.examTopics(taskId)
        existing.filter { it.topicId !in topicIds }.forEach { topicDao.deleteExamTopic(taskId, it.topicId) }
        val have = existing.map { it.topicId }.toSet()
        topicDao.insertExamTopics(topicIds.filter { it !in have }.map { ExamTopicEntity(taskId, it) })
    }

    suspend fun setRevised(taskId: Long, topicId: Long, revised: Boolean) {
        val e = topicDao.examTopics(taskId).firstOrNull { it.topicId == topicId } ?: return
        topicDao.updateExamTopic(e.copy(revised = revised, revisedAt = if (revised) time.currentMillis() else null))
    }

    // ------------------------------------------------------------ programming practice

    private fun validate(p: ProblemInput) {
        if (p.name.isBlank()) throw ValidationException("Please enter the problem name")
        if (p.name.trim().length > 120) throw ValidationException("Problem name must be 120 characters or fewer")
        if (p.language.isBlank()) throw ValidationException("Please choose a language")
        if (p.category.isBlank()) throw ValidationException("Please choose a category")
        if (p.minutes !in 0..(16 * 60)) throw ValidationException("Time spent must be between 0 and 16 hours")
        if (p.attempts !in 1..999) throw ValidationException("Attempts must be between 1 and 999")
        if (p.date.isAfter(time.today())) throw ValidationException("Date can't be in the future")
    }

    /** Adds a practice problem. The same problem in the same language on the same day is a duplicate. */
    suspend fun addProblem(p: ProblemInput): Long {
        validate(p)
        if (problemDao.find(p.name.trim(), p.language.trim(), p.date) != null)
            throw ValidationException("You already logged \"${p.name.trim()}\" in ${p.language.trim()} on this day")
        return problemDao.insert(p.toEntity(0, time.currentMillis()))
    }

    suspend fun updateProblem(id: Long, p: ProblemInput) {
        validate(p)
        val old = problemDao.get(id) ?: throw ValidationException("Problem no longer exists")
        problemDao.find(p.name.trim(), p.language.trim(), p.date)?.let { if (it.id != id) throw ValidationException("That problem is already logged for this day") }
        problemDao.update(p.toEntity(id, old.createdAt))
    }

    suspend fun deleteProblem(id: Long) = problemDao.delete(id)

    private fun ProblemInput.toEntity(id: Long, created: Long) = ProgrammingProblemEntity(
        id = id, name = name.trim(), language = language.trim().take(30), category = category.trim().take(40), difficulty = difficulty,
        date = date, minutes = minutes, attempts = attempts, status = status, notes = notes.trim().take(1000), link = link.trim().take(300), createdAt = created
    )

    // ------------------------------------------------------------ study timer

    fun pomodoroConfig(s: AppSettings) = PomodoroConfig.minutes(s.pomodoroFocus, s.pomodoroShortBreak, s.pomodoroLongBreak, s.pomodoroLongEvery)

    /** The running timer (with Pomodoro phases brought up to date), or null when none is running. */
    fun timerState(s: AppSettings, now: Long = time.currentMillis()): StudyTimerState? {
        if (s.studyTimerStartedAt <= 0) return null
        val st = StudyTimerState.fromJson(s.studyTimerState)
            // A timer started by version 1.2 (no saved details): plain focus time since it started.
            ?: StudyTimerState(startedAt = s.studyTimerStartedAt, courseId = s.studyTimerCourseId.takeIf { it > 0 })
        return st.normalize(now, pomodoroConfig(s))
    }

    suspend fun timerState(): StudyTimerState? = timerState(settings.current())

    private suspend fun saveTimer(st: StudyTimerState?) {
        settings.update {
            if (st == null) it.copy(studyTimerStartedAt = 0, studyTimerCourseId = 0, studyTimerState = "")
            else it.copy(studyTimerStartedAt = st.startedAt, studyTimerCourseId = st.courseId ?: 0, studyTimerState = st.toJson())
        }
        timerListener?.timerChanged(st, settings.current())
    }

    /** Starts the study timer. Its state is saved, so it keeps running if the app is closed. */
    suspend fun startTimer(courseId: Long?, topicId: Long? = null, taskId: Long? = null, pomodoro: Boolean = false) {
        if (timerState() != null) throw ValidationException("A study timer is already running")
        saveTimer(StudyTimerState(startedAt = time.currentMillis(), courseId = courseId, topicId = topicId, taskId = taskId, pomodoro = pomodoro))
    }

    /** Saves the up-to-date state (after Pomodoro phase changes) without changing anything else. */
    suspend fun refreshTimer() { timerState()?.let { saveTimer(it) } }

    suspend fun pauseTimer() { timerState()?.let { saveTimer(it.pause(time.currentMillis())) } }
    suspend fun resumeTimer() { timerState()?.let { saveTimer(it.resume(time.currentMillis())) } }
    suspend fun startBreak(long: Boolean = false) { timerState()?.let { saveTimer(it.resume(time.currentMillis()).startBreak(time.currentMillis(), long)) } }
    suspend fun endBreak() { timerState()?.let { saveTimer(it.endBreak(time.currentMillis())) } }

    /** Changes the subject / topic / task of the running timer. */
    suspend fun retargetTimer(courseId: Long?, topicId: Long?, taskId: Long?) {
        timerState()?.let { saveTimer(it.copy(courseId = courseId, topicId = topicId, taskId = taskId)) }
    }

    suspend fun cancelTimer() = saveTimer(null)

    /**
     * Stops the timer and saves the session if at least one minute of focus was recorded. Only focus
     * time is study time; pauses are dropped and breaks are saved separately. Returns focus minutes.
     */
    suspend fun stopTimer(note: String = ""): Int {
        val st = timerState() ?: return 0
        val now = time.currentMillis()
        val minutes = (st.focusAt(now) / 60_000).toInt().coerceIn(0, 16 * 60)
        if (minutes >= 1) {
            val start = Instant.ofEpochMilli(st.startedAt).atZone(time.zone()).toLocalDate()
            sessionDao.insert(
                StudySessionEntity(
                    courseId = st.courseId?.takeIf { courseDao.get(it) != null },
                    topicId = st.topicId?.takeIf { topicDao.get(it) != null },
                    taskId = st.taskId?.takeIf { db.taskDao().get(it) != null },
                    date = start, startedAt = st.startedAt, minutes = minutes, note = note.trim().take(500),
                    breakMinutes = (st.breakAt(now) / 60_000).toInt().coerceIn(0, 16 * 60), pomodoros = st.pomodoros
                )
            )
        }
        saveTimer(null)
        return minutes
    }

    /** Adds study time manually (e.g. time studied away from the phone). */
    suspend fun logSession(
        courseId: Long?, date: LocalDate, minutes: Int, note: String = "",
        topicId: Long? = null, taskId: Long? = null, breakMinutes: Int = 0
    ): Long {
        if (minutes !in 1..(16 * 60)) throw ValidationException("Enter between 1 minute and 16 hours")
        if (breakMinutes !in 0..(16 * 60)) throw ValidationException("Break time is too long")
        if (date.isAfter(time.today())) throw ValidationException("Can't log study time in the future")
        val logged = sessionDao.getAll().filter { it.date == date }.sumOf { it.minutes }
        if (logged + minutes > 24 * 60) throw ValidationException("That would be more than 24 hours of study on one day")
        val start = date.atStartOfDay(time.zone()).toInstant().toEpochMilli()
        return sessionDao.insert(
            StudySessionEntity(
                courseId = courseId, topicId = topicId, taskId = taskId, date = date, startedAt = start, minutes = minutes,
                note = note.trim().take(500), breakMinutes = breakMinutes
            )
        )
    }

    suspend fun deleteSession(id: Long) = sessionDao.delete(id)
}
