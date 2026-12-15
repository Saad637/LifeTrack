package com.lifetrack.app.ui.screens.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.domain.DayStatus
import com.lifetrack.app.domain.HabitStats
import com.lifetrack.app.domain.HabitSummary
import com.lifetrack.app.domain.Schedule
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.CardSection
import com.lifetrack.app.ui.components.ConfirmDialog
import com.lifetrack.app.ui.components.LabeledProgress
import com.lifetrack.app.ui.components.Legend
import com.lifetrack.app.ui.components.MonthCalendar
import com.lifetrack.app.ui.components.StatCard
import com.lifetrack.app.ui.components.StatusChip
import com.lifetrack.app.ui.components.YearHeatmap
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatMinutes
import com.lifetrack.app.util.fullLabel
import com.lifetrack.app.util.narrow
import com.lifetrack.app.util.shortLabelYear
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

data class HabitDetailState(
    val loading: Boolean = true,
    val habit: HabitEntity? = null,
    val logs: Map<LocalDate, HabitLogEntity> = emptyMap(),
    val summary: HabitSummary? = null,
    val today: LocalDate = LocalDate.now(),
    val weekCompleted: Int = 0,
    val weekDue: Int = 0,
    val monthRates: List<Pair<YearMonth, Int?>> = emptyList()
)

