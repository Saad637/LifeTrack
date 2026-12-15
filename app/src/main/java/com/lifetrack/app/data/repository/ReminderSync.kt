package com.lifetrack.app.data.repository

import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.TaskEntity

/** Lets repositories keep scheduled reminders in step with data changes without depending on Android alarms. */
interface ReminderSync {
    suspend fun habitChanged(habit: HabitEntity) {}
    suspend fun habitRemoved(habitId: Long) {}
    suspend fun taskChanged(task: TaskEntity) {}
    suspend fun taskRemoved(taskId: Long) {}

    object None : ReminderSync
}
