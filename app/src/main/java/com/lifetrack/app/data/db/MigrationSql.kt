package com.lifetrack.app.data.db

/** Generated from schemas/1.json -> 2.json. */
internal val MIGRATION_1_2_SQL: List<String> = listOf(
    "ALTER TABLE `habits` ADD COLUMN `alarm` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `tasks` ADD COLUMN `reminderDaysBefore` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `tasks` ADD COLUMN `alarm` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `tasks` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'GENERAL'",
    "ALTER TABLE `tasks` ADD COLUMN `courseId` INTEGER",
    "ALTER TABLE `tasks` ADD COLUMN `score` REAL",
    "ALTER TABLE `tasks` ADD COLUMN `maxScore` REAL",
    "CREATE INDEX IF NOT EXISTS `index_tasks_courseId` ON `tasks` (`courseId`)",
    "CREATE TABLE IF NOT EXISTS `courses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `code` TEXT NOT NULL, `instructor` TEXT NOT NULL, `creditHours` INTEGER NOT NULL, `colorIndex` INTEGER NOT NULL, `weeklyGoalMinutes` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `study_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `courseId` INTEGER, `date` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, `minutes` INTEGER NOT NULL, `note` TEXT NOT NULL)",
    "CREATE INDEX IF NOT EXISTS `index_study_sessions_date` ON `study_sessions` (`date`)",
    "CREATE INDEX IF NOT EXISTS `index_study_sessions_courseId` ON `study_sessions` (`courseId`)",
    "CREATE TABLE IF NOT EXISTS `gym_days` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `position` INTEGER NOT NULL, `rest` INTEGER NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `gym_exercises` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayId` INTEGER NOT NULL, `name` TEXT NOT NULL, `position` INTEGER NOT NULL, `targetSets` INTEGER NOT NULL, `targetReps` INTEGER NOT NULL, `targetWeight` REAL, `restSeconds` INTEGER NOT NULL, FOREIGN KEY(`dayId`) REFERENCES `gym_days`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_gym_exercises_dayId` ON `gym_exercises` (`dayId`)",
    "CREATE TABLE IF NOT EXISTS `workouts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayId` INTEGER, `dayName` TEXT NOT NULL, `date` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER, `notes` TEXT NOT NULL)",
    "CREATE INDEX IF NOT EXISTS `index_workouts_date` ON `workouts` (`date`)",
    "CREATE TABLE IF NOT EXISTS `workout_sets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workoutId` INTEGER NOT NULL, `exerciseName` TEXT NOT NULL, `exerciseOrder` INTEGER NOT NULL, `setIndex` INTEGER NOT NULL, `weight` REAL NOT NULL, `reps` INTEGER NOT NULL, `done` INTEGER NOT NULL, `doneAt` INTEGER, `restSeconds` INTEGER NOT NULL, FOREIGN KEY(`workoutId`) REFERENCES `workouts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_workout_sets_workoutId` ON `workout_sets` (`workoutId`)",
    "CREATE INDEX IF NOT EXISTS `index_workout_sets_exerciseName` ON `workout_sets` (`exerciseName`)",
    "CREATE TABLE IF NOT EXISTS `trackers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `unit` TEXT NOT NULL, `target` REAL, `higherIsBetter` INTEGER NOT NULL, `cumulative` INTEGER NOT NULL, `colorIndex` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `tracker_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackerId` INTEGER NOT NULL, `date` INTEGER NOT NULL, `value` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`trackerId`) REFERENCES `trackers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_tracker_entries_trackerId` ON `tracker_entries` (`trackerId`)",
    "CREATE INDEX IF NOT EXISTS `index_tracker_entries_date` ON `tracker_entries` (`date`)"
)
