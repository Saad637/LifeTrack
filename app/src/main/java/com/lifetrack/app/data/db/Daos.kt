package com.lifetrack.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface HabitDao {
    @Query("SELECT * FROM habits ORDER BY position ASC, createdAt ASC")
    fun observeAll(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits WHERE id = :id")
    fun observe(id: Long): Flow<HabitEntity?>

    @Query("SELECT * FROM habits ORDER BY position ASC, createdAt ASC")
    suspend fun getAll(): List<HabitEntity>

    @Query("SELECT * FROM habits WHERE id = :id")
    suspend fun get(id: Long): HabitEntity?

    @Insert
    suspend fun insert(habit: HabitEntity): Long

    @Update
    suspend fun update(habit: HabitEntity)

    @Query("DELETE FROM habits WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertAll(habits: List<HabitEntity>)

    /** Deletes every habit; their logs are removed by the foreign-key cascade. */
    @Query("DELETE FROM habits")
    suspend fun deleteAll()
}

@Dao
interface HabitLogDao {
    @Query("SELECT * FROM habit_logs WHERE date BETWEEN :from AND :to")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<HabitLogEntity>>

    @Query("SELECT * FROM habit_logs WHERE habitId = :habitId ORDER BY date ASC")
    fun observeForHabit(habitId: Long): Flow<List<HabitLogEntity>>

    @Query("SELECT * FROM habit_logs ORDER BY date ASC")
    fun observeAll(): Flow<List<HabitLogEntity>>

    @Query("SELECT * FROM habit_logs WHERE date BETWEEN :from AND :to")
    suspend fun getRange(from: LocalDate, to: LocalDate): List<HabitLogEntity>

    @Query("SELECT * FROM habit_logs WHERE habitId = :habitId ORDER BY date ASC")
    suspend fun getForHabit(habitId: Long): List<HabitLogEntity>

    @Query("SELECT * FROM habit_logs WHERE habitId = :habitId AND date = :date")
    suspend fun get(habitId: Long, date: LocalDate): HabitLogEntity?

    @Upsert
    suspend fun upsert(log: HabitLogEntity)

    /** Ignore on conflict: never overwrite a status the user already recorded. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(logs: List<HabitLogEntity>): List<Long>

    @Query("DELETE FROM habit_logs WHERE habitId = :habitId AND date = :date")
    suspend fun delete(habitId: Long, date: LocalDate)

    /** Removes automatically generated misses that are not in the past (clock or timezone moved backwards). */
    @Query("DELETE FROM habit_logs WHERE status = 'MISSED' AND date >= :today")
    suspend fun deleteMissesFrom(today: LocalDate): Int

    @Query("SELECT COUNT(*) FROM habit_logs")
    suspend fun count(): Int

    @Query("SELECT * FROM habit_logs ORDER BY habitId, date")
    suspend fun getAll(): List<HabitLogEntity>
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY dueDate ASC, CASE WHEN dueMinutes IS NULL THEN 1 ELSE 0 END, dueMinutes ASC, priority DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    fun observe(id: Long): Flow<TaskEntity?>

    @Query("SELECT * FROM tasks")
    suspend fun getAll(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): TaskEntity?

    @Query("SELECT * FROM tasks WHERE completed = 0 AND dueDate < :date")
    suspend fun getIncompleteDueBefore(date: LocalDate): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE (dueDate BETWEEN :from AND :to) OR (completedDate BETWEEN :from AND :to)")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE (dueDate BETWEEN :from AND :to) OR (completedDate BETWEEN :from AND :to)")
    suspend fun getRange(from: LocalDate, to: LocalDate): List<TaskEntity>

    @Insert
    suspend fun insert(task: TaskEntity): Long

    @Update
    suspend fun update(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertAll(tasks: List<TaskEntity>)

    @Query("DELETE FROM tasks")
    suspend fun deleteAll()

    @Query("UPDATE tasks SET courseId = NULL, topicId = NULL WHERE courseId = :courseId")
    suspend fun detachCourse(courseId: Long)
}

@Dao
interface TaskMissDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(misses: List<TaskMissEntity>): List<Long>

    @Query("SELECT * FROM task_misses ORDER BY date DESC")
    fun observeAll(): Flow<List<TaskMissEntity>>

    @Query("SELECT * FROM task_misses WHERE date BETWEEN :from AND :to")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<TaskMissEntity>>

    @Query("SELECT * FROM task_misses WHERE date BETWEEN :from AND :to")
    suspend fun getRange(from: LocalDate, to: LocalDate): List<TaskMissEntity>

    @Query("DELETE FROM task_misses WHERE date >= :today")
    suspend fun deleteFrom(today: LocalDate): Int

    @Query("DELETE FROM task_misses WHERE taskId = :taskId AND date = :date")
    suspend fun delete(taskId: Long, date: LocalDate)

    @Query("SELECT * FROM task_misses ORDER BY taskId, date")
    suspend fun getAll(): List<TaskMissEntity>
}

@Dao
interface DailyStatDao {
    @Upsert
    suspend fun upsert(stats: List<DailyStatEntity>)

    @Query("SELECT * FROM daily_stats WHERE date = :date")
    suspend fun get(date: LocalDate): DailyStatEntity?

    @Query("SELECT * FROM daily_stats ORDER BY date DESC")
    fun observeAll(): Flow<List<DailyStatEntity>>

    @Query("SELECT * FROM daily_stats ORDER BY date")
    suspend fun getAll(): List<DailyStatEntity>

    @Query("DELETE FROM daily_stats")
    suspend fun deleteAll()
}

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY archived, name COLLATE NOCASE")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE id = :id")
    fun observe(id: Long): Flow<CourseEntity?>

    @Query("SELECT * FROM courses")
    suspend fun getAll(): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE id = :id")
    suspend fun get(id: Long): CourseEntity?

    @Insert
    suspend fun insert(course: CourseEntity): Long

    @Update
    suspend fun update(course: CourseEntity)

    @Query("DELETE FROM courses WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertAll(items: List<CourseEntity>)

    @Query("DELETE FROM courses")
    suspend fun deleteAll()
}

