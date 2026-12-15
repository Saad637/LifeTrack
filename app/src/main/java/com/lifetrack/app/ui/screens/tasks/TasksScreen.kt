package com.lifetrack.app.ui.screens.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Upcoming
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.CheckCircle
import com.lifetrack.app.ui.components.ConfirmDialog
import com.lifetrack.app.ui.components.DatePickerDialogCompat
import com.lifetrack.app.ui.components.EmptyState
import com.lifetrack.app.ui.components.StatusChip
import com.lifetrack.app.ui.components.priorityColor
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.util.formatMinutes
import com.lifetrack.app.util.relativeLabel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class TasksState(
    val loading: Boolean = true,
    val today: LocalDate = LocalDate.now(),
    val todayTasks: List<TaskEntity> = emptyList(),
    val upcoming: List<TaskEntity> = emptyList(),
    val overdue: List<TaskEntity> = emptyList(),
    val completed: List<TaskEntity> = emptyList(),
    val missCounts: Map<Long, Int> = emptyMap()
)

class TasksViewModel(private val c: AppContainer) : ViewModel() {
    val state = combine(c.today, c.tasks.tasks, c.tasks.misses) { today, tasks, misses ->
        val open = tasks.filter { !it.completed }
        val byPriority = compareByDescending<TaskEntity> { it.priority }.thenBy { it.dueMinutes ?: Int.MAX_VALUE }
        TasksState(
            loading = false,
            today = today,
            todayTasks = open.filter { it.dueDate == today }.sortedWith(byPriority),
            upcoming = open.filter { it.dueDate.isAfter(today) }.sortedWith(compareBy<TaskEntity> { it.dueDate }.then(byPriority)),
            overdue = open.filter { it.dueDate.isBefore(today) }.sortedWith(compareBy<TaskEntity> { it.dueDate }.then(byPriority)),
            completed = tasks.filter { it.completed }.sortedByDescending { it.completedAt ?: 0 },
            missCounts = misses.groupingBy { it.taskId }.eachCount()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TasksState())

    fun toggle(t: TaskEntity) = viewModelScope.launch { c.tasks.setCompleted(t.id, !t.completed) }
    fun delete(t: TaskEntity) = viewModelScope.launch { c.tasks.delete(t.id) }
    suspend fun reschedule(t: TaskEntity, date: LocalDate): String? = try {
        c.tasks.reschedule(t.id, date); null
    } catch (e: IllegalArgumentException) { e.message }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(onAdd: () -> Unit, onEdit: (Long) -> Unit, initialTab: Int = 0) {
    val vm = appViewModel { TasksViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var toDelete by remember { mutableStateOf<TaskEntity?>(null) }
    var toReschedule by remember { mutableStateOf<TaskEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val tabs = listOf("Today" to s.todayTasks, "Upcoming" to s.upcoming, "Overdue" to s.overdue, "Completed" to s.completed)

    Scaffold(
        topBar = { TopAppBar(title = { Text("Tasks") }) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { FloatingActionButton(onClick = onAdd) { Icon(Icons.Filled.Add, "Add task") } }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp) {
                tabs.forEachIndexed { i, (title, list) ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(if (list.isNotEmpty()) "$title (${list.size})" else title) })
                }
            }
            val list = tabs[tab].second
            if (!s.loading && list.isEmpty()) {
                when (tab) {
                    0 -> EmptyState(Icons.Filled.Today, "Nothing due today", "Add a task for today, or check your upcoming tasks.")
                    1 -> EmptyState(Icons.Filled.Upcoming, "No upcoming tasks", "Plan ahead by adding tasks with a future due date.")
                    2 -> EmptyState(Icons.Filled.DoneAll, "No overdue tasks", "Great job staying on top of your deadlines!")
                    else -> EmptyState(Icons.Filled.EventBusy, "No completed tasks yet", "Tasks you complete will appear here.")
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (tab == 2) item {
                        Text(
                            "These tasks passed their due date without being completed. They're recorded as missed in your statistics. Complete or reschedule them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(list, key = { it.id }) { t ->
                        TaskCard(
                            t, s.today, s.missCounts[t.id] ?: 0,
                            onToggle = { vm.toggle(t) },
                            onEdit = { onEdit(t.id) },
                            onDelete = { toDelete = t },
                            onReschedule = { toReschedule = t },
                            onMoveToday = { scope.launch { vm.reschedule(t, s.today)?.let { snackbar.showSnackbar(it) } } }
                        )
                    }
                }
            }
        }
    }
    toDelete?.let { t ->
        ConfirmDialog("Delete task?", "“${t.title}” will be permanently deleted.", "Delete", onConfirm = { vm.delete(t) }, onDismiss = { toDelete = null }, destructive = true)
    }
    toReschedule?.let { t ->
        DatePickerDialogCompat(
            initial = if (t.dueDate.isBefore(s.today)) s.today else t.dueDate,
            minDate = s.today,
            onDismiss = { toReschedule = null },
            onConfirm = { d -> scope.launch { vm.reschedule(t, d)?.let { snackbar.showSnackbar(it) } } }
        )
    }
}

@Composable
fun TaskCard(
    t: TaskEntity,
    today: LocalDate,
    missCount: Int,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReschedule: () -> Unit,
    onMoveToday: () -> Unit
) {
    val status = LocalStatusColors.current
    val overdue = !t.completed && t.dueDate.isBefore(today)
    var menu by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onEdit),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            CheckCircle(t.completed, priorityColor(t.priority), onToggle, label = t.title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    t.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (t.completed) TextDecoration.LineThrough else null
                )
                if (t.description.isNotBlank()) Text(t.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusChip(t.priority.name.lowercase().replaceFirstChar { it.uppercase() }, priorityColor(t.priority))
                    Text(
                        (if (t.completed) "Done ${t.completedDate?.relativeLabel(today) ?: ""}" else "Due ${t.dueDate.relativeLabel(today)}") +
                            (t.dueMinutes?.takeIf { !t.completed }?.let { " · ${formatMinutes(it)}" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (overdue) status.missed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (overdue) StatusChip("Missed", status.missed)
                    else if (missCount > 0 && !t.completed) StatusChip("Rescheduled", status.skipped)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Task options for ${t.title}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { menu = false; onEdit() })
                    if (!t.completed && t.dueDate != today) DropdownMenuItem(text = { Text("Move to today") }, leadingIcon = { Icon(Icons.Filled.Today, null) }, onClick = { menu = false; onMoveToday() })
                    if (!t.completed) DropdownMenuItem(text = { Text("Reschedule…") }, leadingIcon = { Icon(Icons.Filled.CalendarMonth, null) }, onClick = { menu = false; onReschedule() })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
