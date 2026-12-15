package com.lifetrack.app.ui.screens.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.CourseEntity
import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.domain.StudyStats
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.CardSection
import com.lifetrack.app.ui.components.ConfirmDialog
import com.lifetrack.app.ui.components.SectionHeader
import com.lifetrack.app.ui.components.SimpleBarChart
import com.lifetrack.app.ui.components.StatCard
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatDuration
import com.lifetrack.app.util.formatNumber
import com.lifetrack.app.util.shortLabel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class CourseDetailState(
    val course: CourseEntity? = null,
    val missing: Boolean = false,
    val today: LocalDate = LocalDate.now(),
    val upcoming: List<TaskEntity> = emptyList(),
    val done: List<TaskEntity> = emptyList(),
    val sessions: List<StudySessionEntity> = emptyList(),
    val weekly: List<Pair<LocalDate, Int>> = emptyList(),
    val weekMinutes: Int = 0,
    val totalMinutes: Int = 0,
    val avgScore: Int? = null,
    val topics: List<com.lifetrack.app.data.db.TopicEntity> = emptyList(),
    val progress: com.lifetrack.app.domain.SyllabusProgress = com.lifetrack.app.domain.SyllabusProgress(0, 0, 0, 0)
)

class CourseDetailViewModel(private val c: AppContainer, private val id: Long) : ViewModel() {
    val state: StateFlow<CourseDetailState> = combine(c.today, c.study.course(id), c.tasks.tasks, c.study.sessions, c.study.topics) { today, course, tasks, sessions, allTopics ->
        if (course == null) return@combine CourseDetailState(missing = true)
        val items = tasks.filter { it.courseId == id }
        val mine = sessions.filter { it.courseId == id }
        val weekly = StudyStats.weekly(sessions, today, 8, id)
        CourseDetailState(
            course = course, today = today,
            upcoming = items.filter { !it.completed }.sortedBy { it.dueDate },
            done = items.filter { it.completed }.sortedByDescending { it.completedAt ?: 0 },
            sessions = mine.take(20),
            weekly = weekly,
            weekMinutes = weekly.last().second,
            totalMinutes = mine.sumOf { it.minutes },
            avgScore = StudyStats.averageScore(items),
            topics = allTopics.filter { it.courseId == id },
            progress = com.lifetrack.app.domain.StudyAnalytics.progress(id, allTopics)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CourseDetailState())

    fun toggle(t: TaskEntity) = viewModelScope.launch { c.tasks.setCompleted(t.id, !t.completed) }
    fun delete() = viewModelScope.launch { c.study.deleteCourse(id) }
    fun archive(a: Boolean) = viewModelScope.launch { c.study.setArchived(id, a) }
    fun deleteSession(sid: Long) = viewModelScope.launch { c.study.deleteSession(sid) }
    fun setScore(t: TaskEntity, score: Double?, max: Double?, onError: (String) -> Unit) = viewModelScope.launch {
        try { c.tasks.setScore(t.id, score, max) } catch (e: IllegalArgumentException) { onError(e.message ?: "Invalid") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailScreen(courseId: Long, onBack: () -> Unit, onAddItem: (Long) -> Unit, onOpenTask: (Long) -> Unit) {
    val vm = appViewModel(key = "course-$courseId") { CourseDetailViewModel(it, courseId) }
    val s by vm.state.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var grading by remember { mutableStateOf<TaskEntity?>(null) }
    if (s.missing) { onBack(); return }
    val course = s.course
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(course?.name ?: "") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { edit = true }) { Icon(Icons.Filled.Edit, "Edit course") }
                    IconButton(onClick = { vm.archive(course?.archived != true) }) {
                        Icon(if (course?.archived == true) Icons.Filled.Unarchive else Icons.Filled.Archive, if (course?.archived == true) "Unarchive" else "Archive")
                    }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete course") }
                }
            )
        }
    ) { padding ->
        if (course == null) return@Scaffold
        val color = habitColor(course.colorIndex)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    listOf(course.code, course.semester, course.instructor, if (course.creditHours > 0) "${course.creditHours} credit hours" else "",
                        course.targetDate?.let { "target ${it.shortLabel()}" } ?: "").filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (course.description.isNotBlank()) Text(course.description, style = MaterialTheme.typography.bodySmall)
            }
            item { AttendanceCard(course.id) }
            item {
                CardSection {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Syllabus progress", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(s.progress.percent?.let { "$it%" } ?: "No topics yet", style = MaterialTheme.typography.titleMedium, color = color)
                    }
                    LinearProgressIndicator(
                        progress = { (s.progress.percent ?: 0) / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = color, trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {}
                    )
                    Text(
                        "${s.progress.completed} of ${s.progress.total} topics completed · ${s.progress.inProgress} in progress · ${s.progress.needsRevision} need revision",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            syllabusItems(course.id, s.topics, color)
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(
                        if (course.weeklyGoalMinutes > 0) "This week / ${formatDuration(course.weeklyGoalMinutes)}" else "This week",
                        formatDuration(s.weekMinutes), Icons.Filled.Timer, color, Modifier.weight(1f)
                    )
                    StatCard("Average marks", s.avgScore?.let { "$it%" } ?: "—", Icons.Filled.Grade, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                }
            }
            item {
                CardSection {
                    Text("Study time, last 8 weeks (total ${formatDuration(s.totalMinutes)})", style = MaterialTheme.typography.titleSmall)
                    SimpleBarChart(s.weekly.map { it.second.toDouble() }, s.weekly.map { "${it.first.dayOfMonth}/${it.first.monthValue}" }, color = color, format = { formatDuration(it.toInt()) })
                }
            }
            item {
                SectionHeader("Upcoming (${s.upcoming.size})") {
                    TextButton(onClick = { onAddItem(courseId) }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Add") }
                }
            }
            if (s.upcoming.isEmpty()) item { Text("Nothing pending for this course.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(s.upcoming, key = { "u${it.id}" }) { t -> DeadlineRow(t, course, s.today, { vm.toggle(t) }, { onOpenTask(t.id) }) }
            if (s.done.isNotEmpty()) {
                item { SectionHeader("Completed (${s.done.size}) · tap to enter marks") }
                items(s.done, key = { "d${it.id}" }) { t -> DeadlineRow(t, course, s.today, { vm.toggle(t) }, { grading = t }) }
            }
            if (s.sessions.isNotEmpty()) {
                item { SectionHeader("Study sessions") }
                items(s.sessions, key = { "s${it.id}" }) { x ->
                    ListItem(
                        headlineContent = { Text(formatDuration(x.minutes)) },
                        supportingContent = { Text(x.date.shortLabel() + (x.note.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")) },
                        trailingContent = { IconButton(onClick = { vm.deleteSession(x.id) }) { Icon(Icons.Filled.Delete, "Delete session") } }
                    )
                }
            }
            if (s.upcoming.isEmpty() && s.done.isEmpty()) item {
                FilledTonalButton(onClick = { onAddItem(courseId) }, modifier = Modifier.fillMaxWidth()) { Text("Add an assignment, quiz or exam") }
            }
        }
    }
    if (edit && course != null) CourseDialog(course, onDismiss = { edit = false })
    if (confirmDelete) ConfirmDialog(
        "Delete course?", "“${course?.name}” will be deleted. Its assignments, exams and study time are kept without a course.", "Delete",
        onConfirm = { vm.delete() }, onDismiss = { confirmDelete = false }, destructive = true
    )
    grading?.let { t -> MarksDialog(t, onDismiss = { grading = null }) { sc, mx -> vm.setScore(t, sc, mx) { } } }
}

@Composable
fun MarksDialog(t: TaskEntity, onDismiss: () -> Unit, onSave: (Double?, Double?) -> Unit) {
    var score by remember { mutableStateOf(t.score?.let { formatNumber(it) } ?: "") }
    var max by remember { mutableStateOf(t.maxScore?.let { formatNumber(it) } ?: "") }
    val sc = score.toDoubleOrNull()
    val mx = max.toDoubleOrNull()
    val error = when {
        score.isBlank() && max.isBlank() -> null
        sc == null || mx == null -> "Enter both numbers"
        mx <= 0 -> "Total must be more than 0"
        sc > mx -> "Marks can't be more than the total"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Marks for ${t.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(score, { v -> score = v.filter { it.isDigit() || it == '.' }.take(6) }, label = { Text("Obtained") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(max, { v -> max = v.filter { it.isDigit() || it == '.' }.take(6) }, label = { Text("Total") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                if (sc != null && mx != null && mx > 0 && error == null) Text("${(sc / mx * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = error == null, onClick = { onSave(sc, mx); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