@Dao
interface StudySessionDao {
    @Query("SELECT * FROM study_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<StudySessionEntity>>

    @Query("SELECT * FROM study_sessions")
    suspend fun getAll(): List<StudySessionEntity>

    @Insert
    suspend fun insert(session: StudySessionEntity): Long

    @Query("DELETE FROM study_sessions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE study_sessions SET courseId = NULL, topicId = NULL WHERE courseId = :courseId")
    suspend fun detachCourse(courseId: Long)

    @Query("UPDATE study_sessions SET taskId = NULL WHERE taskId = :taskId")
    suspend fun detachTask(taskId: Long)

    @Insert
    suspend fun insertAll(items: List<StudySessionEntity>)

    @Query("DELETE FROM study_sessions")
    suspend fun deleteAll()
}

@Dao
interface GymDao {
    @Query("SELECT * FROM gym_days ORDER BY position")
    fun observeDays(): Flow<List<GymDayEntity>>

    @Query("SELECT * FROM gym_days ORDER BY position")
    suspend fun getDays(): List<GymDayEntity>

    @Query("SELECT * FROM gym_days WHERE id = :id")
    suspend fun getDay(id: Long): GymDayEntity?

    @Insert
    suspend fun insertDay(day: GymDayEntity): Long

    @Update
    suspend fun updateDays(days: List<GymDayEntity>)

    @Query("DELETE FROM gym_days WHERE id = :id")
    suspend fun deleteDay(id: Long)

    @Query("SELECT * FROM gym_exercises ORDER BY dayId, position")
    fun observeExercises(): Flow<List<GymExerciseEntity>>

    @Query("SELECT * FROM gym_exercises WHERE dayId = :dayId ORDER BY position")
    suspend fun getExercises(dayId: Long): List<GymExerciseEntity>

    @Query("SELECT * FROM gym_exercises ORDER BY dayId, position")
    suspend fun getAllExercises(): List<GymExerciseEntity>

    @Insert
    suspend fun insertExercise(e: GymExerciseEntity): Long

