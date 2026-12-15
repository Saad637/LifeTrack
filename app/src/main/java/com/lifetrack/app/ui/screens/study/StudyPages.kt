package com.lifetrack.app.ui.screens.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifetrack.app.data.db.AcademicStatus
import com.lifetrack.app.data.db.ProblemDifficulty
import com.lifetrack.app.data.db.ProblemStatus
import com.lifetrack.app.data.db.ProgrammingProblemEntity
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TopicStatus
import com.lifetrack.app.data.repository.ProblemInput
import com.lifetrack.app.domain.Period
import com.lifetrack.app.domain.PeriodRange
import com.lifetrack.app.domain.StudyAnalytics
import com.lifetrack.app.domain.weekStartDay
import com.lifetrack.app.ui.components.*
import com.lifetrack.app.ui.components.BackScaffold
import com.lifetrack.app.ui.components.container
import com.lifetrack.app.ui.components.settingsState
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatDuration
import com.lifetrack.app.util.relativeLabel
import com.lifetrack.app.util.shortLabel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@Composable
private fun academicStatusColor(st: AcademicStatus) = when (st) {
    AcademicStatus.NOT_STARTED -> MaterialTheme.colorScheme.outline
    AcademicStatus.IN_PROGRESS -> MaterialTheme.colorScheme.primary
    AcademicStatus.COMPLETED -> LocalStatusColors.current.completed
    AcademicStatus.SUBMITTED -> MaterialTheme.colorScheme.tertiary
}

// ------------------------------------------------------------------ study tasks

@Composable
fun StudyTasksScreen(onBack: () -> Unit, onAdd: () -> Unit, onOpenTask: (Long) -> Unit) {
    val c = container()
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by c.study.sessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val topics by c.study.topics.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var reschedule by remember { mutableStateOf<TaskEntity?>(null) }
    val mine = tasks.filter { it.kind == TaskKind.STUDY }
    val sections = listOf(
        "Overdue" to mine.filter { !it.completed && it.dueDate.isBefore(today) },
        "Today" to mine.filter { !it.completed && it.dueDate == today },
        "Upcoming" to mine.filter { !it.completed && it.dueDate.isAfter(today) },
        "Completed" to mine.filter { it.completed }.sortedByDescending { it.completedAt ?: 0 }.take(30)
    )
    val names = courses.associateBy { it.id }
    BackScaffold("Study tasks", onBack, fab = {
        ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Study task") })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mine.isEmpty()) item {
                EmptyState(Icons.Filled.Checklist, "No study tasks yet", "Plan what to study: pick a subject and topic, a due date, priority and how long you expect it to take. Time from the study timer linked to the task is its actual time.")
            }
            sections.forEach { (title, list) ->
                if (list.isNotEmpty()) {
                    item(key = "h$title") { SectionHeader("$title (${list.size})") }
                    items(list, key = { "t${it.id}" }) { t ->
                        val actual = StudyAnalytics.actualMinutes(t.id, sessions)
                        val topic = t.topicId?.let { id -> topics.firstOrNull { it.id == id }?.title }
                        val course = t.courseId?.let { names[it] }
                        val color = course?.let { habitColor(it.colorIndex) } ?: MaterialTheme.colorScheme.primary
                        Card(
                            Modifier.fillMaxWidth().clickable { onOpenTask(t.id) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                CheckCircle(t.completed, color, { scope.launch { c.tasks.setCompleted(t.id, !t.completed) } }, label = t.title)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOfNotNull(course?.let { it.code.ifBlank { it.name } }, topic, t.dueDate.relativeLabel(today), t.priority.name.lowercase().replaceFirstChar { it.uppercase() }).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = if (title == "Overdue") LocalStatusColors.current.missed else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Estimated ${t.estimatedMinutes?.let { formatDuration(it) } ?: "–"} · actual ${formatDuration(actual)}",
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (title == "Overdue") TextButton(onClick = { reschedule = t }) { Text("Reschedule") }
                            }
                        }
                    }
                }
            }
        }
    }
    reschedule?.let { t ->
        DatePickerDialogCompat(today, today, onDismiss = { reschedule = null }) { d -> scope.launch { runCatching { c.tasks.reschedule(t.id, d) } }; reschedule = null }
    }
}

// ------------------------------------------------------------------ assignments & projects

