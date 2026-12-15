package com.lifetrack.app.data.db

/** Generated from schemas/3.json -> 4.json. */
internal val MIGRATION_3_4_SQL: List<String> = listOf(
    "ALTER TABLE `habits` ADD COLUMN `targetCount` INTEGER NOT NULL DEFAULT 1",
    "ALTER TABLE `habits` ADD COLUMN `unit` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `habits` ADD COLUMN `position` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `courses` ADD COLUMN `gradePoints` REAL",
    "CREATE TABLE IF NOT EXISTS `habit_counts` (`habitId` INTEGER NOT NULL, `date` INTEGER NOT NULL, `count` INTEGER NOT NULL, PRIMARY KEY(`habitId`, `date`), FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE TABLE IF NOT EXISTS `class_slots` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `courseId` INTEGER NOT NULL, `dayOfWeek` INTEGER NOT NULL, `startMinutes` INTEGER NOT NULL, `endMinutes` INTEGER NOT NULL, `room` TEXT NOT NULL, `kind` TEXT NOT NULL, FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_class_slots_courseId` ON `class_slots` (`courseId`)",
    "CREATE TABLE IF NOT EXISTS `attendance` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `courseId` INTEGER NOT NULL, `date` INTEGER NOT NULL, `startMinutes` INTEGER NOT NULL, `status` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_attendance_courseId_date_startMinutes` ON `attendance` (`courseId`, `date`, `startMinutes`)"
)
