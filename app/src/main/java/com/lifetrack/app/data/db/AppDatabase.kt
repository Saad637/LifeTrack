package com.lifetrack.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        HabitEntity::class,
        HabitLogEntity::class,
        TaskEntity::class,
        TaskMissEntity::class,
        DailyStatEntity::class,
        CourseEntity::class,
        StudySessionEntity::class,
        GymDayEntity::class,
        GymExerciseEntity::class,
        WorkoutEntity::class,
        WorkoutSetEntity::class,
        TrackerEntity::class,
        TrackerEntryEntity::class,
        LibraryExerciseEntity::class,
        BodyMeasurementEntity::class,
        TopicEntity::class,
        ExamTopicEntity::class,
        ProgrammingProblemEntity::class,
        HabitCountEntity::class,
        ClassSlotEntity::class,
        AttendanceEntity::class
    ],
    version = 4,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun habitDao(): HabitDao
    abstract fun habitLogDao(): HabitLogDao
    abstract fun taskDao(): TaskDao
    abstract fun taskMissDao(): TaskMissDao
    abstract fun dailyStatDao(): DailyStatDao
    abstract fun courseDao(): CourseDao
    abstract fun studySessionDao(): StudySessionDao
    abstract fun gymDao(): GymDao
    abstract fun trackerDao(): TrackerDao
    abstract fun libraryDao(): LibraryDao
    abstract fun measurementDao(): MeasurementDao
    abstract fun topicDao(): TopicDao
    abstract fun problemDao(): ProblemDao
    abstract fun habitCountDao(): HabitCountDao
    abstract fun timetableDao(): TimetableDao

    companion object {
        const val NAME = "lifetrack.db"

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(*Migrations.ALL)
                .build()
    }
}
