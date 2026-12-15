package com.lifetrack.app.ui.screens.missed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.DatePickerDialogCompat
import com.lifetrack.app.ui.components.EmptyState
import com.lifetrack.app.ui.components.StatusChip
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.util.relativeLabel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface MissedEntry {
    val date: LocalDate
    val title: String
    data class Habit(override val date: LocalDate, override val title: String, val habitId: Long) : MissedEntry
    data class Task(override val date: LocalDate, override val title: String, val taskId: Long, val stillOpen: Boolean, val currentDue: LocalDate) : MissedEntry
}

data class MissedState(val loading: Boolean = true, val today: LocalDate = LocalDate.now(), val groups: List<Pair<LocalDate, List<MissedEntry>>> = emptyList())

class MissedViewModel(private val c: AppContainer) : ViewModel() {
    val state = combine(c.today, c.habits.habits, c.habits.allLogs, c.tasks.tasks, c.tasks.misses) { today, habits, logs, tasks, misses ->
        val hById = habits.associateBy { it.id }
        val tById = tasks.associateBy { it.id }
        val entries = logs.filter { it.status == LogStatus.MISSED }.mapNotNull { l ->
            hById[l.habitId]?.let { MissedEntry.Habit(l.date, it.name, it.id) }
        } + misses.mapNotNull { m ->
            tById[m.taskId]?.let { MissedEntry.Task(m.date, it.title, it.id, !it.completed, it.dueDate) }
        }
        MissedState(false, today, entries.groupBy { it.date }.toSortedMap(compareByDescending { it }).map { it.key to it.value })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MissedState())

    suspend fun markHabitDone(e: MissedEntry.Habit): String? = try { c.habits.setStatus(e.habitId, e.date, LogStatus.COMPLETED); null } catch (x: IllegalArgumentException) { x.message }
    suspend fun reschedule(e: MissedEntry.Task, date: LocalDate): String? = try { c.tasks.reschedule(e.taskId, date); null } catch (x: IllegalArgumentException) { x.message }
    suspend fun completeTask(e: MissedEntry.Task) = c.tasks.setCompleted(e.taskId, true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissedScreen(onBack: () -> Unit) {
    val vm = appViewModel { MissedViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    val st = LocalStatusColors.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var reschedule by remember { mutableStateOf<MissedEntry.Task?>(null) }

    fun run(block: suspend () -> String?) = scope.launchSafe { block()?.let { snackbar.showSnackbar(it) } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("Missed history") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        }
    ) { padding ->
        if (!s.loading && s.groups.isEmpty()) {
            EmptyState(Icons.Filled.Celebration, "Nothing missed", "Habits and tasks you don't complete by the end of their day will appear here.", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.groups.forEach { (date, entries) ->
                item(key = "d$date") { Text(date.relativeLabel(s.today), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                items(entries, key = { e -> if (e is MissedEntry.Habit) "h${e.habitId}-$date" else "t${(e as MissedEntry.Task).taskId}-$date" }) { e ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusChip(if (e is MissedEntry.Habit) "Habit" else "Task", if (e is MissedEntry.Habit) st.pending else st.skipped)
                                Text("  ${e.title}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            }
                            Row {
                                when (e) {
                                    is MissedEntry.Habit -> TextButton(onClick = { run { vm.markHabitDone(e) } }) { Text("I did it (mark done)") }
                                    is MissedEntry.Task -> {
                                        if (e.stillOpen) {
                                            if (e.currentDue.isBefore(s.today)) {
                                                TextButton(onClick = { run { vm.reschedule(e, s.today) } }) { Text("Do today") }
                                                TextButton(onClick = { reschedule = e }) { Text("Reschedule") }
                                            } else Text("Rescheduled to ${e.currentDue.relativeLabel(s.today)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                                            TextButton(onClick = { run { vm.completeTask(e); null } }) { Text("Complete") }
                                        } else Text("Completed later", style = MaterialTheme.typography.bodySmall, color = st.completed, modifier = Modifier.padding(vertical = 12.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    reschedule?.let { e ->
        DatePickerDialogCompat(s.today, s.today, { reschedule = null }) { d -> run { vm.reschedule(e, d) } }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchSafe(block: suspend () -> Unit) = launch { block() }
