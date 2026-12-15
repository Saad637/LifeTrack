package com.lifetrack.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/** How often a habit is scheduled. */
enum class Frequency {
    /** Every day. */
    DAILY,

    /** Only on selected days of the week (see [HabitEntity.daysOfWeekMask]). */
    WEEKDAYS,

    /** Every N days counted from [HabitEntity.scheduleAnchor] (custom schedule). */
    INTERVAL
}

/** Lifecycle state of a habit. Only ACTIVE habits are scheduled, reminded and counted as missed. */
enum class HabitState { ACTIVE, PAUSED, ARCHIVED }

/** Status recorded for one habit on one date. A day with no record is pending (today) or not yet due. */
enum class LogStatus { COMPLETED, SKIPPED, MISSED }

enum class Priority { LOW, MEDIUM, HIGH }

/** What a task is. Everything except GENERAL is an academic item shown in the study tracker. */
enum class TaskKind(val label: String) {
    GENERAL("Task"), ASSIGNMENT("Assignment"), QUIZ("Quiz"), EXAM("Exam"), MIDTERM("Midterm"), FINAL("Final exam"),
    PROJECT("Project"), LAB("Lab"), PRESENTATION("Presentation"), STUDY("Study task"), PRACTICAL("Practical exam");

    val academic: Boolean get() = this != GENERAL
    /** Exams and quizzes: shown in the exam preparation section with a countdown and topics to revise. */
    val exam: Boolean get() = this in setOf(QUIZ, EXAM, MIDTERM, FINAL, PRACTICAL, PRESENTATION)
    /** Assignments and projects: shown in the assignment tracker with a submission status. */
    val assignment: Boolean get() = this in setOf(ASSIGNMENT, PROJECT, LAB)
}

/** Progress of an academic item (assignment, project, exam preparation). */
enum class AcademicStatus(val label: String) {
    NOT_STARTED("Not started"), IN_PROGRESS("In progress"), COMPLETED("Completed"), SUBMITTED("Submitted");

    val done: Boolean get() = this == COMPLETED || this == SUBMITTED
}

/** Status of a syllabus topic. */
enum class TopicStatus(val label: String) { NOT_STARTED("Not started"), IN_PROGRESS("In progress"), COMPLETED("Completed"), NEEDS_REVISION("Needs revision") }

/** Level in a subject's syllabus tree. */
enum class TopicLevel(val label: String) { UNIT("Unit"), CHAPTER("Chapter"), TOPIC("Topic"), SUBTOPIC("Subtopic") }

enum class WorkoutCategory(val label: String) {
    PUSH("Push day"), PULL("Pull day"), LEGS("Leg day"), UPPER("Upper body"), LOWER("Lower body"),
    FULL_BODY("Full body"), CARDIO("Cardio"), CUSTOM("Custom")
}

enum class MuscleGroup(val label: String) {
    CHEST("Chest"), BACK("Back"), SHOULDERS("Shoulders"), BICEPS("Biceps"), TRICEPS("Triceps"), LEGS("Legs"),
    ABS("Abs"), FOREARMS("Forearms"), CARDIO("Cardio"), FULL_BODY("Full body")
}

enum class ProblemDifficulty(val label: String) { EASY("Easy"), MEDIUM("Medium"), HARD("Hard") }
enum class ProblemStatus(val label: String) { SOLVED("Solved"), ATTEMPTED("Attempted"), REVISIT("Revisit") }