@Composable
fun AssignmentsScreen(onBack: () -> Unit, onAdd: () -> Unit, onOpenTask: (Long) -> Unit) {
    val c = container()
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<AcademicStatus?>(null) }
    var statusFor by remember { mutableStateOf<TaskEntity?>(null) }
    val all = tasks.filter { it.kind.assignment }
    val counts = StudyAnalytics.assignmentStatus(tasks)
    val shown = all.filter { filter == null || it.academicStatus == filter }
        .sortedWith(compareBy<TaskEntity> { it.academicStatus.done }.thenBy { it.dueDate })
    val names = courses.associateBy { it.id }
    BackScaffold("Assignments & projects", onBack, fab = {
        ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add") })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ChipRow(listOf<Pair<AcademicStatus?, String>>(null to "All (${all.size})") + AcademicStatus.entries.map { it to "${it.label} (${counts[it] ?: 0})" }, filter) { filter = it }
            }
            if (all.isEmpty()) item {
                EmptyState(Icons.Filled.Assignment, "No assignments yet", "Add university assignments, labs and projects, or personal projects (leave the subject empty). Track their status from Not started to Submitted and get deadline reminders.")
            }
            items(shown, key = { it.id }) { t ->
                val course = t.courseId?.let { names[it] }
                val days = StudyAnalytics.daysUntil(today, t.dueDate)
                val overdue = !t.completed && days < 0
                Card(
                    Modifier.fillMaxWidth().clickable { onOpenTask(t.id) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            AssistChip(onClick = { statusFor = t }, label = { Text(t.academicStatus.label) }, leadingIcon = {
                                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).then(Modifier.padding(0.dp))) { Surface(color = academicStatusColor(t.academicStatus), modifier = Modifier.fillMaxSize()) {} }
                            })
                        }
                        Text(
                            listOfNotNull(t.kind.label, course?.name ?: "Personal", t.assignedDate?.let { "given ${it.shortLabel()}" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            when {
                                t.completed -> "Deadline ${t.dueDate.shortLabel()}"
                                overdue -> "Overdue by ${-days} day${if (days == -1L) "" else "s"}"
                                days == 0L -> "Due today"
                                else -> "Due in $days day${if (days == 1L) "" else "s"} (${t.dueDate.shortLabel()})"
                            },
                            style = MaterialTheme.typography.bodySmall, color = if (overdue) LocalStatusColors.current.missed else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
    statusFor?.let { t ->
        AlertDialog(
            onDismissRequest = { statusFor = null },
            title = { Text("Status of ${t.title}") },
            text = {
                Column {
                    AcademicStatus.entries.forEach { st ->
                        ListItem(
                            headlineContent = { Text(st.label) },
                            leadingContent = { RadioButton(selected = t.academicStatus == st, onClick = null) },
                            modifier = Modifier.clickable { scope.launch { c.tasks.setAcademicStatus(t.id, st) }; statusFor = null }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { statusFor = null }) { Text("Close") } }
        )
    }
}

// ------------------------------------------------------------------ exams

@Composable
fun ExamsScreen(onBack: () -> Unit, onAdd: () -> Unit, onOpenExam: (Long) -> Unit) {
    val c = container()
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val topics by c.study.topics.collectAsStateWithLifecycle(initialValue = emptyList())
    val examTopics by c.study.examTopics.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val exams = tasks.filter { it.kind.exam }
    val upcoming = exams.filter { !it.completed && !it.dueDate.isBefore(today) }.sortedBy { it.dueDate }
    val past = exams.filter { it.completed || it.dueDate.isBefore(today) }.sortedByDescending { it.dueDate }
    val names = courses.associateBy { it.id }
    BackScaffold("Exams & quizzes", onBack, fab = {
        ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add exam") })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (exams.isEmpty()) item {
                EmptyState(Icons.Filled.Quiz, "No exams yet", "Add quizzes, midterms, finals, practicals and presentations. Pick the topics to prepare, mark them as revised and watch the countdown.")
            }
            if (upcoming.isNotEmpty()) item { SectionHeader("Upcoming (${upcoming.size})") }
            items(upcoming, key = { "u${it.id}" }) { t -> ExamCard(t, names[t.courseId ?: -1]?.name, today, StudyAnalytics.examPrep(t, examTopics, topics)) { onOpenExam(t.id) } }
            if (past.isNotEmpty()) item { SectionHeader("Past (${past.size})") }
            items(past.take(30), key = { "p${it.id}" }) { t -> ExamCard(t, names[t.courseId ?: -1]?.name, today, StudyAnalytics.examPrep(t, examTopics, topics)) { onOpenExam(t.id) } }
        }
    }
}

@Composable
private fun ExamCard(t: TaskEntity, course: String?, today: LocalDate, prep: com.lifetrack.app.domain.ExamPrep, onClick: () -> Unit) {
    val days = StudyAnalytics.daysUntil(today, t.dueDate)
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(t.kind.label, course, t.dueDate.shortLabel()).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    when { t.completed -> "Done"; days < 0 -> "Past"; days == 0L -> "Today"; else -> "${days}d" },
                    style = MaterialTheme.typography.titleLarge, color = if (days in 0..3 && !t.completed) LocalStatusColors.current.missed else MaterialTheme.colorScheme.primary
                )
            }
            if (prep.total > 0) {
                LinearProgressIndicator(progress = { (prep.revisedPercent ?: 0) / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), drawStopIndicator = {})
                Text("Revised ${prep.revised} of ${prep.total} topics", style = MaterialTheme.typography.labelSmall)
            } else Text("No topics picked yet", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            prep.syllabus?.let { Text("Subject syllabus ${it.percent ?: 0}% complete · preparation: ${t.academicStatus.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun ExamDetailScreen(examId: Long, onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val c = container()
    val exam by remember(examId) { c.tasks.task(examId) }.collectAsStateWithLifecycle(initialValue = null)
    val topics by c.study.topics.collectAsStateWithLifecycle(initialValue = emptyList())
    val examTopics by c.study.examTopics.collectAsStateWithLifecycle(initialValue = emptyList())
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var choose by remember { mutableStateOf(false) }
    val t = exam
    BackScaffold(t?.title ?: "Exam", onBack, actions = { if (t != null) IconButton(onClick = { onEdit(t.id) }) { Icon(Icons.Filled.Edit, "Edit exam") } }) { padding ->
        if (t == null) return@BackScaffold
        val mine = examTopics.filter { it.taskId == t.id }
        val prep = StudyAnalytics.examPrep(t, examTopics, topics)
        val course = courses.firstOrNull { it.id == t.courseId }
        val days = StudyAnalytics.daysUntil(today, t.dueDate)
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Text("${t.kind.label}${course?.let { " · ${it.name}" } ?: ""}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(
                            when { days < 0 -> "Was on ${t.dueDate.shortLabel()}"; days == 0L -> "Today!"; days == 1L -> "Tomorrow"; else -> "In $days days" },
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(t.dueDate.shortLabel() + (t.dueMinutes?.let { " at ${com.lifetrack.app.util.formatMinutes(it)}" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                CardSection {
                    Text("Preparation status", style = MaterialTheme.typography.titleSmall)
                    ChipRow(listOf(AcademicStatus.NOT_STARTED, AcademicStatus.IN_PROGRESS, AcademicStatus.COMPLETED).map { it to it.label }, t.academicStatus) { st ->
                        scope.launch { c.tasks.setAcademicStatus(t.id, st) }
                    }
                    Text("Revision progress: ${prep.revisedPercent?.let { "$it%" } ?: "no topics picked"} · Subject syllabus: ${prep.syllabus?.percent?.let { "$it% complete" } ?: "no syllabus yet"}", style = MaterialTheme.typography.bodySmall)
                    if (t.description.isNotBlank()) Text("Notes: ${t.description}", style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                SectionHeader("Topics to prepare (${mine.size})") {
                    if (course != null) TextButton(onClick = { choose = true }) { Text("Choose topics") }
                }
                if (course == null) Text("Link this exam to a subject (edit) to pick topics from its syllabus.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (topics.none { it.courseId == course.id }) Text("Add units and topics to ${course.name}'s syllabus first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(mine, key = { it.topicId }) { et ->
                val topic = topics.firstOrNull { it.id == et.topicId } ?: return@items
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { scope.launch { c.study.setRevised(t.id, et.topicId, !et.revised) } }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(et.revised, { v -> scope.launch { c.study.setRevised(t.id, et.topicId, v) } })
                        Column(Modifier.weight(1f)) {
                            Text(topic.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${topic.level.label} · syllabus: ${topic.status.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (et.revised) Text("Revised", style = MaterialTheme.typography.labelMedium, color = LocalStatusColors.current.completed)
                    }
                }
            }
        }
        if (choose && course != null) {
            val flat = flattenTopics(topics.filter { it.courseId == course.id })
            val picked = remember { mutableStateListOf<Long>().apply { addAll(mine.map { it.topicId }) } }
            AlertDialog(
                onDismissRequest = { choose = false },
                title = { Text("Topics for this exam") },
                text = {
                    Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                        flat.forEach { (tp, depth) ->
                            Row(Modifier.fillMaxWidth().padding(start = (depth * 14).dp).clickable { if (tp.id in picked) picked.remove(tp.id) else picked.add(tp.id) }, verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(tp.id in picked, { v -> if (v) picked.add(tp.id) else picked.remove(tp.id) })
                                Text(tp.title, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { scope.launch { c.study.setExamTopics(t.id, picked.toSet()) }; choose = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { choose = false }) { Text("Cancel") } }
            )
        }
    }
}

// ------------------------------------------------------------------ programming / DSA

@Composable
fun ProgrammingScreen(onBack: () -> Unit) {
    val c = container()
    val problems by c.study.problems.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val s = settingsState(c)
    var add by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<ProgrammingProblemEntity?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    val st = remember(problems, today, s.weekStart) { StudyAnalytics.problemStats(problems, today, weekStartDay(s.weekStart)) }
    BackScaffold("Programming practice", onBack, fab = {
        ExtendedFloatingActionButton(onClick = { add = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Log problem") })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Total", "${st.total}", Icons.Filled.Code, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatCard("This week", "${st.thisWeek}", Icons.Filled.DateRange, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                    StatCard("This month", "${st.thisMonth}", Icons.Filled.CalendarMonth, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                }
            }
            if (st.total > 0) item {
                CardSection {
                    Text("Solved ${st.solved} of ${st.total} · ${formatDuration(st.minutes)} practised · active ${st.activeDays30} of the last 30 days · ${st.streak}-day streak", style = MaterialTheme.typography.bodySmall)
                    Text("By difficulty", style = MaterialTheme.typography.titleSmall)
                    val diffColors = listOf(LocalStatusColors.current.completed, LocalStatusColors.current.skipped, LocalStatusColors.current.missed)
                    DonutChart(ProblemDifficulty.entries.mapIndexed { i, d -> Triple(d.label, (st.byDifficulty[d] ?: 0).toDouble(), diffColors[i]) }, centerText = "${st.total}")
                    Text("By topic", style = MaterialTheme.typography.titleSmall)
                    st.byCategory.take(8).forEach { (cat, n) ->
                        LabeledProgress(cat, StudyAnalytics.percentOf(n, st.total), MaterialTheme.colorScheme.primary, trailing = "$n")
                    }
                    Text("By language: " + st.byLanguage.joinToString { "${it.first} ${it.second}" }, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (problems.isNotEmpty()) item {
                ChipRow(listOf<Pair<String?, String>>(null to "All") + st.byCategory.map { it.first to it.first }, category) { category = it }
            }
            if (problems.isEmpty()) item {
                EmptyState(Icons.Filled.Code, "Track your DSA practice", "Log each problem with language, topic (arrays, trees, DP…), difficulty, time spent and attempts. Counts only go up when you log a problem; solving one problem doesn't mark a topic as mastered.")
            }
            items(problems.filter { category == null || it.category == category }, key = { it.id }) { p ->
                Card(
                    Modifier.fillMaxWidth().clickable { edit = p },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), shape = RoundedCornerShape(14.dp)
                ) {
                    ListItem(
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text("${p.language} · ${p.category} · ${p.date.shortLabel()} · ${p.minutes} min · ${p.attempts} attempt${if (p.attempts == 1) "" else "s"}") },
                        trailingContent = {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(p.difficulty.label, style = MaterialTheme.typography.labelMedium)
                                Text(p.status.label, style = MaterialTheme.typography.labelSmall, color = if (p.status == ProblemStatus.SOLVED) LocalStatusColors.current.completed else LocalStatusColors.current.skipped)
                            }
                        }
                    )
                }
            }
        }
    }
    if (add || edit != null) ProblemDialog(edit, problems, today, onDismiss = { add = false; edit = null })
}

@Composable
private fun ProblemDialog(p: ProgrammingProblemEntity?, all: List<ProgrammingProblemEntity>, today: LocalDate, onDismiss: () -> Unit) {
    val c = container()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(p?.name ?: "") }
    var language by remember { mutableStateOf(p?.language ?: all.firstOrNull()?.language ?: "C++") }
    var category by remember { mutableStateOf(p?.category ?: "Arrays") }
    var difficulty by remember { mutableStateOf(p?.difficulty ?: ProblemDifficulty.MEDIUM) }
    var status by remember { mutableStateOf(p?.status ?: ProblemStatus.SOLVED) }
    var minutes by remember { mutableStateOf(p?.minutes?.toString() ?: "") }
    var attempts by remember { mutableStateOf((p?.attempts ?: 1).toString()) }
    var notes by remember { mutableStateOf(p?.notes ?: "") }
    var date by remember { mutableStateOf(p?.date ?: today) }
    var pick by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val languages = (StudyAnalytics.defaultLanguages + all.map { it.language }).distinct()
    val categories = (StudyAnalytics.defaultCategories + all.map { it.category }).distinct()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (p == null) "Log a problem" else "Edit problem") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(120) }, label = { Text("Problem name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { pick = true }) { Icon(Icons.Filled.Event, null); Spacer(Modifier.width(6.dp)); Text(date.relativeLabel(today)) }
                Text("Language", style = MaterialTheme.typography.labelLarge)
                ChipRow(languages.map { it to it }, language) { language = it }
                OutlinedTextField(language, { language = it.take(30) }, label = { Text("…or type another language") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Topic", style = MaterialTheme.typography.labelLarge)
                ChipRow(categories.map { it to it }, category) { category = it }
                OutlinedTextField(category, { category = it.take(40) }, label = { Text("…or type another topic") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ChipRow(ProblemDifficulty.entries.map { it to it.label }, difficulty) { difficulty = it }
                ChipRow(ProblemStatus.entries.map { it to it.label }, status) { status = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(minutes, { v -> minutes = v.filter { it.isDigit() }.take(3) }, label = { Text("Minutes") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(attempts, { v -> attempts = v.filter { it.isDigit() }.take(3) }, label = { Text("Attempts") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(notes, { notes = it.take(1000) }, label = { Text("Notes (approach, mistakes…)") }, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    val input = ProblemInput(name, language, category, difficulty, date, minutes.toIntOrNull() ?: 0, attempts.toIntOrNull() ?: 0, status, notes)
                    try {
                        if (p == null) c.study.addProblem(input) else c.study.updateProblem(p.id, input)
                        onDismiss()
                    } catch (e: IllegalArgumentException) { error = e.message }
                }
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (p != null) TextButton(onClick = { if (confirmDelete) { scope.launch { c.study.deleteProblem(p.id) }; onDismiss() } else confirmDelete = true }) {
                    Text(if (confirmDelete) "Tap again" else "Delete", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
    if (pick) DatePickerDialogCompat(date, null, onDismiss = { pick = false }) { date = if (it.isAfter(today)) today else it; pick = false }
}

// ------------------------------------------------------------------ study analytics

@Composable
fun StudyAnalyticsScreen(onBack: () -> Unit) {
    val c = container()
    val sessions by c.study.sessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val topics by c.study.topics.collectAsStateWithLifecycle(initialValue = emptyList())
    val problems by c.study.problems.collectAsStateWithLifecycle(initialValue = emptyList())
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val s = settingsState(c)
    val first = weekStartDay(s.weekStart)
    var range by remember(first) { mutableStateOf(PeriodRange.of(Period.WEEK, today, first)) }
    val sum = remember(range, sessions, tasks, topics, problems, today) { StudyAnalytics.summary(range.start, range.end, today, sessions, tasks, topics, problems, c.time.zone()) }
    val prev = remember(range, sessions, tasks, topics, problems, today) { range.previous().let { StudyAnalytics.summary(it.start, it.end, today, sessions, tasks, topics, problems, c.time.zone()) } }
    val names = courses.associateBy { it.id }
    BackScaffold("Study analytics", onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PeriodBar(range, today, onPeriod = { range = PeriodRange.of(it, today, first) }, onShift = { range = if (it < 0) range.previous() else range.next() }) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Study time", formatDuration(sum.minutes), Icons.Filled.Timer, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatCard("Sessions", "${sum.sessions}", Icons.Filled.School, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                    StatCard("Consistency", sum.consistency?.let { "$it%" } ?: "–", Icons.Filled.CheckCircle, LocalStatusColors.current.completed, Modifier.weight(1f))
                }
            }
            item {
                CardSection {
                    Text("Summary", style = MaterialTheme.typography.titleSmall)
                    Text("Studied on ${sum.daysStudied} of ${sum.daysElapsed} days · breaks ${formatDuration(sum.breakMinutes)} (not counted)", style = MaterialTheme.typography.bodySmall)
                    Text("Previous ${range.period.name.lowercase()}: ${formatDuration(prev.minutes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Study tasks: ${sum.studyTasksCompleted} completed, ${sum.studyTasksDue} due · Topics completed: ${sum.topicsCompleted}", style = MaterialTheme.typography.bodySmall)
                    Text("Assignments: ${sum.assignmentsDone} completed/submitted, ${sum.assignmentsDue} due · Programming: ${sum.problemsSolved} solved of ${sum.problemsLogged} logged", style = MaterialTheme.typography.bodySmall)
                    Text("Topics needing revision now: ${topics.count { it.status == TopicStatus.NEEDS_REVISION }}", style = MaterialTheme.typography.bodySmall)
                    sum.mostProductiveDay?.let { Text("Most productive day: ${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }}", style = MaterialTheme.typography.bodyMedium) }
                }
            }
            item {
                CardSection {
                    when (range.period) {
                        Period.WEEK -> {
                            Text("Daily study time", style = MaterialTheme.typography.titleSmall)
                            SimpleBarChart(sum.perDay.map { it.second.toDouble() }, sum.perDay.map { it.first.dayOfWeek.name.take(1) }, format = { formatDuration(it.toInt()) })
                        }
                        Period.MONTH -> {
                            Text("Daily study time (hours)", style = MaterialTheme.typography.titleSmall)
                            ValueLineChart(sum.perDay.map { it.second / 60.0 }, sum.perDay.map { "${it.first.dayOfMonth}" }, format = { com.lifetrack.app.util.formatNumber(it) })
                        }
                        Period.YEAR -> {
                            Text("Hours per month", style = MaterialTheme.typography.titleSmall)
                            val m = StudyAnalytics.monthly(sessions, range.start.year)
                            SimpleBarChart(m.map { it / 60.0 }, (1..12).map { java.time.Month.of(it).name.take(1) }, format = { com.lifetrack.app.util.formatNumber(it) })
                        }
                    }
                }
            }
            item {
                CardSection {
                    Text("Time by subject", style = MaterialTheme.typography.titleSmall)
                    DonutChart(
                        sum.bySubject.entries.sortedByDescending { it.value }.map { (id, m) ->
                            val co = id?.let { names[it] }
                            Triple(co?.name ?: "General", m.toDouble(), co?.let { habitColor(it.colorIndex) } ?: MaterialTheme.colorScheme.outline)
                        },
                        centerText = formatDuration(sum.minutes), format = { formatDuration(it.toInt()) }
                    )
                }
            }
            item {
                CardSection {
                    Text("Subject progress (syllabus)", style = MaterialTheme.typography.titleSmall)
                    val active = courses.filter { !it.archived }
                    if (active.isEmpty()) Text("No subjects yet.", style = MaterialTheme.typography.bodySmall)
                    active.forEach { co ->
                        val p = StudyAnalytics.progress(co.id, topics)
                        LabeledProgress(co.name, p.percent, habitColor(co.colorIndex), trailing = if (p.total == 0) "no topics" else "${p.completed}/${p.total}")
                    }
                }
            }
            item {
                CardSection {
                    Text("Consistency heatmap ${range.start.year}", style = MaterialTheme.typography.titleSmall)
                    val byDate = remember(sessions) { sessions.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.minutes } } }
                    MinutesHeatmap(range.start.year, today, { byDate[it] ?: 0 }, fullAt = s.dailyStudyGoalMinutes.takeIf { it > 0 } ?: 240)
                    HeatLegend()
                }
            }
            item {
                Text(
                    "How it's counted: only focus minutes from the timer or logged sessions count as study time; breaks and pauses never do. " +
                        "Subject progress is the share of lowest-level syllabus items marked Completed, so one finished topic never completes a subject.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