    @Update
    suspend fun updateExercises(e: List<GymExerciseEntity>)

    @Query("DELETE FROM gym_exercises WHERE id = :id")
    suspend fun deleteExercise(id: Long)

    @Query("SELECT * FROM workouts ORDER BY startedAt DESC")
    fun observeWorkouts(): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workouts ORDER BY startedAt DESC")
    suspend fun getWorkouts(): List<WorkoutEntity>

    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun getWorkout(id: Long): WorkoutEntity?

    @Query("SELECT * FROM workouts WHERE id = :id")
    fun observeWorkout(id: Long): Flow<WorkoutEntity?>

    @Query("SELECT * FROM workouts WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun getActiveWorkout(): WorkoutEntity?

    @Insert
    suspend fun insertWorkout(w: WorkoutEntity): Long

    @Update
    suspend fun updateWorkout(w: WorkoutEntity)

    @Query("DELETE FROM workouts WHERE id = :id")
    suspend fun deleteWorkout(id: Long)

    @Query("SELECT * FROM workout_sets ORDER BY workoutId, exerciseOrder, setIndex")
    fun observeSets(): Flow<List<WorkoutSetEntity>>

    @Query("SELECT * FROM workout_sets WHERE workoutId = :workoutId ORDER BY exerciseOrder, setIndex")
    fun observeSetsFor(workoutId: Long): Flow<List<WorkoutSetEntity>>

    @Query("SELECT * FROM workout_sets WHERE workoutId = :workoutId ORDER BY exerciseOrder, setIndex")
    suspend fun getSets(workoutId: Long): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_sets ORDER BY workoutId, exerciseOrder, setIndex")
    suspend fun getAllSets(): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_sets WHERE id = :id")
    suspend fun getSet(id: Long): WorkoutSetEntity?

    /** Sets done for this exercise in the most recent finished workout that included it. */
    @Query(
        """SELECT s.* FROM workout_sets s WHERE s.done = 1 AND s.exerciseName = :name COLLATE NOCASE AND s.workoutId = (
            SELECT w.id FROM workouts w JOIN workout_sets x ON x.workoutId = w.id
            WHERE w.endedAt IS NOT NULL AND x.done = 1 AND x.exerciseName = :name COLLATE NOCASE
            ORDER BY w.startedAt DESC LIMIT 1) ORDER BY s.setIndex"""
    )
    suspend fun lastSetsFor(name: String): List<WorkoutSetEntity>

    @Insert
    suspend fun insertSet(s: WorkoutSetEntity): Long

    @Insert
    suspend fun insertSets(s: List<WorkoutSetEntity>)

    @Update
    suspend fun updateSet(s: WorkoutSetEntity)

    @Query("DELETE FROM workout_sets WHERE id = :id")
    suspend fun deleteSet(id: Long)

    @Query("DELETE FROM workout_sets WHERE workoutId = :workoutId AND exerciseOrder = :order")
    suspend fun deleteExerciseFromWorkout(workoutId: Long, order: Int)

    @Insert
    suspend fun insertDays(d: List<GymDayEntity>)

    @Insert
    suspend fun insertExercises(e: List<GymExerciseEntity>)

    @Insert
    suspend fun insertWorkouts(w: List<WorkoutEntity>)

    @Query("DELETE FROM gym_days")
    suspend fun deleteAllDays()

    @Query("DELETE FROM workouts")
    suspend fun deleteAllWorkouts()
}

@Dao
interface TrackerDao {
    @Query("SELECT * FROM trackers ORDER BY createdAt")
    fun observeAll(): Flow<List<TrackerEntity>>

    @Query("SELECT * FROM trackers WHERE id = :id")
    fun observe(id: Long): Flow<TrackerEntity?>

    @Query("SELECT * FROM trackers ORDER BY createdAt")
    suspend fun getAll(): List<TrackerEntity>

    @Query("SELECT * FROM trackers WHERE id = :id")
    suspend fun get(id: Long): TrackerEntity?

    @Insert
    suspend fun insert(t: TrackerEntity): Long