@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val frequency: Frequency = Frequency.DAILY,
    /** Bit 0 = Monday ... bit 6 = Sunday. Used when [frequency] is WEEKDAYS. */
    val daysOfWeekMask: Int = ALL_DAYS_MASK,
    /** Used when [frequency] is INTERVAL. */
    val intervalDays: Int = 1,
    /** First date this habit can be due. Nothing before this date is ever counted. */
    val startDate: LocalDate,
    /** Reference date for INTERVAL schedules. Reset when the schedule changes. */
    val scheduleAnchor: LocalDate,
    val reminderEnabled: Boolean = false,
    /** Minute of the day (0..1439) for the reminder. */
    val reminderMinutes: Int? = null,
    val colorIndex: Int = 0,
    val state: HabitState = HabitState.ACTIVE,
    /** Ring like an alarm (full screen, looping sound) instead of a normal notification. */
    val alarm: Boolean = false,
    /** Last date that has been checked for missed occurrences. */
    val evaluatedThrough: LocalDate? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** How many times / units make one completion (1 = a simple yes/no habit, e.g. 8 glasses of water). */
    val targetCount: Int = 1,
    /** Label for the count, e.g. "glasses", "pages", "minutes". */
    val unit: String = "",
    /** Order in lists (lower first). */
    val position: Int = 0
) {
    val measurable: Boolean get() = targetCount > 1

    companion object {
        const val ALL_DAYS_MASK = 0b111_1111
    }
}

/**
 * Progress towards a measurable habit on one day (e.g. 5 of 8 glasses). The habit counts as
 * completed only when the count reaches the target; that is when a COMPLETED log is written.
 */
@Entity(
    tableName = "habit_counts",
    primaryKeys = ["habitId", "date"],
    foreignKeys = [ForeignKey(entity = HabitEntity::class, parentColumns = ["id"], childColumns = ["habitId"], onDelete = ForeignKey.CASCADE)]
)
data class HabitCountEntity(
    val habitId: Long,
    val date: LocalDate,
    val count: Int
)

@Entity(
    tableName = "habit_logs",
    primaryKeys = ["habitId", "date"],
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("date")]
)
data class HabitLogEntity(
    val habitId: Long,
    val date: LocalDate,
    val status: LogStatus,
    /** True when the record was created automatically by missed-day detection. */
    val auto: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "tasks", indices = [Index("dueDate"), Index("completedDate"), Index("courseId")])
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    val priority: Priority = Priority.MEDIUM,
    val dueDate: LocalDate,
    /** Optional due time, minute of day. */
    val dueMinutes: Int? = null,
    val reminderEnabled: Boolean = false,
    /** Reminder time on the due date, minute of day. */
    val reminderMinutes: Int? = null,
    /** How many days before the due date the reminder fires (0 = on the due date). */
    val reminderDaysBefore: Int = 0,
    /** Ring like an alarm (full screen, looping sound) instead of a normal notification. */
    val alarm: Boolean = false,
    val kind: TaskKind = TaskKind.GENERAL,
    /** Course this item belongs to (study tracker). Set to null when the course is deleted. */
    val courseId: Long? = null,
    /** Marks obtained / total marks, for graded academic items. */
    val score: Double? = null,
    val maxScore: Double? = null,
    /** Syllabus topic this item relates to (study tasks). */
    val topicId: Long? = null,
    /** Planned time for a study task, minutes. Actual time comes from study sessions linked to the task. */
    val estimatedMinutes: Int? = null,
    /** Assignment / project / exam-preparation status. COMPLETED or SUBMITTED also mark the item completed. */
    val academicStatus: AcademicStatus = AcademicStatus.NOT_STARTED,
    /** Date an assignment was given. */
    val assignedDate: LocalDate? = null,
    val completed: Boolean = false,
    val completedDate: LocalDate? = null,
    val completedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

/** A record that a task was not completed by the end of [date] (its due date at the time). */
@Entity(
    tableName = "task_misses",
    primaryKeys = ["taskId", "date"],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("date")]
)
data class TaskMissEntity(
    val taskId: Long,
    val date: LocalDate,
    val createdAt: Long = System.currentTimeMillis()
)

