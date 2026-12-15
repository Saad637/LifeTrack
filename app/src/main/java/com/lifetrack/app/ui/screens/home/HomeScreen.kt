package com.lifetrack.app.ui.screens.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.domain.DayStats
import com.lifetrack.app.domain.DayStatus
import com.lifetrack.app.domain.HabitStats
import com.lifetrack.app.domain.Productivity
import com.lifetrack.app.domain.Schedule
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.CheckCircle
import com.lifetrack.app.ui.components.EmptyState
import com.lifetrack.app.ui.components.ProgressRing
import com.lifetrack.app.ui.components.SectionHeader
import com.lifetrack.app.ui.components.StatCard
import com.lifetrack.app.ui.components.StatusChip
import com.lifetrack.app.ui.components.priorityColor
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatMinutes
import com.lifetrack.app.util.fullLabel
import com.lifetrack.app.util.relativeLabel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

data class HabitItem(val habit: HabitEntity, val status: DayStatus, val currentStreak: Int, val rate: Int?, val count: Int = 0)

data class HomeState(
    val loading: Boolean = true,
    val today: LocalDate = LocalDate.now(),
    val habits: List<HabitItem> = emptyList(),
    val tasksToday: List<TaskEntity> = emptyList(),
    val overdue: List<TaskEntity> = emptyList(),
    val stats: DayStats = DayStats(LocalDate.now()),
    val bestStreak: Int = 0,
    val missedYesterday: Int = 0,
    val hasAnyHabit: Boolean = false,
    val hasAnyTask: Boolean = false,
    /** Tasks completed today (whatever their due date). */
    val tasksDoneToday: List<TaskEntity> = emptyList(),
    val bestStreakHabitId: Long? = null,
    /** Every active habit with its current streak, best first. */
    val allHabitStreaks: List<HabitItem> = emptyList()
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {

    val state: StateFlow<HomeState> = combine(
        c.today, c.habits.habits, c.habits.allLogs, c.tasks.tasks, c.tasks.misses
    ) { today, habits, logs, tasks, misses -> listOf(today, habits, logs, tasks, misses) }.combine(c.habits.counts) { l, counts ->
        @Suppress("UNCHECKED_CAST") val today = l[0] as LocalDate
        @Suppress("UNCHECKED_CAST") val habits = l[1] as List<HabitEntity>
        @Suppress("UNCHECKED_CAST") val logs = l[2] as List<com.lifetrack.app.data.db.HabitLogEntity>
        @Suppress("UNCHECKED_CAST") val tasks = l[3] as List<TaskEntity>
        @Suppress("UNCHECKED_CAST") val misses = l[4] as List<com.lifetrack.app.data.db.TaskMissEntity>
        val todayCounts = counts.filter { it.date == today }.associate { it.habitId to it.count }
        val logsByHabit = logs.groupBy { it.habitId }
        val todayLogs = logs.filter { it.date == today }.associateBy { it.habitId }
        val dueToday = habits.filter { HabitStats.isDueOn(it, today) || todayLogs.containsKey(it.id) }
        val items = dueToday.map { h ->
            val hl = logsByHabit[h.id].orEmpty()
            HabitItem(h, HabitStats.dayStatus(h, today, todayLogs[h.id], today), HabitStats.streaks(hl).current, HabitStats.summary(hl).completionRate, todayCounts[h.id] ?: 0)
        }.sortedWith(compareBy<HabitItem> { it.status != DayStatus.PENDING }.thenBy { it.habit.reminderMinutes ?: Int.MAX_VALUE })
        val stats = Productivity.daily(today, today, today, habits, logs.filter { it.date == today }, tasks, misses.filter { it.date == today }).first()
        val yesterday = today.minusDays(1)
        HomeState(
            loading = false,
            today = today,
            habits = items,
            tasksToday = tasks.filter { it.dueDate == today || (it.completed && it.completedDate == today && it.dueDate != today && !it.dueDate.isBefore(today)) }
                .sortedWith(compareBy<TaskEntity> { it.completed }.thenByDescending { it.priority }.thenBy { it.dueMinutes ?: Int.MAX_VALUE }),
            overdue = tasks.filter { !it.completed && it.dueDate.isBefore(today) }.sortedBy { it.dueDate },
            stats = stats,
            bestStreak = habits.filter { it.state == com.lifetrack.app.data.db.HabitState.ACTIVE }
                .maxOfOrNull { HabitStats.streaks(logsByHabit[it.id].orEmpty()).current } ?: 0,
            bestStreakHabitId = habits.filter { it.state == com.lifetrack.app.data.db.HabitState.ACTIVE }
                .maxByOrNull { HabitStats.streaks(logsByHabit[it.id].orEmpty()).current }
                ?.takeIf { HabitStats.streaks(logsByHabit[it.id].orEmpty()).current > 0 }?.id,
            tasksDoneToday = tasks.filter { it.completed && it.completedDate == today },
            allHabitStreaks = habits.filter { it.state == com.lifetrack.app.data.db.HabitState.ACTIVE }.map { h ->
                val hl = logsByHabit[h.id].orEmpty()
                HabitItem(h, HabitStats.dayStatus(h, today, todayLogs[h.id], today), HabitStats.streaks(hl).current, HabitStats.summary(hl).completionRate)
            }.sortedByDescending { it.currentStreak },
            missedYesterday = logs.count { it.date == yesterday && it.status == LogStatus.MISSED } + misses.count { it.date == yesterday },
            hasAnyHabit = habits.isNotEmpty(),
            hasAnyTask = tasks.isNotEmpty()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun toggleHabit(id: Long) = viewModelScope.launch { c.habits.toggleToday(id) }
    fun addCount(id: Long) = viewModelScope.launch { runCatching { c.habits.addCount(id, 1) } }
    fun skipHabit(id: Long, skipped: Boolean) = viewModelScope.launch {
        c.habits.setStatus(id, c.time.today(), if (skipped) null else LogStatus.SKIPPED)
    }
    fun toggleTask(task: TaskEntity) = viewModelScope.launch { c.tasks.setCompleted(task.id, !task.completed) }
}

@Composable
fun HomeScreen(
    onAddHabit: () -> Unit,
    onAddTask: () -> Unit,
    onOpenHabit: (Long) -> Unit,
    onOpenTask: (Long) -> Unit,
    onOpenTasks: () -> Unit,
    onOpenMissed: () -> Unit,
    onOpen: (String) -> Unit = {}
) {
    val vm = appViewModel { HomeViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    val status = LocalStatusColors.current
    var sheet by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<HomeSheet?>(null) }
    sheet?.let { kind ->
        HomeDetailSheet(kind, s, vm, onDismiss = { sheet = null }, onOpenHabit = { sheet = null; onOpenHabit(it) }, onOpenTask = { sheet = null; onOpenTask(it) })
    }

    Scaffold(
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Greeting(s.today, onOpen) }
            item { ReliabilityBanner(onFix = { onOpen("settings") }) }
            item { ProgressCard(s.stats) }
            item {
                // Quick add lives in the dashboard (not a floating button) so it never covers list check buttons.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = onAddHabit, modifier = Modifier.weight(1f).height(48.dp)) {
                        Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("New habit")
                    }
                    FilledTonalButton(
                        onClick = onAddTask,
                        modifier = Modifier.weight(1f).height(48.dp),
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Icon(Icons.Filled.TaskAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("New task")
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Completed", "${s.stats.done}", Icons.Filled.CheckCircle, status.completed, Modifier.weight(1f), onClick = { sheet = HomeSheet.COMPLETED })
                    StatCard("Pending", "${s.stats.habitsPending + s.stats.tasksPending}", Icons.Filled.HourglassTop, status.pending, Modifier.weight(1f), onClick = { sheet = HomeSheet.PENDING })
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Missed yesterday", "${s.missedYesterday}", Icons.Filled.ErrorOutline, status.missed, Modifier.weight(1f), onClick = onOpenMissed)
                    StatCard("Best streak", "${s.bestStreak} 🔥", Icons.Filled.LocalFireDepartment, status.skipped, Modifier.weight(1f), onClick = { sheet = HomeSheet.STREAKS })
                }
            }
            if (!s.loading && !s.hasAnyHabit && !s.hasAnyTask) {
                item {
                    EmptyState(
                        Icons.Filled.WbSunny,
                        "Welcome to LifeTrack",
                        "Start by adding a habit you want to build or a task you need to finish today, using the buttons above."
                    ) {
                    }
                }
            }

            if (s.overdue.isNotEmpty()) {
                item {
                    SectionHeader("Overdue (${s.overdue.size})") { TextButton(onClick = onOpenTasks) { Text("Review") } }
                }
                items(s.overdue.take(5), key = { "o${it.id}" }) { t ->
                    TaskRowCompact(t, s.today, overdue = true, onToggle = { vm.toggleTask(t) }, onClick = { onOpenTask(t.id) })
                }
            }

            item { SectionHeader("Today's habits") }
            if (s.habits.isEmpty()) {
                item {
                    Text(
                        if (s.hasAnyHabit) "No habits scheduled for today. Enjoy your day!" else "No habits yet. Tap “New habit” to add one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(s.habits, key = { "h${it.habit.id}" }) { item ->
                HabitRow(
                    item,
                    onToggle = { vm.toggleHabit(item.habit.id) },
                    onSkip = { vm.skipHabit(item.habit.id, item.status == DayStatus.SKIPPED) },
                    onClick = { onOpenHabit(item.habit.id) },
                    onIncrement = { vm.addCount(item.habit.id) }
                )
            }

            item { SectionHeader("Today's tasks") { TextButton(onClick = onOpenTasks) { Text("All tasks") } } }
            if (s.tasksToday.isEmpty()) {
                item {
                    Text(
                        "No tasks due today.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(s.tasksToday, key = { "t${it.id}" }) { t ->
                TaskRowCompact(t, s.today, overdue = false, onToggle = { vm.toggleTask(t) }, onClick = { onOpenTask(t.id) })
            }
            item { SectionHeader("Study & trackers") }
            item { DashboardSwitcher(onOpen) }
            item { OverviewCard(s.today, onOpen) }
            item { ModuleCards(s.today, onOpen) }
        }
    }
}

@Composable
private fun Greeting(today: LocalDate, onOpen: (String) -> Unit) {
    val hour = LocalTime.now().hour
    val greet = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Hello"
    }
    Row(Modifier.padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(today.fullLabel(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("$greet 👋", style = MaterialTheme.typography.headlineMedium)
        }
        androidx.compose.material3.IconButton(onClick = { onOpen("analytics") }) { Icon(Icons.Filled.BarChart, "Analytics") }
        androidx.compose.material3.IconButton(onClick = { onOpen("settings") }) { Icon(Icons.Filled.Settings, "Settings") }
    }
}

@Composable
private fun ProgressCard(stats: DayStats) {
    val progress = if (stats.total == 0) 0f else stats.done.toFloat() / stats.total
    val pct = stats.score ?: 0
    val message = when {
        stats.total == 0 -> "Nothing planned yet for today"
        pct == 100 -> "Perfect day! Everything is done 🎉"
        pct >= 70 -> "Great progress, keep going!"
        pct >= 40 -> "You're halfway there"
        stats.done == 0 -> "Let's get started"
        else -> "Every step counts"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ProgressRing(
                progress, size = 104.dp, stroke = 11.dp,
                color = MaterialTheme.colorScheme.primary,
                track = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$pct%", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text("Daily progress", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(4.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(10.dp))
                Text(
                    "${stats.done} of ${stats.total} done · habits ${stats.habitsCompleted}/${stats.habitsCompleted + stats.habitsPending} · tasks ${stats.tasksCompleted}/${stats.tasksCompleted + stats.tasksPending}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
                if (stats.habitsSkipped > 0) Text(
                    "${stats.habitsSkipped} skipped (not counted)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
fun HabitRow(item: HabitItem, onToggle: () -> Unit, onSkip: (() -> Unit)?, onClick: () -> Unit, onIncrement: (() -> Unit)? = null) {
    val color = habitColor(item.habit.colorIndex)
    val status = LocalStatusColors.current
    val done = item.status == DayStatus.COMPLETED
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 36.dp).clip(RoundedCornerShape(2.dp)).background(color))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.habit.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Repeat, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(3.dp))
                    Text(
                        Schedule.describe(item.habit) + (item.habit.reminderMinutes?.takeIf { item.habit.reminderEnabled }?.let { " · ${formatMinutes(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.currentStreak > 0) {
                        Spacer(Modifier.width(8.dp))
                        Text("🔥 ${item.currentStreak}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (item.habit.measurable) {
                    val shown = if (done) maxOf(item.count, item.habit.targetCount) else item.count
                    Text(
                        "$shown / ${item.habit.targetCount}${item.habit.unit.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""}",
                        style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold
                    )
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { (shown.toFloat() / item.habit.targetCount).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = color, trackColor = color.copy(alpha = 0.18f), drawStopIndicator = {}
                    )
                }
            }
            if (item.habit.measurable && onIncrement != null && item.status == DayStatus.PENDING) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = onIncrement,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.padding(start = 6.dp).height(34.dp).semantics { contentDescription = "Add 1 to ${item.habit.name}" }
                ) { Text("+1") }
            }
            when (item.status) {
                DayStatus.SKIPPED -> StatusChip("Skipped", status.skipped, Modifier.padding(end = 6.dp))
                DayStatus.MISSED -> StatusChip("Missed", status.missed, Modifier.padding(end = 6.dp))
                else -> Unit
            }
            if (onSkip != null && (item.status == DayStatus.PENDING || item.status == DayStatus.SKIPPED)) {
                IconButton(onClick = onSkip) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = if (item.status == DayStatus.SKIPPED) "Undo skip ${item.habit.name}" else "Skip ${item.habit.name} today",
                        tint = if (item.status == DayStatus.SKIPPED) status.skipped else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            CheckCircle(done, color, onToggle, label = item.habit.name)
        }
    }
}

@Composable
fun TaskRowCompact(task: TaskEntity, today: LocalDate, overdue: Boolean, onToggle: () -> Unit, onClick: () -> Unit) {
    val status = LocalStatusColors.current
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CheckCircle(task.completed, priorityColor(task.priority), onToggle, label = task.title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                    color = if (task.completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    buildString {
                        append(task.dueDate.relativeLabel(today))
                        task.dueMinutes?.let { append(" · ${formatMinutes(it)}") }
                        append(" · ${task.priority.name.lowercase().replaceFirstChar { it.uppercase() }}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (overdue) StatusChip("Overdue", status.missed)
        }
    }
}


enum class HomeSheet { COMPLETED, PENDING, STREAKS }

/** Bottom sheet opened from the dashboard stat cards. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HomeDetailSheet(
    kind: HomeSheet,
    s: HomeState,
    vm: HomeViewModel,
    onDismiss: () -> Unit,
    onOpenHabit: (Long) -> Unit,
    onOpenTask: (Long) -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (kind) {
                HomeSheet.COMPLETED -> {
                    val habits = s.habits.filter { it.status == DayStatus.COMPLETED }
                    item { Text("Completed today (${habits.size + s.tasksDoneToday.size})", style = MaterialTheme.typography.titleLarge) }
                    if (habits.isEmpty() && s.tasksDoneToday.isEmpty()) item { SheetEmpty("Nothing completed yet today. You've got this!") }
                    if (habits.isNotEmpty()) item { SectionHeader("Habits") }
                    items(habits, key = { "ch${it.habit.id}" }) { h -> HabitRow(h, onToggle = { vm.toggleHabit(h.habit.id) }, onSkip = null, onClick = { onOpenHabit(h.habit.id) }) }
                    if (s.tasksDoneToday.isNotEmpty()) item { SectionHeader("Tasks") }
                    items(s.tasksDoneToday, key = { "ct${it.id}" }) { t -> TaskRowCompact(t, s.today, false, onToggle = { vm.toggleTask(t) }, onClick = { onOpenTask(t.id) }) }
                }
                HomeSheet.PENDING -> {
                    val habits = s.habits.filter { it.status == DayStatus.PENDING }
                    val tasks = s.tasksToday.filter { !it.completed }
                    item { Text("Still to do today (${habits.size + tasks.size})", style = MaterialTheme.typography.titleLarge) }
                    if (habits.isEmpty() && tasks.isEmpty()) item { SheetEmpty("All done for today 🎉") }
                    if (habits.isNotEmpty()) item { SectionHeader("Habits") }
                    items(habits, key = { "ph${it.habit.id}" }) { h ->
                        HabitRow(h, onToggle = { vm.toggleHabit(h.habit.id) }, onSkip = { vm.skipHabit(h.habit.id, false) }, onClick = { onOpenHabit(h.habit.id) })
                    }
                    if (tasks.isNotEmpty()) item { SectionHeader("Tasks") }
                    items(tasks, key = { "pt${it.id}" }) { t -> TaskRowCompact(t, s.today, false, onToggle = { vm.toggleTask(t) }, onClick = { onOpenTask(t.id) }) }
                    if (s.overdue.isNotEmpty()) item {
                        Text("Plus ${s.overdue.size} overdue task(s) from earlier days.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HomeSheet.STREAKS -> {
                    val ranked = s.allHabitStreaks
                    item { Text("Current streaks", style = MaterialTheme.typography.titleLarge) }
                    item { Text("Consecutive scheduled days completed. Tap a habit for its full history.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (ranked.isEmpty()) item { SheetEmpty("No active habits yet.") }
                    items(ranked, key = { "s${it.habit.id}" }) { h ->
                        androidx.compose.material3.ListItem(
                            headlineContent = { Text(h.habit.name) },
                            supportingContent = { Text("Completion ${h.rate?.let { "$it%" } ?: "—"} · ${Schedule.describe(h.habit)}") },
                            leadingContent = { Box(Modifier.size(12.dp).clip(CircleShape).background(habitColor(h.habit.colorIndex))) },
                            trailingContent = { Text("🔥 ${h.currentStreak}", style = MaterialTheme.typography.titleMedium) },
                            modifier = Modifier.clickable { onOpenHabit(h.habit.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetEmpty(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
}
