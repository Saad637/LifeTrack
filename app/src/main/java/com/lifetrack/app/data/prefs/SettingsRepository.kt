package com.lifetrack.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    /** Master switch for every notification. */
    val notificationsEnabled: Boolean = true,
    val habitReminders: Boolean = true,
    val taskReminders: Boolean = true,
    /** Notify this many minutes before a task's due time (tasks that have a due time). */
    val deadlineAlerts: Boolean = true,
    val deadlineLeadMinutes: Int = 60,
    /** Morning plan: today's habits/tasks, tasks due tomorrow. */
    val morningPlan: Boolean = true,
    val morningMinutes: Int = 8 * 60,
    /** Notification listing what was missed yesterday (sent with the morning plan time). */
    val missedAlerts: Boolean = true,
    /** Evening nudge if items are still pending. */
    val pendingReminder: Boolean = true,
    val pendingMinutes: Int = 20 * 60,
    /** End-of-day productivity report. */
    val dailySummary: Boolean = true,
    val summaryMinutes: Int = 22 * 60,
    val permissionPromptShown: Boolean = false,
    /** Google Drive sync (app-private Drive folder) switched on by the user. */
    val driveSyncEnabled: Boolean = false,
    val lastDriveSyncAt: Long = 0,
    val lastFileBackupAt: Long = 0,
    /** Snooze length for alarm-style reminders. */
    val snoozeMinutes: Int = 10,
    /** Running study timer: start time in millis (0 = not running) and its course (0 = no course). */
    val studyTimerStartedAt: Long = 0,
    val studyTimerCourseId: Long = 0,
    /** "kg" or "lb" for the gym tracker. */
    val weightUnit: String = "kg",
    /** Vibrate / notify when a rest timer between sets ends. */
    val restTimerAlerts: Boolean = true,
    /** The "reminders may not ring" banner on the dashboard was dismissed. */
    val reliabilityBannerDismissed: Boolean = false,
    /** Daily and weekly study goals in minutes (0 = no goal). */
    val dailyStudyGoalMinutes: Int = 240,
    val weeklyStudyGoalMinutes: Int = 1200,
    /** Pomodoro lengths in minutes; a long break comes after every [pomodoroLongEvery] focus blocks. */
    val pomodoroFocus: Int = 25,
    val pomodoroShortBreak: Int = 5,
    val pomodoroLongBreak: Int = 15,
    val pomodoroLongEvery: Int = 4,
    /** Pause/break details of the running study timer (JSON, see StudyTimer). */
    val studyTimerState: String = "",
    /** Weekdays you plan to train (bit 0 = Monday). Other days are rest days. 0 = no fixed schedule. */
    val trainingDaysMask: Int = 0,
    /** Epoch day the schedule was set; earlier days are never counted as missed. */
    val trainingScheduleSince: Long = 0L,
    val workoutReminder: Boolean = false,
    val workoutReminderMinutes: Int = 18 * 60,
    val restDayNotice: Boolean = false,
    val missedWorkoutAlerts: Boolean = true,
    val studyGoalReminder: Boolean = true,
    val studyGoalReminderMinutes: Int = 21 * 60,
    val revisionReminders: Boolean = true,
    /** Notification before each class in the timetable. */
    val classReminders: Boolean = true,
    val classReminderLeadMinutes: Int = 10,
    /** Ask "Did you attend?" when a class ends. */
    val attendancePrompts: Boolean = true,
    /** Minimum attendance % the university requires. */
    val attendanceTarget: Int = 75,
    /** First day of the week for weekly statistics: MONDAY, SUNDAY or SATURDAY. */
    val weekStart: String = "MONDAY",
    /** "cm" or "in" for body measurements. */
    val lengthUnit: String = "cm"
)

/**
 * User preferences stored with Jetpack DataStore. The app creates exactly one instance (in AppContainer),
 * which is what DataStore requires for a given file.
 */