/** End-of-day snapshot of productivity for one date. Refreshed by background maintenance. */
@Entity(tableName = "daily_stats")
data class DailyStatEntity(
    @PrimaryKey val date: LocalDate,
    val habitsCompleted: Int,
    val habitsMissed: Int,
    val habitsSkipped: Int,
    val tasksCompleted: Int,
    val tasksMissed: Int,
    /** 0..100, or -1 when nothing was due. */
    val score: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

// ---------------------------------------------------------------- Study tracker

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val code: String = "",
    val instructor: String = "",
    val creditHours: Int = 3,
    val colorIndex: Int = 0,
    /** Weekly study goal in minutes (0 = none). */
    val weeklyGoalMinutes: Int = 0,
    val archived: Boolean = false,
    val description: String = "",
    val semester: String = "",
    val targetDate: LocalDate? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Final (or expected) grade points on a 4.0 scale, for GPA/CGPA. Null = not graded yet. */
    val gradePoints: Double? = null
)

enum class ClassKind(val label: String) { LECTURE("Lecture"), LAB("Lab"), TUTORIAL("Tutorial"), OTHER("Other") }

/** One weekly class in the timetable (e.g. OS lecture, Monday 9:00–10:30, Room 12). */
@Entity(
    tableName = "class_slots",
    foreignKeys = [ForeignKey(entity = CourseEntity::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("courseId")]
)
data class ClassSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    /** 1 = Monday ... 7 = Sunday. */
    val dayOfWeek: Int,
    val startMinutes: Int,
    val endMinutes: Int,
    val room: String = "",
    val kind: ClassKind = ClassKind.LECTURE
)

enum class AttendanceStatus(val label: String) { PRESENT("Present"), LATE("Late"), ABSENT("Absent"), CANCELLED("Cancelled") }

/** Attendance for one class on one date. Cancelled classes don't count either way; late counts as present. */
@Entity(
    tableName = "attendance",
    foreignKeys = [ForeignKey(entity = CourseEntity::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["courseId", "date", "startMinutes"], unique = true)]
)
data class AttendanceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val date: LocalDate,
    /** Start time of the class (identifies it when a course has two classes on one day). */
    val startMinutes: Int,
    val status: AttendanceStatus,
    val updatedAt: Long = System.currentTimeMillis()
)

/** A finished block of study time. A running timer lives in settings until it is stopped. */
@Entity(tableName = "study_sessions", indices = [Index("date"), Index("courseId")])
data class StudySessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long? = null,
    val date: LocalDate,
    val startedAt: Long,
    /** Focused study time only (pauses and breaks excluded). */
    val minutes: Int,
    val note: String = "",
    val topicId: Long? = null,
    /** Study task this session was for (its actual time spent). */
    val taskId: Long? = null,
    /** Break time during the session (Pomodoro), never counted as study time. */
    val breakMinutes: Int = 0,
    val pomodoros: Int = 0
)

// ---------------------------------------------------------------- Gym tracker

/** One day of the user's split (e.g. Push, Pull, Legs, Rest). Days rotate in [position] order. */
@Entity(tableName = "gym_days")
data class GymDayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val rest: Boolean = false,
    val category: WorkoutCategory = WorkoutCategory.CUSTOM,
    val notes: String = ""
)

