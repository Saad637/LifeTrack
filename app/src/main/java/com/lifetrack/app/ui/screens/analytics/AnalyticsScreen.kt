package com.lifetrack.app.ui.screens.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.domain.Analytics
import com.lifetrack.app.domain.AnalyticsResult
import com.lifetrack.app.domain.DayStats
import com.lifetrack.app.domain.Period
import com.lifetrack.app.domain.PeriodRange
import com.lifetrack.app.domain.Trend
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.CardSection
import com.lifetrack.app.ui.components.CompletedMissedBarChart
import com.lifetrack.app.ui.components.EmptyState
import com.lifetrack.app.ui.components.HeatLegend
import com.lifetrack.app.ui.components.LabeledProgress
import com.lifetrack.app.ui.components.LineChart
import com.lifetrack.app.ui.components.MonthCalendar
import com.lifetrack.app.ui.components.ProgressRing
import com.lifetrack.app.ui.components.StatCard
import com.lifetrack.app.ui.components.YearHeatmap
import com.lifetrack.app.ui.components.heatColor
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.narrow
import com.lifetrack.app.util.short
import com.lifetrack.app.util.shortLabel
import com.lifetrack.app.util.shortLabelYear
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

data class AnalyticsUi(val loading: Boolean = true, val result: AnalyticsResult? = null, val today: LocalDate = LocalDate.now(), val isCurrent: Boolean = true)

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(private val c: AppContainer) : ViewModel() {
    private val selection = MutableStateFlow(Period.WEEK to c.time.today())

    val ui = combine(selection, c.today) { sel, today -> Triple(sel.first, sel.second, today) }
        .flatMapLatest { (period, anchor, today) ->
            val range = PeriodRange.of(period, anchor)
            val prev = range.previous()
            combine(
                c.habits.habits,
                c.habits.logsInRange(prev.start, range.end),
                c.tasks.tasksInRange(prev.start, range.end),
                c.tasks.missesInRange(prev.start, range.end)
            ) { habits, logs, tasks, misses ->
                AnalyticsUi(false, Analytics.compute(range, today, habits, logs, tasks, misses), today, range.contains(today))
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalyticsUi())

    val period get() = selection.value.first
    fun setPeriod(p: Period) = selection.update { p to c.time.today() }
    fun previous() = selection.update { (p, a) -> p to PeriodRange.of(p, a).previous().start }
    fun next() = selection.update { (p, a) ->
        val n = PeriodRange.of(p, a).next()
        if (n.start.isAfter(c.time.today())) p to a else p to n.start
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(onBack: (() -> Unit)? = null) {
    val vm = appViewModel { AnalyticsViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val r = ui.result
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Analytics") },
            navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
        )
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val periods = listOf(Period.WEEK to "Weekly", Period.MONTH to "Monthly", Period.YEAR to "Yearly")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    periods.forEachIndexed { i, (p, label) ->
                        SegmentedButton(
                            selected = (r?.range?.period ?: vm.period) == p,
                            onClick = { vm.setPeriod(p) },
                            shape = SegmentedButtonDefaults.itemShape(i, periods.size)
                        ) { Text(label) }
                    }
                }
            }
            if (r == null) return@LazyColumn
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = vm::previous) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous period") }
                    Text(rangeLabel(r), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconButton(onClick = vm::next, enabled = !ui.isCurrent) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next period") }
                }
            }
            if (r.trackedDays == 0) {
                item { EmptyState(Icons.Filled.Insights, "No habit or task data for this period", "Complete habits and tasks to see your progress here. Charts use only your saved records.") }
                item { StudySummary(r.range.start, r.range.end) }
                return@LazyColumn
            }
            item { SummaryCard(r) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val st = LocalStatusColors.current
                    StatCard("Habits done", "${r.habitsCompleted}", Icons.Filled.CheckCircle, st.completed, Modifier.weight(1f))
                    StatCard("Habits missed", "${r.habitsMissed}", Icons.Filled.ErrorOutline, st.missed, Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val st = LocalStatusColors.current
                    StatCard("Tasks completed", "${r.tasksCompleted}", Icons.Filled.TaskAlt, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatCard("Tasks missed", "${r.tasksMissed}", Icons.Filled.ErrorOutline, st.skipped, Modifier.weight(1f))
                }
            }
            when (r.range.period) {
                Period.WEEK -> weekly(r, ui.today)
                Period.MONTH -> monthly(r, ui.today)
                Period.YEAR -> yearly(r, ui.today)
            }
            if (r.habitConsistency.isNotEmpty()) item {
                CardSection {
                    Text("Habit consistency", style = MaterialTheme.typography.titleMedium)
                    Text("Completion rate per habit in this period (skipped days excluded)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    r.habitConsistency.forEach { h ->
                        LabeledProgress(h.name, h.rate, habitColor(h.colorIndex), trailing = "${h.rate?.let { "$it%" } ?: "—"} · ${h.completed}/${h.completed + h.missed}")
                    }
                }
            }
            item { StudySummary(r.range.start, r.range.end) }
        }
    }
}