class SettingsRepository(
    context: Context,
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    /** Only tests pass another name (the app's own store is always "settings"). */
    fileName: String = "settings"
) {
    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) {
        context.applicationContext.preferencesDataStoreFile(fileName)
    }

    private object Keys {
        val theme = stringPreferencesKey("theme_mode")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val notifications = booleanPreferencesKey("notifications_enabled")
        val habitReminders = booleanPreferencesKey("habit_reminders")
        val taskReminders = booleanPreferencesKey("task_reminders")
        val deadlineAlerts = booleanPreferencesKey("deadline_alerts")
        val deadlineLead = intPreferencesKey("deadline_lead_minutes")
        val morningPlan = booleanPreferencesKey("morning_plan")
        val morningMinutes = intPreferencesKey("morning_minutes")
        val missedAlerts = booleanPreferencesKey("missed_alerts")
        val pendingReminder = booleanPreferencesKey("pending_reminder")
        val pendingMinutes = intPreferencesKey("pending_minutes")
        val dailySummary = booleanPreferencesKey("daily_summary")
        val summaryMinutes = intPreferencesKey("summary_minutes")
        val permissionPrompt = booleanPreferencesKey("permission_prompt_shown")
        val driveSync = booleanPreferencesKey("drive_sync_enabled")
        val lastDriveSync = androidx.datastore.preferences.core.longPreferencesKey("last_drive_sync")
        val lastFileBackup = androidx.datastore.preferences.core.longPreferencesKey("last_file_backup")
        val snooze = intPreferencesKey("snooze_minutes")
        val studyStart = androidx.datastore.preferences.core.longPreferencesKey("study_timer_started_at")
        val studyCourse = androidx.datastore.preferences.core.longPreferencesKey("study_timer_course")
        val weightUnit = stringPreferencesKey("weight_unit")
        val restAlerts = booleanPreferencesKey("rest_timer_alerts")
        val reliabilityDismissed = booleanPreferencesKey("reliability_banner_dismissed")
        val dailyStudyGoalMinutes = intPreferencesKey("daily_study_goal")
        val weeklyStudyGoalMinutes = intPreferencesKey("weekly_study_goal")
        val pomodoroFocus = intPreferencesKey("pomodoro_focus")
        val pomodoroShortBreak = intPreferencesKey("pomodoro_short")
        val pomodoroLongBreak = intPreferencesKey("pomodoro_long")
        val pomodoroLongEvery = intPreferencesKey("pomodoro_every")
        val studyTimerState = stringPreferencesKey("study_timer_state")
        val trainingDaysMask = intPreferencesKey("training_days")
        val trainingScheduleSince = androidx.datastore.preferences.core.longPreferencesKey("training_since")
        val workoutReminder = booleanPreferencesKey("workout_reminder")
        val workoutReminderMinutes = intPreferencesKey("workout_reminder_minutes")
        val restDayNotice = booleanPreferencesKey("rest_day_notice")
        val missedWorkoutAlerts = booleanPreferencesKey("missed_workout_alerts")
        val studyGoalReminder = booleanPreferencesKey("study_goal_reminder")
        val studyGoalReminderMinutes = intPreferencesKey("study_goal_reminder_minutes")
        val revisionReminders = booleanPreferencesKey("revision_reminders")
        val classReminders = booleanPreferencesKey("class_reminders")
        val classReminderLead = intPreferencesKey("class_reminder_lead")
        val attendancePrompts = booleanPreferencesKey("attendance_prompts")
        val attendanceTarget = intPreferencesKey("attendance_target")
        val weekStart = stringPreferencesKey("week_start")
        val lengthUnit = stringPreferencesKey("length_unit")
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            dynamicColor = p[Keys.dynamic] ?: d.dynamicColor,
            notificationsEnabled = p[Keys.notifications] ?: d.notificationsEnabled,
            habitReminders = p[Keys.habitReminders] ?: d.habitReminders,
            taskReminders = p[Keys.taskReminders] ?: d.taskReminders,
            deadlineAlerts = p[Keys.deadlineAlerts] ?: d.deadlineAlerts,
            deadlineLeadMinutes = p[Keys.deadlineLead] ?: d.deadlineLeadMinutes,
            morningPlan = p[Keys.morningPlan] ?: d.morningPlan,
            morningMinutes = p[Keys.morningMinutes] ?: d.morningMinutes,
            missedAlerts = p[Keys.missedAlerts] ?: d.missedAlerts,
            pendingReminder = p[Keys.pendingReminder] ?: d.pendingReminder,
            pendingMinutes = p[Keys.pendingMinutes] ?: d.pendingMinutes,
            dailySummary = p[Keys.dailySummary] ?: d.dailySummary,
            summaryMinutes = p[Keys.summaryMinutes] ?: d.summaryMinutes,
            permissionPromptShown = p[Keys.permissionPrompt] ?: d.permissionPromptShown,
            driveSyncEnabled = p[Keys.driveSync] ?: d.driveSyncEnabled,
            lastDriveSyncAt = p[Keys.lastDriveSync] ?: d.lastDriveSyncAt,
            lastFileBackupAt = p[Keys.lastFileBackup] ?: d.lastFileBackupAt,
            snoozeMinutes = p[Keys.snooze] ?: d.snoozeMinutes,
            studyTimerStartedAt = p[Keys.studyStart] ?: d.studyTimerStartedAt,
            studyTimerCourseId = p[Keys.studyCourse] ?: d.studyTimerCourseId,
            weightUnit = p[Keys.weightUnit] ?: d.weightUnit,
            restTimerAlerts = p[Keys.restAlerts] ?: d.restTimerAlerts,
            reliabilityBannerDismissed = p[Keys.reliabilityDismissed] ?: d.reliabilityBannerDismissed,
            dailyStudyGoalMinutes = p[Keys.dailyStudyGoalMinutes] ?: d.dailyStudyGoalMinutes,
            weeklyStudyGoalMinutes = p[Keys.weeklyStudyGoalMinutes] ?: d.weeklyStudyGoalMinutes,
            pomodoroFocus = p[Keys.pomodoroFocus] ?: d.pomodoroFocus,
            pomodoroShortBreak = p[Keys.pomodoroShortBreak] ?: d.pomodoroShortBreak,
            pomodoroLongBreak = p[Keys.pomodoroLongBreak] ?: d.pomodoroLongBreak,
            pomodoroLongEvery = p[Keys.pomodoroLongEvery] ?: d.pomodoroLongEvery,
            studyTimerState = p[Keys.studyTimerState] ?: d.studyTimerState,
            trainingDaysMask = p[Keys.trainingDaysMask] ?: d.trainingDaysMask,
            trainingScheduleSince = p[Keys.trainingScheduleSince] ?: d.trainingScheduleSince,
            workoutReminder = p[Keys.workoutReminder] ?: d.workoutReminder,
            workoutReminderMinutes = p[Keys.workoutReminderMinutes] ?: d.workoutReminderMinutes,
            restDayNotice = p[Keys.restDayNotice] ?: d.restDayNotice,
            missedWorkoutAlerts = p[Keys.missedWorkoutAlerts] ?: d.missedWorkoutAlerts,
            studyGoalReminder = p[Keys.studyGoalReminder] ?: d.studyGoalReminder,
            studyGoalReminderMinutes = p[Keys.studyGoalReminderMinutes] ?: d.studyGoalReminderMinutes,
            revisionReminders = p[Keys.revisionReminders] ?: d.revisionReminders,
            classReminders = p[Keys.classReminders] ?: d.classReminders,
            classReminderLeadMinutes = p[Keys.classReminderLead] ?: d.classReminderLeadMinutes,
            attendancePrompts = p[Keys.attendancePrompts] ?: d.attendancePrompts,
            attendanceTarget = p[Keys.attendanceTarget] ?: d.attendanceTarget,
            weekStart = p[Keys.weekStart] ?: d.weekStart,
            lengthUnit = p[Keys.lengthUnit] ?: d.lengthUnit
        )
    }

    val settings: Flow<AppSettings> = dataStore.data.map { read(it) }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { p ->
            val cur = read(p)
            val n = transform(cur)
            p[Keys.theme] = n.themeMode.name
            p[Keys.dynamic] = n.dynamicColor
            p[Keys.notifications] = n.notificationsEnabled
            p[Keys.habitReminders] = n.habitReminders
            p[Keys.taskReminders] = n.taskReminders
            p[Keys.deadlineAlerts] = n.deadlineAlerts
            p[Keys.deadlineLead] = n.deadlineLeadMinutes.coerceIn(5, 24 * 60)
            p[Keys.morningPlan] = n.morningPlan
            p[Keys.morningMinutes] = n.morningMinutes.coerceIn(0, 1439)
            p[Keys.missedAlerts] = n.missedAlerts
            p[Keys.pendingReminder] = n.pendingReminder
            p[Keys.pendingMinutes] = n.pendingMinutes.coerceIn(0, 1439)
            p[Keys.dailySummary] = n.dailySummary
            p[Keys.summaryMinutes] = n.summaryMinutes.coerceIn(0, 1439)
            p[Keys.permissionPrompt] = n.permissionPromptShown
            p[Keys.driveSync] = n.driveSyncEnabled
            p[Keys.lastDriveSync] = n.lastDriveSyncAt
            p[Keys.lastFileBackup] = n.lastFileBackupAt
            p[Keys.snooze] = n.snoozeMinutes.coerceIn(1, 60)
            p[Keys.studyStart] = n.studyTimerStartedAt
            p[Keys.studyCourse] = n.studyTimerCourseId
            p[Keys.weightUnit] = if (n.weightUnit == "lb") "lb" else "kg"
            p[Keys.restAlerts] = n.restTimerAlerts
            p[Keys.reliabilityDismissed] = n.reliabilityBannerDismissed
            p[Keys.dailyStudyGoalMinutes] = n.dailyStudyGoalMinutes.coerceIn(0, 24 * 60)
            p[Keys.weeklyStudyGoalMinutes] = n.weeklyStudyGoalMinutes.coerceIn(0, 7 * 24 * 60)
            p[Keys.pomodoroFocus] = n.pomodoroFocus.coerceIn(5, 120)
            p[Keys.pomodoroShortBreak] = n.pomodoroShortBreak.coerceIn(1, 30)
            p[Keys.pomodoroLongBreak] = n.pomodoroLongBreak.coerceIn(5, 60)
            p[Keys.pomodoroLongEvery] = n.pomodoroLongEvery.coerceIn(2, 8)
            p[Keys.studyTimerState] = n.studyTimerState
            p[Keys.trainingDaysMask] = n.trainingDaysMask and 0b111_1111
            p[Keys.trainingScheduleSince] = n.trainingScheduleSince
            p[Keys.workoutReminder] = n.workoutReminder
            p[Keys.workoutReminderMinutes] = n.workoutReminderMinutes.coerceIn(0, 1439)
            p[Keys.restDayNotice] = n.restDayNotice
            p[Keys.missedWorkoutAlerts] = n.missedWorkoutAlerts
            p[Keys.studyGoalReminder] = n.studyGoalReminder
            p[Keys.studyGoalReminderMinutes] = n.studyGoalReminderMinutes.coerceIn(0, 1439)
            p[Keys.revisionReminders] = n.revisionReminders
            p[Keys.classReminders] = n.classReminders
            p[Keys.classReminderLead] = n.classReminderLeadMinutes.coerceIn(0, 120)
            p[Keys.attendancePrompts] = n.attendancePrompts
            p[Keys.attendanceTarget] = n.attendanceTarget.coerceIn(0, 100)
            p[Keys.weekStart] = n.weekStart.takeIf { it in setOf("MONDAY", "SUNDAY", "SATURDAY") } ?: "MONDAY"
            p[Keys.lengthUnit] = if (n.lengthUnit == "in") "in" else "cm"
        }
    }
}
