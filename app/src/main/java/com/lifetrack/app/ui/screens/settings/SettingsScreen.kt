package com.lifetrack.app.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.AssignmentLate
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationImportant
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.BuildConfig
import com.lifetrack.app.data.prefs.AppSettings
import com.lifetrack.app.data.prefs.ThemeMode
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.TimePickerDialog
import com.lifetrack.app.util.formatMinutes
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    fun update(t: (AppSettings) -> AppSettings) = viewModelScope.launch {
        c.settings.update(t)
        c.reminders.rescheduleAll()
    }
    fun canPost() = c.notifications.canPost()
    fun canExact() = c.alarms.canScheduleExact()
    fun reschedule() = viewModelScope.launch { c.reminders.rescheduleAll() }
    fun test(alarm: Boolean) = c.reminders.scheduleTest(10, alarm)
}

private enum class TimeField { MORNING, PENDING, SUMMARY, LEAD, SNOOZE, STUDY_GOAL }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onOpenMissed: () -> Unit, onBack: (() -> Unit)? = null) {
    val vm = appViewModel { SettingsViewModel(it) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editing by remember { mutableStateOf<TimeField?>(null) }
    var choice by remember { mutableStateOf<ChoiceSpec?>(null) }
    var permissionTick by remember { mutableIntStateOf(0) }
    val canPost = remember(permissionTick) { vm.canPost() }
    val canExact = remember(permissionTick) { vm.canExact() }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permissionTick++ }

