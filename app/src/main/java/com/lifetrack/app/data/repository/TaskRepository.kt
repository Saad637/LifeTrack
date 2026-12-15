package com.lifetrack.app.data.repository

import com.lifetrack.app.data.db.AcademicStatus
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TaskMissEntity
import com.lifetrack.app.domain.TimeSource
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

data class TaskInput(
    val title: String,
    val description: String = "",
    val priority: Priority = Priority.MEDIUM,
    val dueDate: LocalDate,
    val dueMinutes: Int? = null,
    val reminderEnabled: Boolean = false,
    val reminderMinutes: Int? = null,
    val reminderDaysBefore: Int = 0,
    val alarm: Boolean = false,
    val kind: TaskKind = TaskKind.GENERAL,
    val courseId: Long? = null,
    val score: Double? = null,
    val maxScore: Double? = null,
    val topicId: Long? = null,
    val estimatedMinutes: Int? = null,
    val academicStatus: AcademicStatus? = null,
    val assignedDate: LocalDate? = null
)

class TaskRepository(
    private val db: AppDatabase,
    private val time: TimeSource,
    private val reminders: ReminderSync
) {
    private val taskDao = db.taskDao()
    private val missDao = db.taskMissDao()

    val tasks: Flow<List<TaskEntity>> = taskDao.observeAll()
    val misses: Flow<List<TaskMissEntity>> = missDao.observeAll()

    fun task(id: Long): Flow<TaskEntity?> = taskDao.observe(id)
    fun tasksInRange(from: LocalDate, to: LocalDate) = taskDao.observeRange(from, to)
    fun missesInRange(from: LocalDate, to: LocalDate) = missDao.observeRange(from, to)

    suspend fun get(id: Long) = taskDao.get(id)

    fun validate(input: TaskInput, isNew: Boolean) {
        val title = input.title.trim()
        if (title.isEmpty()) throw ValidationException("Please enter a task title")
        if (title.length > 120) throw ValidationException("Title must be 120 characters or fewer")
        if (input.description.length > 1000) throw ValidationException("Description must be 1000 characters or fewer")
        if (isNew && input.dueDate.isBefore(time.today())) throw ValidationException("Due date can't be in the past")
        if (input.dueMinutes != null && input.dueMinutes !in 0..1439) throw ValidationException("Invalid due time")
        if (input.reminderEnabled && (input.reminderMinutes == null || input.reminderMinutes !in 0..1439))
            throw ValidationException("Choose a reminder time")
        if (input.reminderDaysBefore !in 0..30) throw ValidationException("Reminder can be at most 30 days before")
        if (input.score != null && input.score < 0) throw ValidationException("Marks can't be negative")
        if (input.maxScore != null && input.maxScore <= 0) throw ValidationException("Total marks must be more than 0")
        if (input.score != null && input.maxScore != null && input.score > input.maxScore)
            throw ValidationException("Marks obtained can't be more than total marks")
        if (input.estimatedMinutes != null && input.estimatedMinutes !in 1..(24 * 60 * 7)) throw ValidationException("Estimated time must be between 1 minute and 7 days")
        if (input.assignedDate != null && input.assignedDate.isAfter(input.dueDate)) throw ValidationException("Assigned date can't be after the deadline")
    }

    suspend fun add(input: TaskInput): Long {
        validate(input, isNew = true)
        val task = TaskEntity(
            title = input.title.trim(),
            description = input.description.trim(),
            priority = input.priority,
            dueDate = input.dueDate,
            dueMinutes = input.dueMinutes,
            reminderEnabled = input.reminderEnabled,
            reminderMinutes = input.reminderMinutes,
            reminderDaysBefore = input.reminderDaysBefore,
            alarm = input.alarm,
            kind = input.kind,
            courseId = input.courseId,
            score = input.score,
            maxScore = input.maxScore,
            topicId = input.topicId,
            estimatedMinutes = input.estimatedMinutes,
            academicStatus = input.academicStatus ?: AcademicStatus.NOT_STARTED,
            assignedDate = input.assignedDate,
            createdAt = time.currentMillis()
        ).let { t -> if (t.academicStatus.done) t.copy(completed = true, completedDate = time.today(), completedAt = time.currentMillis()) else t }
        val id = taskDao.insert(task)
        reminders.taskChanged(task.copy(id = id))
        return id
    }

    suspend fun update(id: Long, input: TaskInput) {
        val old = taskDao.get(id) ?: throw ValidationException("Task no longer exists")
        // Editing an old task may keep its past due date, but moving it to another past date is not allowed.
        validate(input, isNew = input.dueDate != old.dueDate)
        val updated = old.copy(
            title = input.title.trim(),
            description = input.description.trim(),
            priority = input.priority,
            dueDate = input.dueDate,
            dueMinutes = input.dueMinutes,
            reminderEnabled = input.reminderEnabled,
            reminderMinutes = input.reminderMinutes,
            reminderDaysBefore = input.reminderDaysBefore,
            alarm = input.alarm,
            kind = input.kind,
            courseId = input.courseId,
            score = input.score,
            maxScore = input.maxScore,
            topicId = input.topicId,
            estimatedMinutes = input.estimatedMinutes,
            academicStatus = input.academicStatus ?: old.academicStatus,
            assignedDate = input.assignedDate
        ).let { syncStatus(it, old) }
        taskDao.update(updated)
        reminders.taskChanged(updated)
    }

    /** Records marks for a graded item (study tracker). Null clears them. */
    suspend fun setScore(id: Long, score: Double?, maxScore: Double?) {
        val task = taskDao.get(id) ?: return
        if (score != null && score < 0) throw ValidationException("Marks can't be negative")
        if (maxScore != null && maxScore <= 0) throw ValidationException("Total marks must be more than 0")
        if (score != null && maxScore != null && score > maxScore) throw ValidationException("Marks obtained can't be more than total marks")
        taskDao.update(task.copy(score = score, maxScore = maxScore))
    }

    /** Keeps "completed" and the academic status consistent after the status changed. */
    private fun syncStatus(t: TaskEntity, old: TaskEntity): TaskEntity = when {
        t.academicStatus == old.academicStatus -> t
        t.academicStatus.done && !t.completed -> t.copy(completed = true, completedDate = time.today(), completedAt = time.currentMillis())
        !t.academicStatus.done && t.completed -> t.copy(completed = false, completedDate = null, completedAt = null)
        else -> t
    }

    /** Sets an assignment / project / exam-preparation status. Completed and Submitted also complete the item. */
    suspend fun setAcademicStatus(id: Long, status: AcademicStatus) {
        val task = taskDao.get(id) ?: return
        val updated = syncStatus(task.copy(academicStatus = status), task)
        taskDao.update(updated)
        reminders.taskChanged(updated)
    }

    suspend fun delete(id: Long) {
        db.studySessionDao().detachTask(id)
        taskDao.delete(id)
        reminders.taskRemoved(id)
    }

    suspend fun setCompleted(id: Long, completed: Boolean) {
        val task = taskDao.get(id) ?: return
        if (task.completed == completed) return
        val updated = if (completed) task.copy(
            completed = true, completedDate = time.today(), completedAt = time.currentMillis(),
            academicStatus = if (task.academicStatus.done) task.academicStatus else AcademicStatus.COMPLETED
        )
        else task.copy(
            completed = false, completedDate = null, completedAt = null,
            academicStatus = if (task.academicStatus.done) (if (task.kind.academic) AcademicStatus.IN_PROGRESS else AcademicStatus.NOT_STARTED) else task.academicStatus
        )
        taskDao.update(updated)
        reminders.taskChanged(updated)
    }

    /** Moves a task (typically an overdue one) to a new due date. Its earlier miss stays in history. */
    suspend fun reschedule(id: Long, newDate: LocalDate) {
        if (newDate.isBefore(time.today())) throw ValidationException("Pick today or a later date")
        val task = taskDao.get(id) ?: return
        val updated = task.copy(
            dueDate = newDate, completed = false, completedDate = null, completedAt = null,
            academicStatus = if (task.academicStatus.done) AcademicStatus.IN_PROGRESS else task.academicStatus
        )
        taskDao.update(updated)
        reminders.taskChanged(updated)
    }
}
