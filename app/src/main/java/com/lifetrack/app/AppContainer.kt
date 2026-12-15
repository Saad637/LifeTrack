package com.lifetrack.app

import android.content.Context
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.repository.BackupRepository
import com.lifetrack.app.data.repository.HabitRepository
import com.lifetrack.app.data.repository.MaintenanceRepository
import com.lifetrack.app.data.repository.TaskRepository
import com.lifetrack.app.domain.SystemTimeSource
import com.lifetrack.app.domain.TimeSource
import com.lifetrack.app.notifications.AlarmScheduler
import com.lifetrack.app.notifications.NotificationHelper
import com.lifetrack.app.notifications.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.Duration

/** Manual dependency container, created once by [LifeTrackApp]. */
class AppContainer(
    val context: Context,
    val appScope: CoroutineScope,
    val time: TimeSource = SystemTimeSource,
    database: AppDatabase? = null
) {
    val database: AppDatabase = database ?: AppDatabase.build(context)
    val settings = SettingsRepository(context.applicationContext)
    val notifications = NotificationHelper(context.applicationContext)
    val alarms = AlarmScheduler(context.applicationContext)
    val reminders = ReminderScheduler(this.database, settings, time, alarms)
    val maintenance = MaintenanceRepository(this.database, time)
    val habits = HabitRepository(this.database, time, maintenance, reminders)
    val tasks = TaskRepository(this.database, time, reminders)
    val timetable = com.lifetrack.app.data.repository.TimetableRepository(this.database, time) { removed -> reminders.scheduleClasses(removedId = removed) }
    val study = com.lifetrack.app.data.repository.StudyRepository(this.database, settings, time).also { repo ->
        repo.timerListener = com.lifetrack.app.data.repository.TimerListener { st, s ->
            val cfg = repo.pomodoroConfig(s)
            reminders.schedulePomodoro(st?.phaseEndsAt(cfg))
            showStudyTimer(st, s)
        }
    }
    val trackers = com.lifetrack.app.data.repository.TrackerRepository(this.database, time)
    val backup = BackupRepository(this.database, settings, time)
    val driveSync = com.lifetrack.app.data.sync.DriveSync(context.applicationContext, backup, settings, time)

    /** Ongoing notification for the study timer: focus time so far, paused or on a break. */
    private suspend fun showStudyTimer(st: com.lifetrack.app.domain.StudyTimerState?, s: com.lifetrack.app.data.prefs.AppSettings) {
        if (st == null) { notifications.cancel(NotificationHelper.ID_STUDY_TIMER); return }
        val now = time.currentMillis()
        val name = st.courseId?.let { database.courseDao().get(it)?.name } ?: "General study"
        val (title, text, base, chrono) = when {
            st.paused -> Quad("Paused: $name", "Focus so far: ${com.lifetrack.app.util.formatDuration((st.focusAt(now) / 60_000).toInt())}. Tap to resume.", now, false)
            st.onBreak -> Quad("Break · $name", "Break time isn't counted as study time.", now - st.phaseElapsed(now), true)
            else -> Quad("Studying: $name", if (st.pomodoro) "Pomodoro ${st.pomodoros + 1} · focus" else "Tap to open the study timer", now - st.focusAt(now), true)
        }
        notifications.showRunning(NotificationHelper.ID_STUDY_TIMER, title, text, base, "study", chrono)
    }

    private data class Quad(val a: String, val b: String, val c: Long, val d: Boolean)

    /** Completed when the app's start-up work (maintenance, rescheduling reminders) has finished. */
    val startupDone = kotlinx.coroutines.CompletableDeferred<Unit>()

    /** Re-shows the "running" notification for a study timer (e.g. after a reboot). */
    suspend fun restoreRunningNotifications() {
        val s = settings.current()
        showStudyTimer(study.timerState(s), s)
    }

    /**
     * The current local date. Re-evaluated every minute (and right after midnight), so the UI rolls
     * over to the new day and timezone changes are picked up without restarting the app.
     */
    val today: StateFlow<java.time.LocalDate> = flow {
        while (true) {
            val now = time.now()
            emit(now.toLocalDate())
            val toMidnight = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).toMillis() + 500
            delay(toMidnight.coerceIn(1_000, 60_000))
        }
    }.distinctUntilChanged().stateIn(appScope, SharingStarted.Eagerly, time.today())
}
