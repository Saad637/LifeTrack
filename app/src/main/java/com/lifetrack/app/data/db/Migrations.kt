package com.lifetrack.app.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Schema upgrades. Existing habits, tasks and history are kept; new columns get safe defaults. */
object Migrations {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_1_2_SQL.forEach { db.execSQL(it) }
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_2_3_SQL.forEach { db.execSQL(it) }
            // Items already completed keep a consistent status.
            db.execSQL("UPDATE tasks SET academicStatus = 'COMPLETED' WHERE completed = 1")
            // Version 1.2 logged a rest day as an empty finished workout. Turn those into rest records so
            // they are not counted as workouts.
            db.execSQL(
                "UPDATE workouts SET skipped = 1, notes = 'Rest day' WHERE endedAt IS NOT NULL " +
                    "AND id NOT IN (SELECT DISTINCT workoutId FROM workout_sets) " +
                    "AND dayId IN (SELECT id FROM gym_days WHERE rest = 1)"
            )
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_3_4_SQL.forEach { db.execSQL(it) }
            // Keep the existing habit order (oldest first) as the starting manual order.
            db.execSQL(
                "UPDATE habits SET position = (SELECT COUNT(*) FROM habits h2 WHERE h2.createdAt < habits.createdAt " +
                    "OR (h2.createdAt = habits.createdAt AND h2.id < habits.id))"
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}
