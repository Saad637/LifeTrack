package com.lifetrack.app.ui.screens.habits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.layout.size
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.domain.DayStatus
import com.lifetrack.app.domain.HabitStats
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.EmptyState
import com.lifetrack.app.ui.screens.home.HabitItem
import com.lifetrack.app.ui.screens.home.HabitRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HabitsState(val loading: Boolean = true, val items: List<HabitItem> = emptyList())

class HabitsViewModel(private val c: AppContainer) : ViewModel() {
    val state = combine(c.today, c.habits.habits, c.habits.allLogs, c.habits.counts) { today, habits, logs, counts ->
        val todayCounts = counts.filter { it.date == today }.associate { it.habitId to it.count }
        val byHabit = logs.groupBy { it.habitId }
        val todayLogs = logs.filter { it.date == today }.associateBy { it.habitId }
        HabitsState(false, habits.map { h ->
            val hl = byHabit[h.id].orEmpty()
            val s = HabitStats.summary(hl)
            HabitItem(h, HabitStats.dayStatus(h, today, todayLogs[h.id], today), s.currentStreak, s.completionRate, todayCounts[h.id] ?: 0)
        })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HabitsState())

    fun toggle(id: Long) = viewModelScope.launch { c.habits.toggleToday(id) }
    fun addCount(id: Long) = viewModelScope.launch { runCatching { c.habits.addCount(id, 1) } }
    fun move(id: Long, delta: Int) = viewModelScope.launch { c.habits.move(id, delta) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitsScreen(onAdd: () -> Unit, onOpen: (Long) -> Unit) {
    val vm = appViewModel { HabitsViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val states = listOf(HabitState.ACTIVE, HabitState.PAUSED, HabitState.ARCHIVED)
    val titles = listOf("Active", "Paused", "Archived")
    Scaffold(
        topBar = { TopAppBar(title = { Text("Habits") }) },
        floatingActionButton = { FloatingActionButton(onClick = onAdd) { Icon(Icons.Filled.Add, "Add habit") } }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                titles.forEachIndexed { i, t ->
                    val count = s.items.count { it.habit.state == states[i] }
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(if (count > 0) "$t ($count)" else t) })
                }
            }
            val list = s.items.filter { it.habit.state == states[tab] }
            if (!s.loading && list.isEmpty()) {
                when (tab) {
                    0 -> EmptyState(Icons.Filled.SelfImprovement, "No active habits", "Build consistency one habit at a time. Examples: Practice DSA, Read 10 pages, Exercise.") {
                        FilledTonalButton(onClick = onAdd) { Text("Create a habit") }
                    }
                    1 -> EmptyState(Icons.Filled.Pause, "No paused habits", "Paused habits are kept with their history but are not scheduled or counted as missed.")
                    else -> EmptyState(Icons.Filled.Archive, "No archived habits", "Archive habits you've finished with to keep their statistics without cluttering your list.")
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(list, key = { it.habit.id }) { item ->
                        Column {
                            HabitRow(
                                item,
                                onToggle = { if (item.status == DayStatus.PENDING || item.status == DayStatus.COMPLETED) vm.toggle(item.habit.id) else onOpen(item.habit.id) },
                                onSkip = null,
                                onClick = { onOpen(item.habit.id) },
                                onIncrement = { vm.addCount(item.habit.id) }
                            )
                            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                buildString {
                                    append(
                                        when (item.status) {
                                            DayStatus.COMPLETED -> "Done today"
                                            DayStatus.PENDING -> "Due today"
                                            DayStatus.SKIPPED -> "Skipped today"
                                            DayStatus.MISSED -> "Missed today"
                                            else -> "Not scheduled today"
                                        }
                                    )
                                    append(" · Completion ${item.rate?.let { "$it%" } ?: "—"}")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, top = 4.dp).weight(1f)
                            )
                            if (tab == 0 && list.size > 1) {
                                val i = list.indexOf(item)
                                IconButton(onClick = { vm.move(item.habit.id, -1) }, enabled = i > 0, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.KeyboardArrowUp, "Move ${item.habit.name} up")
                                }
                                IconButton(onClick = { vm.move(item.habit.id, 1) }, enabled = i < list.size - 1, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.KeyboardArrowDown, "Move ${item.habit.name} down")
                                }
                            }
                            }
                        }
                    }
                }
            }
        }
    }
}