private fun rangeLabel(r: AnalyticsResult): String = when (r.range.period) {
    Period.WEEK -> "${r.range.start.shortLabel()} – ${r.range.end.shortLabelYear()}"
    Period.MONTH -> "${r.range.start.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${r.range.start.year}"
    Period.YEAR -> "${r.range.start.year}"
}

@Composable
private fun SummaryCard(r: AnalyticsResult) {
    val st = LocalStatusColors.current
    CardSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProgressRing((r.overallRate ?: 0) / 100f, size = 96.dp, stroke = 10.dp) {
                Text("${r.overallRate ?: 0}%", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Overall completion", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Habits ${r.habitRate?.let { "$it%" } ?: "—"} · ${r.trackedDays} tracked days · ${r.perfectDays} perfect",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                val (icon, color, text) = when (r.trend) {
                    Trend.IMPROVING -> Triple(Icons.AutoMirrored.Filled.TrendingUp, st.completed, "Improving")
                    Trend.DECLINING -> Triple(Icons.AutoMirrored.Filled.TrendingDown, st.missed, "Declining")
                    Trend.STABLE -> Triple(Icons.AutoMirrored.Filled.TrendingFlat, MaterialTheme.colorScheme.primary, "Stable")
                    Trend.NOT_ENOUGH_DATA -> Triple(Icons.AutoMirrored.Filled.TrendingFlat, MaterialTheme.colorScheme.outline, "Not enough data for a trend")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = color)
                    Spacer(Modifier.width(6.dp))
                    Text(text, color = color, style = MaterialTheme.typography.labelLarge)
                }
                r.changeFromPrevious?.let { ch ->
                    val word = when (r.range.period) { Period.WEEK -> "last week"; Period.MONTH -> "last month"; Period.YEAR -> "last year" }
                    Text(
                        (if (ch >= 0) "▲ +$ch" else "▼ $ch") + " points vs $word (${r.previousRate}%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (ch >= 0) st.completed else st.missed
                    )
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.weekly(r: AnalyticsResult, today: LocalDate) {
    item {
        CardSection {
            Text("Daily completion %", style = MaterialTheme.typography.titleMedium)
            LineChart(r.days.map { it.score }, r.days.map { it.date.dayOfWeek.narrow() })
        }
    }
    item {
        CardSection {
            Text("Completed vs missed", style = MaterialTheme.typography.titleMedium)
            Text("Habits and tasks per day", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CompletedMissedBarChart(
                r.days.map { it.done },
                r.days.map { it.habitsMissed + it.tasksMissed },
                r.days.map { it.date.dayOfWeek.narrow() }
            )
        }
    }
    item { DayTable(r.days, today) }
}

private fun androidx.compose.foundation.lazy.LazyListScope.monthly(r: AnalyticsResult, today: LocalDate) {
    item {
        CardSection {
            Text("Productivity trend", style = MaterialTheme.typography.titleMedium)
            LineChart(r.days.map { it.score }, r.days.map { "${it.date.dayOfMonth}" }, labelEvery = 5)
        }
    }
    item {
        CardSection {
            Text("Consistency calendar", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val byDate = r.days.associateBy { it.date }
            MonthCalendar(
                YearMonth.from(r.range.start), today,
                cellColor = { d -> byDate[d]?.score?.let { heatColor(it) } },
                cellLabel = { d -> byDate[d]?.score?.let { "$it%" } ?: "no data" }
            )
            Spacer(Modifier.height(8.dp))
            HeatLegend()
        }
    }
    item {
        CardSection {
            Text("Completed vs missed", style = MaterialTheme.typography.titleMedium)
            CompletedMissedBarChart(
                r.days.map { it.done }, r.days.map { it.habitsMissed + it.tasksMissed },
                r.days.map { "${it.date.dayOfMonth}" }, labelEvery = 5
            )
        }
    }
    item { BestWorst(r) }
}

private fun androidx.compose.foundation.lazy.LazyListScope.yearly(r: AnalyticsResult, today: LocalDate) {
    item {
        CardSection {
            Text("Monthly productivity", style = MaterialTheme.typography.titleMedium)
            LineChart(r.months.map { it.rate }, r.months.map { it.month.month.short().take(1) })
        }
    }
    item {
        CardSection {
            Text("Completed vs missed per month", style = MaterialTheme.typography.titleMedium)
            CompletedMissedBarChart(
                r.months.map { it.habitsCompleted + it.tasksCompleted },
                r.months.map { it.habitsMissed + it.tasksMissed },
                r.months.map { it.month.month.short().take(1) }
            )
        }
    }
    item {
        CardSection {
            Text("Long-term consistency", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val byDate = r.days.associateBy { it.date }
            YearHeatmap(r.range.start.year, today) { d -> byDate[d]?.score }
            Spacer(Modifier.height(8.dp))
            HeatLegend()
        }
    }
    item {
        val st = LocalStatusColors.current
        CardSection {
            Text("Month by month", style = MaterialTheme.typography.titleMedium)
            Text("Change compared with the previous month", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            r.months.filter { it.rate != null }.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()), Modifier.weight(1f))
                    Text("${m.rate}%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(56.dp))
                    val ch = m.changeFromPrevious
                    Text(
                        when { ch == null -> "—"; ch > 0 -> "▲ +$ch"; ch < 0 -> "▼ $ch"; else -> "= 0" },
                        color = when { ch == null || ch == 0 -> MaterialTheme.colorScheme.onSurfaceVariant; ch > 0 -> st.completed; else -> st.missed },
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.width(64.dp)
                    )
                }
            }
        }
    }
    item { BestWorst(r) }
}

@Composable
private fun BestWorst(r: AnalyticsResult) {
    if (r.bestDays.isEmpty()) return
    val st = LocalStatusColors.current
    CardSection {
        Text("Best days", style = MaterialTheme.typography.titleMedium)
        r.bestDays.forEach { DayLine(it, st.completed) }
        Spacer(Modifier.height(8.dp))
        Text("Days to improve", style = MaterialTheme.typography.titleMedium)
        r.worstDays.forEach { DayLine(it, st.missed) }
    }
}

@Composable
private fun DayLine(d: DayStats, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(d.date.shortLabelYear(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text("${d.done}/${d.total - d.habitsPending - d.tasksPending} done", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
        Text("${d.score ?: 0}%", color = color, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun DayTable(days: List<DayStats>, today: LocalDate) {
    CardSection {
        Text("Day by day", style = MaterialTheme.typography.titleMedium)
        days.forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " ${d.date.dayOfMonth}", Modifier.weight(1f))
                if (d.date.isAfter(today)) Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Text("✓${d.done}  ✗${d.habitsMissed + d.tasksMissed}" + if (d.date == today) "  ⏳${d.habitsPending + d.tasksPending}" else "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 12.dp))
                    Text(d.score?.let { "$it%" } ?: "—", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Study time, sessions and graded marks for the selected period. */
@Composable
private fun StudySummary(from: java.time.LocalDate, to: java.time.LocalDate) {
    val c = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.lifetrack.app.LifeTrackApp).container
    val sessions by c.study.sessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val minutes = com.lifetrack.app.domain.StudyStats.minutesBetween(sessions, from, to)
    val studyDays = sessions.filter { it.date in from..to }.map { it.date }.distinct().size
    val academic = tasks.filter { it.kind.academic && it.dueDate in from..to }
    if (minutes == 0 && academic.isEmpty()) return
    CardSection {
        Text("Study", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
            StatCard("Study time", com.lifetrack.app.util.formatDuration(minutes), Icons.Filled.Insights, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            StatCard("Days studied", "$studyDays", Icons.Filled.CheckCircle, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
        }
        if (academic.isNotEmpty()) {
            val done = academic.count { it.completed }
            LabeledProgress("Assignments & exams done", if (academic.isEmpty()) null else done * 100 / academic.size, MaterialTheme.colorScheme.primary, trailing = "$done/${academic.size}")
            com.lifetrack.app.domain.StudyStats.averageScore(academic)?.let { LabeledProgress("Average marks", it, MaterialTheme.colorScheme.tertiary) }
        }
    }
}
