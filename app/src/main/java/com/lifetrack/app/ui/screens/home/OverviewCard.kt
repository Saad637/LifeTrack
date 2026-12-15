package com.lifetrack.app.ui.screens.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.domain.Overview
import com.lifetrack.app.domain.Period
import com.lifetrack.app.domain.PeriodRange
import com.lifetrack.app.domain.weekStartDay
import com.lifetrack.app.ui.components.CardSection
import com.lifetrack.app.ui.components.SimpleBarChart
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.util.formatDuration
import java.time.LocalDate

/** Quick switch between the individual dashboards. */
@Composable
fun DashboardSwitcher(onOpen: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple("Study", Icons.Filled.School, "study"),
            Triple("Habits", Icons.Filled.Repeat, "habits"),
            Triple("Tasks", Icons.Filled.Checklist, "tasks"),
            Triple("Analytics", Icons.Filled.Insights, "analytics")
        ).forEach { (label, icon, route) ->
            AssistChip(onClick = { onOpen(route) }, label = { Text(label) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) })
        }
    }
}

/**
 * Combined overview of habits, general tasks and study for today, this week or this month.
 * Study items are counted in Study only, never again as general tasks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewCard(today: LocalDate, onOpen: (String) -> Unit) {
    val c = (LocalContext.current.applicationContext as LifeTrackApp).container
    val habits by c.habits.habits.collectAsStateWithLifecycle(initialValue = emptyList())
    val logs by c.habits.allLogs.collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val misses by c.tasks.misses.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by c.study.sessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by c.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val s = settings ?: return
    var period by remember { mutableStateOf<Period?>(null) }
    val first = weekStartDay(s.weekStart)
    val (from, to) = when (period) {
        null -> today to today
        Period.WEEK -> PeriodRange.of(Period.WEEK, today, first).let { it.start to it.end }
        else -> PeriodRange.of(Period.MONTH, today, first).let { it.start to it.end }
    }
    val o = remember(from, to, today, habits, logs, tasks, misses, sessions, s) {
        Overview.compute(from, to, today, habits, logs, tasks, misses, sessions)
    }
    CardSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Overview", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf<Pair<Period?, String>>(null to "Today", Period.WEEK to "Week", Period.MONTH to "Month").forEachIndexed { i, (p, label) ->
                SegmentedButton(selected = period == p, onClick = { period = p }, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(label) }
            }
        }
        if (period == null) {
            val d = o.days.first()
            OverviewGrid(
                listOf(
                    Tile("Habits", "${d.habitsDone}/${d.habitsDue}", Icons.Filled.Repeat, MaterialTheme.colorScheme.primary) { onOpen("habits") },
                    Tile("Tasks", "${d.tasksDone}/${d.tasksDue}", Icons.Filled.Checklist, MaterialTheme.colorScheme.secondary) { onOpen("tasks") },
                    Tile("Study", formatDuration(d.studyMinutes) + if (s.dailyStudyGoalMinutes > 0) " / ${formatDuration(s.dailyStudyGoalMinutes)}" else "", Icons.Filled.School, MaterialTheme.colorScheme.tertiary) { onOpen("study") },
                    Tile("Productivity", d.score?.let { "$it%" } ?: "–", Icons.Filled.Bolt, LocalStatusColors.current.completed) { onOpen("analytics") }
                )
            )
        } else {
            OverviewGrid(
                listOf(
                    Tile("Productivity", o.score?.let { "$it%" } ?: "–", Icons.Filled.Bolt, MaterialTheme.colorScheme.primary) { onOpen("analytics") },
                    Tile("Study", formatDuration(o.studyMinutes), Icons.Filled.School, MaterialTheme.colorScheme.tertiary) { onOpen("study") },
                    Tile("Tasks", "${o.tasksDone}/${o.tasksDue}", Icons.Filled.Checklist, LocalStatusColors.current.completed) { onOpen("tasks") },
                    Tile("Habits", o.habitRate?.let { "$it%" } ?: "–", Icons.Filled.Repeat, MaterialTheme.colorScheme.secondary) { onOpen("habits") }
                )
            )
            Text(
                "Studied on ${o.studyDays} of ${o.elapsedDays} days (${o.studyConsistency?.let { "$it%" } ?: "–"}) · habits ${o.habitsDone}/${o.habitsDue}",
                style = MaterialTheme.typography.bodySmall
            )
            if (period == Period.MONTH) {
                val labels = o.days.map { "${it.date.dayOfMonth}" }
                val every = 5
                MiniSeries("Productivity %", o.days.map { (it.score ?: 0).toDouble() }, labels, every, MaterialTheme.colorScheme.primary) { "${it.toInt()}" }
                MiniSeries("Study hours", o.days.map { it.studyMinutes / 60.0 }, labels, every, MaterialTheme.colorScheme.tertiary) { com.lifetrack.app.util.formatNumber(it) }
                MiniSeries("Habits completed", o.days.map { it.habitsDone.toDouble() }, labels, every, MaterialTheme.colorScheme.secondary) { "${it.toInt()}" }
            }
            Text("Study time = timer focus time + logged time. Study items are counted in Study, not as general tasks.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class Tile(val label: String, val value: String, val icon: ImageVector, val color: Color, val onClick: () -> Unit)

@Composable
private fun OverviewGrid(tiles: List<Tile>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    OutlinedCard(onClick = t.onClick, modifier = Modifier.weight(1f)) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(t.icon, null, tint = t.color, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(t.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(t.value, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniSeries(title: String, values: List<Double>, labels: List<String>, every: Int, color: Color, format: (Double) -> String) {
    Text(title, style = MaterialTheme.typography.labelMedium)
    SimpleBarChart(values, labels, color = color, height = 80.dp, labelEvery = every, showValues = false, format = format)
}
