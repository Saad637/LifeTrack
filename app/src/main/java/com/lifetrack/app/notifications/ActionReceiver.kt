package com.lifetrack.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lifetrack.app.AppContainer
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.LogStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Handles notification and alarm buttons: Mark done, Snooze and Dismiss. */
class ActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_COMPLETE_HABIT = "com.lifetrack.app.COMPLETE_HABIT"
        const val ACTION_COMPLETE_TASK = "com.lifetrack.app.COMPLETE_TASK"
        const val ACTION_ATTENDANCE = "com.lifetrack.app.ATTENDANCE"
        const val EXTRA_START = "start"
        const val EXTRA_STATUS = "status"
        const val ACTION_ALARM_DONE = "com.lifetrack.app.ALARM_DONE"
        const val ACTION_ALARM_SNOOZE = "com.lifetrack.app.ALARM_SNOOZE"
        const val ACTION_ALARM_DISMISS = "com.lifetrack.app.ALARM_DISMISS"
        const val EXTRA_ID = "id"
        const val EXTRA_DATE = "date"
        const val EXTRA_KIND = "kind"
        const val EXTRA_NID = "nid"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Shared by the receiver and the full-screen alarm screen. */
        suspend fun handle(c: AppContainer, action: String?, id: Long, kind: String?, nid: Int, date: LocalDate?, start: Int = 0, status: String? = null) {
            when (action) {
                ACTION_COMPLETE_HABIT -> completeHabit(c, id, date)
                ACTION_COMPLETE_TASK -> completeTask(c, id)
                ACTION_ALARM_DONE -> when (kind) {
                    AlarmActivity.KIND_HABIT -> completeHabit(c, id, date)
                    AlarmActivity.KIND_TASK -> completeTask(c, id)
                    else -> c.notifications.cancel(nid)
                }
                ACTION_ALARM_SNOOZE -> {
                    c.notifications.cancel(nid)
                    val minutes = c.settings.current().snoozeMinutes
                    when (kind) {
                        AlarmActivity.KIND_HABIT -> c.reminders.snoozeHabit(id, minutes)
                        AlarmActivity.KIND_TASK -> c.reminders.snoozeTask(id, minutes)
                        else -> c.reminders.scheduleTest(minutes * 60, alarm = true)
                    }
                }
                ACTION_ALARM_DISMISS -> c.notifications.cancel(nid)
                ACTION_ATTENDANCE -> {
                    val st = runCatching { com.lifetrack.app.data.db.AttendanceStatus.valueOf(status ?: "") }.getOrNull()
                    if (date != null && st != null) runCatching { c.timetable.mark(id, date, start, st) }
                    c.notifications.cancel(nid)
                }
            }
            if (action == ACTION_ALARM_DONE || action == ACTION_ALARM_SNOOZE || action == ACTION_ALARM_DISMISS) AlarmRingService.stop(c.context, nid)
            AlarmActivity.closeIfShowing()
        }

        private suspend fun completeHabit(c: AppContainer, id: Long, date: LocalDate?) {
            runCatching { c.habits.setStatus(id, date ?: c.time.today(), LogStatus.COMPLETED) }
            c.reminders.cancelSnoozes(habitId = id)
            c.notifications.cancel(NotificationHelper.habitNotificationId(id))
            AlarmRingService.stop(c.context, NotificationHelper.habitNotificationId(id))
        }

        private suspend fun completeTask(c: AppContainer, id: Long) {
            c.tasks.setCompleted(id, true)
            c.reminders.cancelSnoozes(taskId = id)
            c.notifications.cancel(NotificationHelper.taskNotificationId(id))
            c.notifications.cancel(NotificationHelper.deadlineNotificationId(id))
            AlarmRingService.stop(c.context, NotificationHelper.taskNotificationId(id))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending: PendingResult? = goAsync()
        val c = (context.applicationContext as LifeTrackApp).container
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val date = if (intent.hasExtra(EXTRA_DATE)) LocalDate.ofEpochDay(intent.getLongExtra(EXTRA_DATE, 0)) else null
        scope.launch {
            try {
                handle(c, intent.action, id, intent.getStringExtra(EXTRA_KIND), intent.getIntExtra(EXTRA_NID, 0), date, intent.getIntExtra(EXTRA_START, 0), intent.getStringExtra(EXTRA_STATUS))
            } finally {
                pending?.finish()
            }
        }
    }
}