    @Update
    suspend fun update(t: TrackerEntity)

    @Query("DELETE FROM trackers WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM tracker_entries ORDER BY date, createdAt")
    fun observeEntries(): Flow<List<TrackerEntryEntity>>

    @Query("SELECT * FROM tracker_entries ORDER BY date, createdAt")
    suspend fun getAllEntries(): List<TrackerEntryEntity>

    @Insert
    suspend fun insertEntry(e: TrackerEntryEntity): Long

    @Query("DELETE FROM tracker_entries WHERE id = :id")
    suspend fun deleteEntry(id: Long)

    @Insert
    suspend fun insertAll(t: List<TrackerEntity>)

    @Insert
    suspend fun insertEntries(e: List<TrackerEntryEntity>)

    @Query("DELETE FROM trackers")
    suspend fun deleteAll()
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM exercise_library ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<LibraryExerciseEntity>>

    @Query("SELECT * FROM exercise_library ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<LibraryExerciseEntity>

    @Query("SELECT * FROM exercise_library WHERE id = :id")
    suspend fun get(id: Long): LibraryExerciseEntity?

    @Query("SELECT * FROM exercise_library WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun byName(name: String): LibraryExerciseEntity?

    @Query("SELECT COUNT(*) FROM exercise_library WHERE custom = 0")
    suspend fun builtInCount(): Int

    /** Ignore: never duplicates an existing name. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<LibraryExerciseEntity>): List<Long>

    @Insert
    suspend fun insert(item: LibraryExerciseEntity): Long

    @Update
    suspend fun update(item: LibraryExerciseEntity)

    @Query("DELETE FROM exercise_library WHERE id = :id AND custom = 1")
    suspend fun deleteCustom(id: Long)

    @Query("DELETE FROM exercise_library WHERE custom = 1")
    suspend fun deleteAllCustom()
}

@Dao
interface MeasurementDao {
    @Query("SELECT * FROM body_measurements ORDER BY date, createdAt")
    fun observeAll(): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurements ORDER BY date, createdAt")
    suspend fun getAll(): List<BodyMeasurementEntity>

    @Insert
    suspend fun insert(m: BodyMeasurementEntity): Long

    @Update
    suspend fun update(m: BodyMeasurementEntity)

    @Query("SELECT * FROM body_measurements WHERE id = :id")
    suspend fun get(id: Long): BodyMeasurementEntity?

    @Query("DELETE FROM body_measurements WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertAll(m: List<BodyMeasurementEntity>)

    @Query("DELETE FROM body_measurements")
    suspend fun deleteAll()
}

@Dao
interface TopicDao {
    @Query("SELECT * FROM topics ORDER BY courseId, position, id")
    fun observeAll(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics ORDER BY courseId, position, id")
    suspend fun getAll(): List<TopicEntity>

    @Query("SELECT * FROM topics WHERE courseId = :courseId ORDER BY position, id")
    suspend fun forCourse(courseId: Long): List<TopicEntity>

    @Query("SELECT * FROM topics WHERE id = :id")
    suspend fun get(id: Long): TopicEntity?

    @Insert
    suspend fun insert(t: TopicEntity): Long

    @Update
    suspend fun update(t: TopicEntity)

    @Query("DELETE FROM topics WHERE id IN (:ids)")
    suspend fun deleteAll(ids: List<Long>)

    @Insert
    suspend fun insertAll(t: List<TopicEntity>)

    @Query("SELECT * FROM exam_topics")
    fun observeExamTopics(): Flow<List<ExamTopicEntity>>

    @Query("SELECT * FROM exam_topics")
    suspend fun getExamTopics(): List<ExamTopicEntity>

    @Query("SELECT * FROM exam_topics WHERE taskId = :taskId")
    suspend fun examTopics(taskId: Long): List<ExamTopicEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExamTopics(items: List<ExamTopicEntity>)

    @Update
    suspend fun updateExamTopic(item: ExamTopicEntity)

    @Query("DELETE FROM exam_topics WHERE taskId = :taskId AND topicId = :topicId")
    suspend fun deleteExamTopic(taskId: Long, topicId: Long)

    @Query("UPDATE tasks SET topicId = NULL WHERE topicId IN (:ids)")
    suspend fun detachTasks(ids: List<Long>)

    @Query("UPDATE study_sessions SET topicId = NULL WHERE topicId IN (:ids)")
    suspend fun detachSessions(ids: List<Long>)
}

@Dao
interface ProblemDao {
    @Query("SELECT * FROM programming_problems ORDER BY date DESC, createdAt DESC")
    fun observeAll(): Flow<List<ProgrammingProblemEntity>>

    @Query("SELECT * FROM programming_problems ORDER BY date DESC, createdAt DESC")
    suspend fun getAll(): List<ProgrammingProblemEntity>

    @Query("SELECT * FROM programming_problems WHERE id = :id")
    suspend fun get(id: Long): ProgrammingProblemEntity?

    @Query("SELECT * FROM programming_problems WHERE name = :name COLLATE NOCASE AND language = :language COLLATE NOCASE AND date = :date LIMIT 1")
    suspend fun find(name: String, language: String, date: LocalDate): ProgrammingProblemEntity?

    @Insert
    suspend fun insert(p: ProgrammingProblemEntity): Long

    @Update
    suspend fun update(p: ProgrammingProblemEntity)

    @Query("DELETE FROM programming_problems WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertAll(p: List<ProgrammingProblemEntity>)

    @Query("DELETE FROM programming_problems")
    suspend fun deleteAll()
}

@Dao
interface HabitCountDao {
    @Query("SELECT * FROM habit_counts")
    fun observeAll(): Flow<List<HabitCountEntity>>

    @Query("SELECT * FROM habit_counts")
    suspend fun getAll(): List<HabitCountEntity>

    @Query("SELECT * FROM habit_counts WHERE habitId = :habitId AND date = :date")
    suspend fun get(habitId: Long, date: LocalDate): HabitCountEntity?

    @Upsert
    suspend fun upsert(c: HabitCountEntity)

    @Query("DELETE FROM habit_counts WHERE habitId = :habitId AND date = :date")
    suspend fun delete(habitId: Long, date: LocalDate)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<HabitCountEntity>)

    @Query("DELETE FROM habit_counts")
    suspend fun deleteAll()
}

@Dao
interface TimetableDao {
    @Query("SELECT * FROM class_slots ORDER BY dayOfWeek, startMinutes")
    fun observeSlots(): Flow<List<ClassSlotEntity>>

    @Query("SELECT * FROM class_slots ORDER BY dayOfWeek, startMinutes")
    suspend fun getSlots(): List<ClassSlotEntity>

    @Query("SELECT * FROM class_slots WHERE id = :id")
    suspend fun getSlot(id: Long): ClassSlotEntity?

    @Insert
    suspend fun insertSlot(s: ClassSlotEntity): Long

    @Update
    suspend fun updateSlot(s: ClassSlotEntity)

    @Query("DELETE FROM class_slots WHERE id = :id")
    suspend fun deleteSlot(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSlots(items: List<ClassSlotEntity>)

    @Query("DELETE FROM class_slots")
    suspend fun deleteAllSlots()

    @Query("SELECT * FROM attendance ORDER BY date DESC, startMinutes DESC")
    fun observeAttendance(): Flow<List<AttendanceEntity>>

    @Query("SELECT * FROM attendance ORDER BY date DESC, startMinutes DESC")
    suspend fun getAttendance(): List<AttendanceEntity>

    @Query("SELECT * FROM attendance WHERE courseId = :courseId AND date = :date AND startMinutes = :start")
    suspend fun getAttendance(courseId: Long, date: LocalDate, start: Int): AttendanceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttendance(a: AttendanceEntity): Long

    @Query("DELETE FROM attendance WHERE courseId = :courseId AND date = :date AND startMinutes = :start")
    suspend fun deleteAttendance(courseId: Long, date: LocalDate, start: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttendance(items: List<AttendanceEntity>)

    @Query("DELETE FROM attendance")
    suspend fun deleteAllAttendance()
}
