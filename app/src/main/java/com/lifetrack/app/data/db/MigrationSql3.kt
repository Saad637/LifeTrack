package com.lifetrack.app.data.db

/** Generated from schemas/2.json -> 3.json. */
internal val MIGRATION_2_3_SQL: List<String> = listOf(
    "ALTER TABLE `tasks` ADD COLUMN `topicId` INTEGER",
    "ALTER TABLE `tasks` ADD COLUMN `estimatedMinutes` INTEGER",
    "ALTER TABLE `tasks` ADD COLUMN `academicStatus` TEXT NOT NULL DEFAULT 'NOT_STARTED'",
    "ALTER TABLE `tasks` ADD COLUMN `assignedDate` INTEGER",
    "ALTER TABLE `courses` ADD COLUMN `description` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `courses` ADD COLUMN `semester` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `courses` ADD COLUMN `targetDate` INTEGER",
    "ALTER TABLE `study_sessions` ADD COLUMN `topicId` INTEGER",
    "ALTER TABLE `study_sessions` ADD COLUMN `taskId` INTEGER",
    "ALTER TABLE `study_sessions` ADD COLUMN `breakMinutes` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `study_sessions` ADD COLUMN `pomodoros` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `gym_days` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'CUSTOM'",
    "ALTER TABLE `gym_days` ADD COLUMN `notes` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `gym_exercises` ADD COLUMN `notes` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `gym_exercises` ADD COLUMN `durationMinutes` INTEGER",
    "ALTER TABLE `workouts` ADD COLUMN `skipped` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `workout_sets` ADD COLUMN `durationSeconds` INTEGER NOT NULL DEFAULT 0",
    "CREATE TABLE IF NOT EXISTS `exercise_library` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `muscleGroup` TEXT NOT NULL, `equipment` TEXT NOT NULL, `instructions` TEXT NOT NULL, `recommendedSets` INTEGER NOT NULL, `recommendedReps` TEXT NOT NULL, `custom` INTEGER NOT NULL)",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_exercise_library_name` ON `exercise_library` (`name`)",
    "CREATE TABLE IF NOT EXISTS `body_measurements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` INTEGER NOT NULL, `weightKg` REAL, `heightCm` REAL, `chestCm` REAL, `waistCm` REAL, `armCm` REAL, `thighCm` REAL, `shoulderCm` REAL, `bodyFatPercent` REAL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE INDEX IF NOT EXISTS `index_body_measurements_date` ON `body_measurements` (`date`)",
    "CREATE TABLE IF NOT EXISTS `topics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `courseId` INTEGER NOT NULL, `parentId` INTEGER, `level` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `position` INTEGER NOT NULL, `completedAt` INTEGER, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_topics_courseId` ON `topics` (`courseId`)",
    "CREATE INDEX IF NOT EXISTS `index_topics_parentId` ON `topics` (`parentId`)",
    "CREATE TABLE IF NOT EXISTS `exam_topics` (`taskId` INTEGER NOT NULL, `topicId` INTEGER NOT NULL, `revised` INTEGER NOT NULL, `revisedAt` INTEGER, PRIMARY KEY(`taskId`, `topicId`), FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`topicId`) REFERENCES `topics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_exam_topics_topicId` ON `exam_topics` (`topicId`)",
    "CREATE TABLE IF NOT EXISTS `programming_problems` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `language` TEXT NOT NULL, `category` TEXT NOT NULL, `difficulty` TEXT NOT NULL, `date` INTEGER NOT NULL, `minutes` INTEGER NOT NULL, `attempts` INTEGER NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `link` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE INDEX IF NOT EXISTS `index_programming_problems_date` ON `programming_problems` (`date`)"
)