@Entity(
    tableName = "gym_exercises",
    foreignKeys = [ForeignKey(entity = GymDayEntity::class, parentColumns = ["id"], childColumns = ["dayId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("dayId")]
)
data class GymExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayId: Long,
    val name: String,
    val position: Int,
    val targetSets: Int = 3,
    val targetReps: Int = 10,
    val targetWeight: Double? = null,
    val restSeconds: Int = 90,
    val notes: String = "",
    /** For timed exercises (cardio, planks): target duration in minutes. */
    val durationMinutes: Int? = null
)

/** A workout. [endedAt] is null while it is in progress, so an unfinished workout survives the app closing. */
@Entity(tableName = "workouts", indices = [Index("date")])
data class WorkoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayId: Long? = null,
    val dayName: String,
    val date: LocalDate,
    val startedAt: Long,
    val endedAt: Long? = null,
    val notes: String = "",
    /** A planned workout recorded as skipped (counts as neither done nor missed-unknown). */
    val skipped: Boolean = false
) {
    /** A rest day taken from the split rotation (stored as a skipped record with this note). */
    val isRestLog: Boolean get() = skipped && notes == REST_NOTE

    companion object {
        const val REST_NOTE = "Rest day"
    }
}

/** One set. Exercise names are copied in so history stays correct after the split is edited. */
@Entity(
    tableName = "workout_sets",
    foreignKeys = [ForeignKey(entity = WorkoutEntity::class, parentColumns = ["id"], childColumns = ["workoutId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("workoutId"), Index("exerciseName")]
)
data class WorkoutSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutId: Long,
    val exerciseName: String,
    val exerciseOrder: Int,
    val setIndex: Int,
    val weight: Double = 0.0,
    val reps: Int = 0,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val restSeconds: Int = 90,
    /** Duration for timed exercises, seconds. */
    val durationSeconds: Int = 0
)

// ---------------------------------------------------------------- Other progress trackers

/** A custom numeric goal, e.g. body weight, savings, books read. */
@Entity(tableName = "trackers")
data class TrackerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val unit: String = "",
    val target: Double? = null,
    /** True when bigger numbers are better (savings); false when smaller is better (weight loss). */
    val higherIsBetter: Boolean = true,
    /** Entries add up (pages read, money saved) instead of each one being the current value (body weight). */
    val cumulative: Boolean = false,
    val colorIndex: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "tracker_entries",
    foreignKeys = [ForeignKey(entity = TrackerEntity::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackerId"), Index("date")]
)
data class TrackerEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val date: LocalDate,
    val value: Double,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

// ---------------------------------------------------------------- v3: gym library & measurements

/** Exercise library. Built-in exercises are seeded once; custom ones are added by the user. Names are unique. */
@Entity(tableName = "exercise_library", indices = [Index(value = ["name"], unique = true)])
data class LibraryExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val muscleGroup: MuscleGroup,
    val equipment: String = "",
    val instructions: String = "",
    val recommendedSets: Int = 3,
    val recommendedReps: String = "8-12",
    val custom: Boolean = false
)

/** One dated set of body measurements. Stored in kg and cm; every field is optional. */
@Entity(tableName = "body_measurements", indices = [Index("date")])
data class BodyMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    val chestCm: Double? = null,
    val waistCm: Double? = null,
    val armCm: Double? = null,
    val thighCm: Double? = null,
    val shoulderCm: Double? = null,
    val bodyFatPercent: Double? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

// ---------------------------------------------------------------- v3: syllabus, exams, programming practice

/** Unit, chapter, topic or subtopic of a subject. [parentId] builds the tree. */
@Entity(
    tableName = "topics",
    foreignKeys = [ForeignKey(entity = CourseEntity::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("courseId"), Index("parentId")]
)
data class TopicEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val parentId: Long? = null,
    val level: TopicLevel = TopicLevel.TOPIC,
    val title: String,
    val status: TopicStatus = TopicStatus.NOT_STARTED,
    val notes: String = "",
    val position: Int = 0,
    val completedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

/** A topic to prepare for an exam (task of an exam kind), and whether it has been revised. */
@Entity(
    tableName = "exam_topics",
    primaryKeys = ["taskId", "topicId"],
    foreignKeys = [
        ForeignKey(entity = TaskEntity::class, parentColumns = ["id"], childColumns = ["taskId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TopicEntity::class, parentColumns = ["id"], childColumns = ["topicId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("topicId")]
)
data class ExamTopicEntity(
    val taskId: Long,
    val topicId: Long,
    val revised: Boolean = false,
    val revisedAt: Long? = null
)

@Entity(tableName = "programming_problems", indices = [Index("date")])
data class ProgrammingProblemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val language: String,
    val category: String,
    val difficulty: ProblemDifficulty = ProblemDifficulty.MEDIUM,
    val date: LocalDate,
    val minutes: Int = 0,
    val attempts: Int = 1,
    val status: ProblemStatus = ProblemStatus.SOLVED,
    val notes: String = "",
    val link: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