class HabitDetailViewModel(private val c: AppContainer, private val id: Long) : ViewModel() {
    val state = combine(c.today, c.habits.habit(id), c.habits.logsForHabit(id)) { today, habit, logs ->
        val byDate = logs.associateBy { it.date }
        val last7 = logs.filter { !it.date.isBefore(today.minusDays(6)) }
        val year = today.year
        HabitDetailState(
            loading = false,
            habit = habit,
            logs = byDate,
            summary = HabitStats.summary(logs),
            today = today,
            weekCompleted = last7.count { it.status == LogStatus.COMPLETED },
            weekDue = last7.count { it.status != LogStatus.SKIPPED } +
                (if (habit != null && HabitStats.isDueOn(habit, today) && byDate[today] == null) 1 else 0),
            monthRates = (1..12).map { m ->
                val ym = YearMonth.of(year, m)
                val ml = logs.filter { YearMonth.from(it.date) == ym }
                ym to HabitStats.rate(ml.count { it.status == LogStatus.COMPLETED }, ml.count { it.status == LogStatus.MISSED })
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HabitDetailState())

    suspend fun setStatus(date: LocalDate, status: LogStatus?): String? = try {
        c.habits.setStatus(id, date, status); null
    } catch (e: IllegalArgumentException) { e.message }

    fun setState(state: HabitState) = viewModelScope.launch { c.habits.setState(id, state) }
    fun delete(after: () -> Unit) = viewModelScope.launch { c.habits.delete(id); after() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitDetailScreen(habitId: Long, onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val vm = appViewModel(key = "habit-detail-$habitId") { HabitDetailViewModel(it, habitId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val status = LocalStatusColors.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }
    var monthOffset by rememberSaveable { mutableStateOf(0L) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(s.loading, s.habit) { if (!s.loading && s.habit == null) onBack() }
    val habit = s.habit

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(habit?.name ?: "", maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { onEdit(habitId) }) { Icon(Icons.Filled.Edit, "Edit habit") }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (habit?.state == HabitState.ACTIVE) {
                            DropdownMenuItem(text = { Text("Pause") }, leadingIcon = { Icon(Icons.Filled.Pause, null) }, onClick = { menu = false; vm.setState(HabitState.PAUSED) })
                            DropdownMenuItem(text = { Text("Archive") }, leadingIcon = { Icon(Icons.Filled.Archive, null) }, onClick = { menu = false; vm.setState(HabitState.ARCHIVED) })
                        } else {
                            DropdownMenuItem(
                                text = { Text(if (habit?.state == HabitState.PAUSED) "Resume" else "Unarchive") },
                                leadingIcon = { Icon(if (habit?.state == HabitState.PAUSED) Icons.Filled.PlayArrow else Icons.Filled.Unarchive, null) },
                                onClick = { menu = false; vm.setState(HabitState.ACTIVE) }
                            )
                            if (habit?.state == HabitState.PAUSED)
                                DropdownMenuItem(text = { Text("Archive") }, leadingIcon = { Icon(Icons.Filled.Archive, null) }, onClick = { menu = false; vm.setState(HabitState.ARCHIVED) })
                        }
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; confirmDelete = true }
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (habit == null || s.summary == null) return@Scaffold
        val sum = s.summary!!
        val color = habitColor(habit.colorIndex)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                        Spacer(Modifier.width(8.dp))
                        Text(Schedule.describe(habit), style = MaterialTheme.typography.titleSmall)
                        if (habit.reminderEnabled && habit.reminderMinutes != null) Text(" · ⏰ ${formatMinutes(habit.reminderMinutes)}", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.width(8.dp))
                        when (habit.state) {
                            HabitState.PAUSED -> StatusChip("Paused", status.skipped)
                            HabitState.ARCHIVED -> StatusChip("Archived", MaterialTheme.colorScheme.outline)
                            else -> Unit
                        }
                    }
                    if (habit.description.isNotBlank()) Text(habit.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    Text("Started ${habit.startDate.shortLabelYear()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Current streak", "${sum.currentStreak}", Icons.Filled.LocalFireDepartment, status.skipped, Modifier.weight(1f))
                    StatCard("Longest streak", "${sum.longestStreak}", Icons.Filled.EmojiEvents, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatCard("Completion", sum.completionRate?.let { "$it%" } ?: "—", Icons.Filled.Percent, color, Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Completed", "${sum.totalCompleted}", Icons.Filled.CheckCircle, status.completed, Modifier.weight(1f))
                    StatCard("Missed", "${sum.totalMissed}", Icons.Filled.ErrorOutline, status.missed, Modifier.weight(1f))
                    StatCard("Skipped", "${sum.totalSkipped}", Icons.Filled.SkipNext, status.skipped, Modifier.weight(1f))
                }
            }
            item {
                CardSection {
                    Text("This week", style = MaterialTheme.typography.titleMedium)
                    Text("${s.weekCompleted} of ${s.weekDue} due in the last 7 days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        (6 downTo 0).forEach { back ->
                            val d = s.today.minusDays(back.toLong())
                            val ds = HabitStats.dayStatus(habit, d, s.logs[d], s.today)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(d.dayOfWeek.narrow(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape).background(statusColor(ds, color)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("${d.dayOfMonth}", style = MaterialTheme.typography.labelMedium, color = if (ds == DayStatus.NOT_SCHEDULED || ds == DayStatus.PENDING) MaterialTheme.colorScheme.onSurfaceVariant else Color.White)
                                }
                            }
                        }
                    }
                }
            }
            item {
                val month = YearMonth.from(s.today).plusMonths(monthOffset)
                CardSection {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Monthly history", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { monthOffset-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month") }
                        Text("${month.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${month.year}", style = MaterialTheme.typography.labelLarge)
                        IconButton(onClick = { monthOffset++ }, enabled = monthOffset < 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month") }
                    }
                    val ml = s.logs.values.filter { YearMonth.from(it.date) == month }
                    Text(
                        "${ml.count { it.status == LogStatus.COMPLETED }} completed · ${ml.count { it.status == LogStatus.MISSED }} missed · ${ml.count { it.status == LogStatus.SKIPPED }} skipped",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    MonthCalendar(
                        month = month,
                        today = s.today,
                        cellColor = { d ->
                            when (HabitStats.dayStatus(habit, d, s.logs[d], s.today)) {
                                DayStatus.COMPLETED -> status.completed
                                DayStatus.MISSED -> status.missed
                                DayStatus.SKIPPED -> status.skipped
                                DayStatus.PENDING, DayStatus.FUTURE -> color.copy(alpha = 0.25f)
                                DayStatus.NOT_SCHEDULED -> null
                            }
                        },
                        cellLabel = { d -> HabitStats.dayStatus(habit, d, s.logs[d], s.today).name.lowercase() },
                        onDayClick = { d -> if (!d.isBefore(habit.startDate)) selectedDate = d }
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Legend("Done", status.completed); Legend("Missed", status.missed); Legend("Skipped", status.skipped); Legend("Due", color.copy(alpha = 0.4f))
                    }
                    Text("Tap a past day to correct its status.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }
            item {
                CardSection {
                    Text("Yearly progress · ${s.today.year}", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    YearHeatmap(s.today.year, s.today) { d ->
                        when (s.logs[d]?.status) {
                            LogStatus.COMPLETED -> 100
                            LogStatus.MISSED -> 10
                            LogStatus.SKIPPED -> 50
                            null -> null
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    s.monthRates.filter { it.second != null }.forEach { (ym, r) ->
                        LabeledProgress(ym.month.getDisplayName(TextStyle.FULL, Locale.getDefault()), r, color)
                    }
                    if (s.monthRates.all { it.second == null }) Text("No history yet this year.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    selectedDate?.let { d ->
        val isToday = d == s.today
        AlertDialog(
            onDismissRequest = { selectedDate = null },
            title = { Text(d.fullLabel()) },
            text = { Text("Set the status for this day.", textAlign = TextAlign.Start) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    val choose: (LogStatus?) -> Unit = { st ->
                        selectedDate = null
                        scope.launch { vm.setStatus(d, st)?.let { snackbar.showSnackbar(it) } }
                    }
                    TextButton(onClick = { choose(LogStatus.COMPLETED) }) { Text("Completed") }
                    TextButton(onClick = { choose(LogStatus.SKIPPED) }) { Text("Skipped") }
                    if (isToday) TextButton(onClick = { choose(null) }) { Text("Not done yet") }
                    else TextButton(onClick = { choose(LogStatus.MISSED) }) { Text("Missed") }
                    TextButton(onClick = { selectedDate = null }) { Text("Cancel") }
                }
            }
        )
    }
    if (confirmDelete) ConfirmDialog(
        title = "Delete habit?",
        message = "This permanently deletes “${habit?.name}” and its history. Other habits and tasks are not affected. Tip: archive it instead to keep its statistics.",
        confirmLabel = "Delete",
        destructive = true,
        onConfirm = { vm.delete(onBack) },
        onDismiss = { confirmDelete = false }
    )
}

@Composable
private fun statusColor(ds: DayStatus, habitColor: Color): Color {
    val s = LocalStatusColors.current
    return when (ds) {
        DayStatus.COMPLETED -> s.completed
        DayStatus.MISSED -> s.missed
        DayStatus.SKIPPED -> s.skipped
        DayStatus.PENDING, DayStatus.FUTURE -> habitColor.copy(alpha = 0.25f)
        DayStatus.NOT_SCHEDULED -> MaterialTheme.colorScheme.surfaceContainer
    }
}