    // Re-check permissions when returning from system settings.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { permissionTick++; vm.reschedule() } }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
        )
    }, snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Header("Appearance")
            ListItem(
                headlineContent = { Text("Theme") },
                leadingContent = { Icon(Icons.Filled.DarkMode, null) },
                supportingContent = {
                    val modes = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")
                    SingleChoiceSegmentedButtonRow(Modifier.padding(top = 8.dp)) {
                        modes.forEachIndexed { i, (m, label) ->
                            SegmentedButton(selected = s.themeMode == m, onClick = { vm.update { it.copy(themeMode = m) } }, shape = SegmentedButtonDefaults.itemShape(i, modes.size)) { Text(label) }
                        }
                    }
                }
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SwitchRow(Icons.Filled.Palette, "Dynamic color", "Use colors from your wallpaper", s.dynamicColor) { v -> vm.update { it.copy(dynamicColor = v) } }
            ListItem(
                headlineContent = { Text("Week starts on") },
                leadingContent = { Icon(Icons.Filled.CalendarMonth, null) },
                supportingContent = {
                    val days = listOf("MONDAY" to "Monday", "SUNDAY" to "Sunday", "SATURDAY" to "Saturday")
                    SingleChoiceSegmentedButtonRow(Modifier.padding(top = 8.dp)) {
                        days.forEachIndexed { i, (d, label) ->
                            SegmentedButton(selected = s.weekStart == d, onClick = { vm.update { it.copy(weekStart = d) } }, shape = SegmentedButtonDefaults.itemShape(i, days.size)) { Text(label) }
                        }
                    }
                }
            )

            Header("Reminders when the app is closed")
            ReliabilitySection(permissionTick, onChanged = { permissionTick++ }) { alarm ->
                vm.test(alarm)
                scope.launch { snackbar.showSnackbar(if (alarm) "Test alarm in 10 seconds. Close the app or lock the phone." else "Test reminder in 10 seconds. Close the app to check.") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("Notifications")
            SwitchRow(Icons.Filled.Notifications, "Enable reminders", "Master switch for all LifeTrack notifications", s.notificationsEnabled) { v -> vm.update { it.copy(notificationsEnabled = v) } }
            val on = s.notificationsEnabled
            SwitchRow(Icons.Filled.Repeat, "Habit reminders", "At each habit's reminder time", s.habitReminders, on) { v -> vm.update { it.copy(habitReminders = v) } }
            SwitchRow(Icons.Filled.TaskAlt, "Task reminders", "At each task's reminder time", s.taskReminders, on) { v -> vm.update { it.copy(taskReminders = v) } }
            SwitchRow(Icons.Filled.Alarm, "Upcoming deadline alerts", "${s.deadlineLeadMinutes} min before a task's due time", s.deadlineAlerts, on, onClick = { editing = TimeField.LEAD }) { v -> vm.update { it.copy(deadlineAlerts = v) } }
            SwitchRow(Icons.Filled.WbSunny, "Morning plan", "Today's habits and tasks at ${formatMinutes(s.morningMinutes)}", s.morningPlan, on, onClick = { editing = TimeField.MORNING }) { v -> vm.update { it.copy(morningPlan = v) } }
            SwitchRow(Icons.Filled.NotificationImportant, "Missed-habit alerts", "What you missed yesterday, with the morning plan", s.missedAlerts, on) { v -> vm.update { it.copy(missedAlerts = v) } }
            SwitchRow(Icons.Filled.PendingActions, "Pending reminder", "If items are still pending at ${formatMinutes(s.pendingMinutes)}", s.pendingReminder, on, onClick = { editing = TimeField.PENDING }) { v -> vm.update { it.copy(pendingReminder = v) } }
            SwitchRow(Icons.Filled.Bedtime, "End-of-day summary", "Productivity report at ${formatMinutes(s.summaryMinutes)}", s.dailySummary, on, onClick = { editing = TimeField.SUMMARY }) { v -> vm.update { it.copy(dailySummary = v) } }
            ListItem(
                headlineContent = { Text("Snooze length") },
                supportingContent = { Text("${s.snoozeMinutes} minutes for alarm-style reminders") },
                leadingContent = { Icon(Icons.Filled.Snooze, null) },
                modifier = Modifier.clickable { editing = TimeField.SNOOZE }
            )
            Text(
                "Tap a row to change its time.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("Study")
            fun hours(m: Int) = if (m == 0) "Off" else com.lifetrack.app.util.formatDuration(m)
            ListItem(
                headlineContent = { Text("Daily study goal") }, supportingContent = { Text(hours(s.dailyStudyGoalMinutes)) },
                leadingContent = { Icon(Icons.Filled.School, null) },
                modifier = Modifier.clickable {
                    choice = ChoiceSpec("Daily study goal", listOf(0, 30, 60, 90, 120, 180, 240, 300, 360, 480).map { it to hours(it) }, s.dailyStudyGoalMinutes) { m -> vm.update { it.copy(dailyStudyGoalMinutes = m) } }
                }
            )
            ListItem(
                headlineContent = { Text("Weekly study goal") }, supportingContent = { Text(hours(s.weeklyStudyGoalMinutes)) },
                leadingContent = { Icon(Icons.Filled.DateRange, null) },
                modifier = Modifier.clickable {
                    choice = ChoiceSpec("Weekly study goal", listOf(0, 300, 600, 900, 1200, 1500, 1800, 2400, 3000).map { it to hours(it) }, s.weeklyStudyGoalMinutes) { m -> vm.update { it.copy(weeklyStudyGoalMinutes = m) } }
                }
            )
            SwitchRow(
                Icons.Filled.CalendarMonth, "Class reminders", if (s.classReminders) "${if (s.classReminderLeadMinutes == 0) "When" else "${s.classReminderLeadMinutes} min before"} each class in your timetable · tap to change" else "Off",
                s.classReminders,
                onClick = { choice = ChoiceSpec("Remind me before class", listOf(0, 5, 10, 15, 20, 30, 45, 60).map { it to (if (it == 0) "When it starts" else "$it min before") }, s.classReminderLeadMinutes) { m -> vm.update { it.copy(classReminderLeadMinutes = m, classReminders = true) } } }
            ) { on -> vm.update { it.copy(classReminders = on) } }
            SwitchRow(
                Icons.Filled.HowToReg, "Attendance prompts", "Ask \"Were you in class?\" when each class ends", s.attendancePrompts
            ) { on -> vm.update { it.copy(attendancePrompts = on) } }
            ListItem(
                headlineContent = { Text("Minimum attendance") }, supportingContent = { Text("${s.attendanceTarget}% · used for warnings like \"you can miss 2 more\"") },
                leadingContent = { Icon(Icons.Filled.Percent, null) },
                modifier = Modifier.clickable {
                    choice = ChoiceSpec("Minimum attendance", listOf(50, 60, 65, 70, 75, 80, 85, 90).map { it to "$it%" }, s.attendanceTarget) { m -> vm.update { it.copy(attendanceTarget = m) } }
                }
            )
            ListItem(
                headlineContent = { Text("Pomodoro") },
                supportingContent = { Text("${s.pomodoroFocus} min focus · ${s.pomodoroShortBreak} min short break · ${s.pomodoroLongBreak} min long break after every ${s.pomodoroLongEvery}") },
                leadingContent = { Icon(Icons.Filled.Timer, null) }
            )
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.AssistChip(onClick = { choice = ChoiceSpec("Focus length", listOf(15, 20, 25, 30, 40, 45, 50, 60, 90).map { it to "$it min" }, s.pomodoroFocus) { m -> vm.update { it.copy(pomodoroFocus = m) } } }, label = { Text("Focus") })
                androidx.compose.material3.AssistChip(onClick = { choice = ChoiceSpec("Short break", listOf(3, 5, 10, 15).map { it to "$it min" }, s.pomodoroShortBreak) { m -> vm.update { it.copy(pomodoroShortBreak = m) } } }, label = { Text("Short break") })
                androidx.compose.material3.AssistChip(onClick = { choice = ChoiceSpec("Long break", listOf(15, 20, 25, 30).map { it to "$it min" }, s.pomodoroLongBreak) { m -> vm.update { it.copy(pomodoroLongBreak = m) } } }, label = { Text("Long break") })
                androidx.compose.material3.AssistChip(onClick = { choice = ChoiceSpec("Long break after", (2..6).map { it to "$it focus blocks" }, s.pomodoroLongEvery) { m -> vm.update { it.copy(pomodoroLongEvery = m) } } }, label = { Text("Every") })
            }
            SwitchRow(Icons.Filled.Flag, "Daily goal reminder", "At ${formatMinutes(s.studyGoalReminderMinutes)} if today's goal isn't reached", s.studyGoalReminder, s.notificationsEnabled, onClick = { editing = TimeField.STUDY_GOAL }) { v -> vm.update { it.copy(studyGoalReminder = v) } }
            SwitchRow(Icons.Filled.Replay, "Revision, tasks & exams", "In the same check-in: topics needing revision, pending study tasks, exams in the next 3 days", s.revisionReminders, s.notificationsEnabled) { v -> vm.update { it.copy(revisionReminders = v) } }
            Text("Assignment and exam deadline reminders are set on each item.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))


            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("Backup & sync")
            BackupSection(s.driveSyncEnabled, s.lastDriveSyncAt, s.lastFileBackupAt) { m -> scope.launch { snackbar.showSnackbar(m) } }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("History")
            ListItem(
                headlineContent = { Text("Missed history") },
                supportingContent = { Text("Review missed habits and tasks, reschedule or correct them") },
                leadingContent = { Icon(Icons.Filled.AssignmentLate, null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                modifier = Modifier.clickable(onClick = onOpenMissed)
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ListItem(
                headlineContent = { Text("LifeTrack ${BuildConfig.VERSION_NAME}") },
                supportingContent = { Text("All data is stored privately on this device.") },
                leadingContent = { Icon(Icons.Filled.Info, null) }
            )
        }
    }

    when (editing) {
        TimeField.MORNING -> TimePickerDialog(s.morningMinutes, { editing = null }) { m -> vm.update { it.copy(morningMinutes = m) } }
        TimeField.PENDING -> TimePickerDialog(s.pendingMinutes, { editing = null }) { m -> vm.update { it.copy(pendingMinutes = m) } }
        TimeField.SUMMARY -> TimePickerDialog(s.summaryMinutes, { editing = null }) { m -> vm.update { it.copy(summaryMinutes = m) } }
        TimeField.SNOOZE -> SnoozeDialog(s.snoozeMinutes, { editing = null }) { m -> vm.update { it.copy(snoozeMinutes = m) } }
        TimeField.LEAD -> LeadDialog(s.deadlineLeadMinutes, { editing = null }) { m -> vm.update { it.copy(deadlineLeadMinutes = m) } }
        TimeField.STUDY_GOAL -> TimePickerDialog(s.studyGoalReminderMinutes, { editing = null }) { m -> vm.update { it.copy(studyGoalReminderMinutes = m) } }
        null -> Unit
    }
    choice?.let { ch ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { choice = null },
            title = { Text(ch.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ch.options.forEach { (v, label) ->
                        ListItem(
                            headlineContent = { Text(label) },
                            leadingContent = { androidx.compose.material3.RadioButton(selected = v == ch.current, onClick = { ch.onPick(v); choice = null }) },
                            modifier = Modifier.clickable { ch.onPick(v); choice = null }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choice = null }) { Text("Cancel") } }
        )
    }
}

private class ChoiceSpec(val title: String, val options: List<Pair<Int, String>>, val current: Int, val onPick: (Int) -> Unit)

@Composable
private fun LeadDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alert before deadline") },
        text = {
            Column {
                listOf(15, 30, 60, 120, 180, 24 * 60).forEach { m ->
                    val label = if (m < 60) "$m minutes" else if (m == 24 * 60) "1 day" else "${m / 60} hour${if (m > 60) "s" else ""}"
                    ListItem(
                        headlineContent = { Text(label) },
                        trailingContent = { if (m == current) Icon(Icons.Filled.TaskAlt, null) },
                        modifier = Modifier.clickable { onPick(m); onDismiss() }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
        modifier = Modifier.clickable(enabled = enabled) { if (onClick != null) onClick() else onChange(!checked) }
    )
}

@Composable
private fun SnoozeDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Snooze length") },
        text = {
            Column {
                listOf(5, 10, 15, 20, 30).forEach { m ->
                    ListItem(
                        headlineContent = { Text("$m minutes") },
                        leadingContent = { androidx.compose.material3.RadioButton(selected = m == current, onClick = { onPick(m); onDismiss() }) },
                        modifier = Modifier.clickable { onPick(m); onDismiss() }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
