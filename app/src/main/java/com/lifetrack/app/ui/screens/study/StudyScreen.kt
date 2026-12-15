package com.lifetrack.app.ui.screens.study

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.CourseEntity
import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.db.TopicEntity
import com.lifetrack.app.data.db.TopicStatus
import com.lifetrack.app.data.prefs.AppSettings
import com.lifetrack.app.domain.DailyGoal
import com.lifetrack.app.domain.StudyAnalytics
import com.lifetrack.app.domain.StudyStats
import com.lifetrack.app.domain.StudyTimerState
import com.lifetrack.app.domain.SyllabusProgress
import com.lifetrack.app.domain.TimerPhase
import com.lifetrack.app.domain.weekStart
import com.lifetrack.app.domain.weekStartDay
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.CardSection
import com.lifetrack.app.ui.components.CheckCircle
import com.lifetrack.app.ui.components.ChipRow
import com.lifetrack.app.ui.components.EmptyState
import com.lifetrack.app.ui.components.ProgressRing
import com.lifetrack.app.ui.components.SectionHeader
import com.lifetrack.app.ui.components.SimpleBarChart
import com.lifetrack.app.ui.components.StatCard
import com.lifetrack.app.ui.components.StatusChip
import com.lifetrack.app.ui.components.LinkCard
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatClock
import com.lifetrack.app.util.formatDuration
import com.lifetrack.app.util.formatMinutes
import com.lifetrack.app.util.relativeLabel
import com.lifetrack.app.util.shortLabel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class CourseItem(
    val course: CourseEntity, val upcoming: Int, val avgScore: Int?, val weekMinutes: Int, val totalMinutes: Int,
    val progress: SyllabusProgress = SyllabusProgress(0, 0, 0, 0)
)

data class StudyState(
    val loading: Boolean = true,
    val today: LocalDate = LocalDate.now(),
    val courses: List<CourseItem> = emptyList(),
    val upcoming: List<TaskEntity> = emptyList(),
    val assignments: List<TaskEntity> = emptyList(),
    val exams: List<TaskEntity> = emptyList(),
    val pendingStudyTasks: Int = 0,
    val courseNames: Map<Long, CourseEntity> = emptyMap(),
    val topics: List<TopicEntity> = emptyList(),
    val studyTasks: List<TaskEntity> = emptyList(),
    val todayMinutes: Int = 0,
    val todaySessions: Int = 0,
    val weekMinutes: Int = 0,
    val monthMinutes: Int = 0,
    val streak: Int = 0,
    val weekByDay: List<Int> = List(7) { 0 },
    val weekLabels: List<String> = listOf("M", "T", "W", "T", "F", "S", "S"),
    val daily: DailyGoal = DailyGoal(0, 0),
    val weekly: DailyGoal = DailyGoal(0, 0),
    val settings: AppSettings = AppSettings(),
    val problemsThisWeek: Int = 0,
    val revisionTopics: Int = 0,
    val recent: List<StudySessionEntity> = emptyList()
) {
    val timerRunning: Boolean get() = settings.studyTimerStartedAt > 0
}

class StudyViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<StudyState> = combine(
        combine(c.today, c.study.courses, c.study.sessions) { a, b, d -> Triple(a, b, d) },
        c.tasks.tasks, c.settings.settings, c.study.topics, c.study.problems
    ) { (today, courses, sessions), tasks, s: AppSettings, topics, problems ->
        val academic = tasks.filter { it.kind.academic || it.courseId != null }
        val first = weekStartDay(s.weekStart)
        val ws = today.weekStart(first)
        StudyState(
            loading = false,
            today = today,
            courses = courses.filter { !it.archived }.map { co ->
                val items = academic.filter { it.courseId == co.id }
                CourseItem(
                    co, items.count { !it.completed }, StudyStats.averageScore(items),
                    StudyAnalytics.minutesBetween(sessions.filter { it.courseId == co.id }, ws, today), sessions.filter { it.courseId == co.id }.sumOf { it.minutes },
                    StudyAnalytics.progress(co.id, topics)
                )
            },
            upcoming = academic.filter { !it.completed && it.kind != TaskKind.STUDY }.sortedWith(compareBy({ it.dueDate }, { it.dueMinutes ?: Int.MAX_VALUE })),
            assignments = academic.filter { !it.completed && it.kind.assignment }.sortedBy { it.dueDate },
            exams = academic.filter { !it.completed && it.kind.exam && !it.dueDate.isBefore(today) }.sortedBy { it.dueDate },
            pendingStudyTasks = tasks.count { it.kind == TaskKind.STUDY && !it.completed },
            studyTasks = tasks.filter { it.kind == TaskKind.STUDY && !it.completed },
            courseNames = courses.associateBy { it.id },
            topics = topics,
            todayMinutes = StudyAnalytics.minutesOn(sessions, today),
            todaySessions = sessions.count { it.date == today },
            weekMinutes = StudyAnalytics.minutesBetween(sessions, ws, ws.plusDays(6)),
            monthMinutes = StudyAnalytics.minutesBetween(sessions, today.withDayOfMonth(1), today),
            streak = StudyStats.streak(sessions, today),
            weekByDay = (0..6).map { StudyAnalytics.minutesOn(sessions, ws.plusDays(it.toLong())) },
            weekLabels = (0..6).map { ws.plusDays(it.toLong()).dayOfWeek.name.take(1) },
            daily = StudyAnalytics.dailyGoal(sessions, today, s.dailyStudyGoalMinutes),
            weekly = StudyAnalytics.weeklyGoal(sessions, today, s.weeklyStudyGoalMinutes, first),
            settings = s,
            problemsThisWeek = problems.count { !it.date.isBefore(ws) && !it.date.isAfter(ws.plusDays(6)) },
            revisionTopics = topics.count { it.status == TopicStatus.NEEDS_REVISION },
            recent = sessions.take(5)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudyState())

    /** Clock tick for the running study timer (runs in the ViewModel, not the UI frame clock). */
    val tick = kotlinx.coroutines.flow.flow { while (true) { emit(c.time.currentMillis()); kotlinx.coroutines.delay(1_000) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), c.time.currentMillis())

    fun timerAt(s: AppSettings, now: Long): StudyTimerState? = c.study.timerState(s, now)

    private fun run(onError: (String) -> Unit = {}, block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: IllegalArgumentException) { onError(e.message ?: "Something went wrong") }
    }

    fun start(courseId: Long?, topicId: Long?, taskId: Long?, pomodoro: Boolean, onError: (String) -> Unit) = run(onError) { c.study.startTimer(courseId, topicId, taskId, pomodoro) }
    fun pause() = run { c.study.pauseTimer() }
    fun resume() = run { c.study.resumeTimer() }
    fun startBreak() = run { c.study.startBreak() }
    fun endBreak() = run { c.study.endBreak() }
    fun stop(note: String, onSaved: (Int) -> Unit) = viewModelScope.launch { onSaved(c.study.stopTimer(note)) }
    fun cancel() = run { c.study.cancelTimer() }

    fun log(courseId: Long?, topicId: Long?, date: LocalDate, minutes: Int, note: String, onError: (String) -> Unit, onDone: () -> Unit) = run(onError) {
        c.study.logSession(courseId, date, minutes, note, topicId)
        onDone()
    }

    fun toggle(t: TaskEntity) = viewModelScope.launch { c.tasks.setCompleted(t.id, !t.completed) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreen(onAddItem: (Long?) -> Unit, onOpenTask: (Long) -> Unit, onOpenCourse: (Long) -> Unit, onOpen: (String) -> Unit = {}) {
    val vm = appViewModel { StudyViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    var addCourse by remember { mutableStateOf(false) }
    var logTime by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun toast(m: String) { scope.launch { snackbar.showSnackbar(m) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Study") },
                actions = {
                    IconButton(onClick = { onOpen("study-analytics") }) { Icon(Icons.Filled.Insights, "Study analytics") }
                    TextButton(onClick = { addCourse = true }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Subject") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                TimerCard(
                    s, vm,
                    onStop = { note -> vm.stop(note) { m -> toast(if (m > 0) "Saved ${formatDuration(m)} of study time" else "Less than a minute of focus, not saved") } },
                    onLog = { logTime = true }, onError = ::toast
                )
            }
            item { TodayClassesCard(onOpen) }
            item { GoalCard(s.daily, s.weekly, s.todaySessions) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Today", formatDuration(s.todayMinutes), Icons.Filled.Today, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatCard("This week", formatDuration(s.weekMinutes), Icons.Filled.Timer, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                    StatCard("Streak", "${s.streak}d 🔥", Icons.Filled.LocalFireDepartment, LocalStatusColors.current.skipped, Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("This month", formatDuration(s.monthMinutes), Icons.Filled.CalendarMonth, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                    StatCard("Pending tasks", "${s.pendingStudyTasks}", Icons.Filled.Checklist, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatCard("Subjects", "${s.courses.size}", Icons.Filled.School, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                }
            }
            if (s.weekMinutes > 0) item {
                CardSection {
                    Text("Study time this week", style = MaterialTheme.typography.titleSmall)
                    SimpleBarChart(s.weekByDay.map { it.toDouble() }, s.weekLabels, format = { formatDuration(it.toInt()) })
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinkCard("Study tasks", "${s.pendingStudyTasks} pending", Icons.Filled.Checklist, Modifier.weight(1f)) { onOpen("study-tasks") }
                        LinkCard("Assignments", "${s.assignments.size} open", Icons.Filled.Assignment, Modifier.weight(1f)) { onOpen("assignments") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinkCard("Exams", s.exams.firstOrNull()?.let { "Next ${it.dueDate.relativeLabel(s.today)}" } ?: "None coming", Icons.Filled.Quiz, Modifier.weight(1f)) { onOpen("exams") }
                        LinkCard("Programming", "${s.problemsThisWeek} problems this week", Icons.Filled.Code, Modifier.weight(1f)) { onOpen("programming") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinkCard("Timetable", "Classes, reminders, attendance", Icons.Filled.CalendarMonth, Modifier.weight(1f)) { onOpen("timetable") }
                        LinkCard("Grades & CGPA", com.lifetrack.app.domain.StudyPlanner.gpa(s.courseNames.values.toList())?.let { "CGPA %.2f".format(it) } ?: "Add your grades", Icons.Filled.Grade, Modifier.weight(1f)) { onOpen("grades") }
                    }
                }
            }
            if (s.revisionTopics > 0) item {
                Text("${s.revisionTopics} topic${if (s.revisionTopics == 1) "" else "s"} marked “Needs revision”. Open the subject to review them.", style = MaterialTheme.typography.bodySmall, color = LocalStatusColors.current.skipped)
            }
            item {
                SectionHeader("Upcoming assignments & exams (${s.upcoming.size})") {
                    TextButton(onClick = { onAddItem(null) }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Assignment / exam") }
                }
            }
            if (s.upcoming.isEmpty()) item {
                Text(
                    "No upcoming assignments, quizzes or exams. Add one and choose when it should remind you.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp)
                )
            }
            items(s.upcoming.filter { it.kind != TaskKind.STUDY }.take(6), key = { "u${it.id}" }) { t ->
                DeadlineRow(t, s.courseNames[t.courseId], s.today, onToggle = { vm.toggle(t) }, onClick = { onOpenTask(t.id) })
            }
            item { SectionHeader("Subjects") }
            if (!s.loading && s.courses.isEmpty()) item {
                EmptyState(Icons.Filled.School, "Add your subjects", "Add this semester's subjects to track the syllabus, assignments, quizzes, exams, marks and study time per subject.") {
                    FilledTonalButton(onClick = { addCourse = true }) { Text("Add a subject") }
                }
            }
            items(s.courses, key = { "c${it.course.id}" }) { item -> CourseCard(item, onClick = { onOpenCourse(item.course.id) }) }
            if (s.recent.isNotEmpty()) {
                item { SectionHeader("Recent sessions") }
                items(s.recent, key = { "r${it.id}" }) { x ->
                    val topic = x.topicId?.let { id -> s.topics.firstOrNull { it.id == id }?.title }
                    ListItem(
                        headlineContent = { Text(formatDuration(x.minutes) + " · " + (x.courseId?.let { s.courseNames[it]?.name } ?: "General")) },
                        supportingContent = {
                            Text(listOfNotNull(x.date.shortLabel(), topic, x.breakMinutes.takeIf { it > 0 }?.let { "${it}m break" }, x.pomodoros.takeIf { it > 0 }?.let { "$it 🍅" }, x.note.takeIf { it.isNotBlank() }).joinToString(" · "), maxLines = 2)
                        }
                    )
                }
            }
        }
    }
    if (addCourse) CourseDialog(null, onDismiss = { addCourse = false })
    if (logTime) LogTimeDialog(s.courses.map { it.course }, s.topics, s.today, onDismiss = { logTime = false }) { course, topic, date, minutes, note ->
        vm.log(course, topic, date, minutes, note, onError = ::toast) { logTime = false }
    }
}

@Composable
private fun GoalCard(daily: DailyGoal, weekly: DailyGoal, sessions: Int) {
    CardSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProgressRing(daily.percent / 100f, size = 72.dp, stroke = 8.dp) { Text("${daily.percent}%", style = MaterialTheme.typography.titleSmall) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Daily goal", style = MaterialTheme.typography.titleSmall)
                if (daily.goal <= 0) Text("No daily goal set (Settings → Study).", style = MaterialTheme.typography.bodySmall)
                else {
                    Text("Goal ${formatDuration(daily.goal)} · done ${formatDuration(daily.done)}", style = MaterialTheme.typography.bodyMedium)
                    Text(if (daily.reached) "Goal reached 🎉" else "${formatDuration(daily.remaining)} remaining", style = MaterialTheme.typography.bodySmall, color = if (daily.reached) LocalStatusColors.current.completed else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("$sessions session${if (sessions == 1) "" else "s"} today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (weekly.goal > 0) {
            Text("Weekly goal: ${formatDuration(weekly.done)} of ${formatDuration(weekly.goal)}", style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { weekly.percent / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), drawStopIndicator = {})
        }
    }
}

@Composable
private fun TimerCard(s: StudyState, vm: StudyViewModel, onStop: (String) -> Unit, onLog: () -> Unit, onError: (String) -> Unit) {
    var selected by remember { mutableStateOf<Long?>(null) }
    var topic by remember { mutableStateOf<Long?>(null) }
    var task by remember { mutableStateOf<Long?>(null) }
    var pomodoro by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var confirmStop by remember { mutableStateOf(false) }
    val running = s.timerRunning
    val tick = if (running) vm.tick.collectAsStateWithLifecycle().value else 0L
    val st = if (running) vm.timerAt(s.settings, tick) else null
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Timer, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Study timer", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (!running) TextButton(onClick = onLog) { Text("Log time") }
            }
            if (st != null) {
                val course = st.courseId?.let { s.courseNames[it]?.name } ?: "General study"
                val topicName = st.topicId?.let { id -> s.topics.firstOrNull { it.id == id }?.title }
                val phase = when {
                    st.paused -> "Paused"
                    st.phase == TimerPhase.FOCUS -> if (st.pomodoro) "Focus · pomodoro ${st.pomodoros + 1}" else "Focus"
                    st.phase == TimerPhase.LONG_BREAK -> "Long break"
                    else -> "Break"
                }
                Text(phase, style = MaterialTheme.typography.labelLarge, color = if (st.onBreak || st.paused) LocalStatusColors.current.skipped else MaterialTheme.colorScheme.primary)
                Text(formatClock(st.focusAt(tick) / 1000), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Medium)
                val cfg = com.lifetrack.app.domain.PomodoroConfig.minutes(s.settings.pomodoroFocus, s.settings.pomodoroShortBreak, s.settings.pomodoroLongBreak, s.settings.pomodoroLongEvery)
                val len = st.phaseLength(cfg)
                Text(
                    buildString {
                        append("Studying $course")
                        topicName?.let { append(" · $it") }
                        if (len != null) append(" · ${formatClock(((len - st.phaseElapsed(tick)).coerceAtLeast(0)) / 1000)} left in this ${if (st.onBreak) "break" else "block"}")
                        else if (st.onBreak) append(" · break ${formatClock(st.phaseElapsed(tick) / 1000)}")
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Text("Breaks: ${formatDuration((st.breakAt(tick) / 60_000).toInt())} · paused and break time is not counted as study time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (st.paused) FilledTonalButton(onClick = vm::resume, modifier = Modifier.weight(1f)) { Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Resume") }
                    else FilledTonalButton(onClick = vm::pause, modifier = Modifier.weight(1f)) { Icon(Icons.Filled.Pause, null); Spacer(Modifier.width(4.dp)); Text("Pause") }
                    if (st.onBreak) OutlinedButton(onClick = vm::endBreak, modifier = Modifier.weight(1f)) { Text("End break") }
                    else OutlinedButton(onClick = vm::startBreak, modifier = Modifier.weight(1f)) { Icon(Icons.Filled.Coffee, null); Spacer(Modifier.width(4.dp)); Text("Break") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { confirmStop = true }, modifier = Modifier.weight(1f).height(48.dp)) { Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(6.dp)); Text("Stop & save") }
                    OutlinedButton(onClick = vm::cancel, modifier = Modifier.height(48.dp)) { Text("Discard") }
                }
            } else {
                Text("What are you studying?", style = MaterialTheme.typography.bodyMedium)
                ChipRow(listOf<Pair<Long?, String>>(null to "General") + s.courses.map { it.course.id to it.course.code.ifBlank { it.course.name } }, selected) { selected = it; topic = null; task = null }
                val courseTopics = s.topics.filter { it.courseId == selected && it.status != TopicStatus.COMPLETED }
                if (selected != null && courseTopics.isNotEmpty()) {
                    ChipRow(listOf<Pair<Long?, String>>(null to "Any topic") + courseTopics.map { it.id to it.title }, topic) { topic = it }
                }
                val tasks = s.studyTasks.filter { selected == null || it.courseId == selected }
                if (tasks.isNotEmpty()) ChipRow(listOf<Pair<Long?, String>>(null to "No task") + tasks.map { it.id to it.title }, task) { task = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(pomodoro, { pomodoro = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Pomodoro (${s.settings.pomodoroFocus} min focus / ${s.settings.pomodoroShortBreak} min break)", style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { vm.start(selected, topic, task, pomodoro, onError) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Start studying")
                }
            }
        }
    }
    if (confirmStop) AlertDialog(
        onDismissRequest = { confirmStop = false },
        title = { Text("Save this session?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                st?.let { Text("Focus time: ${formatDuration((it.focusAt(tick) / 60_000).toInt())}", style = MaterialTheme.typography.bodyMedium) }
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("Session notes (optional)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onStop(note); note = ""; confirmStop = false }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Keep going") } }
    )
}

@Composable
fun DeadlineRow(t: TaskEntity, course: CourseEntity?, today: LocalDate, onToggle: () -> Unit, onClick: () -> Unit) {
    val status = LocalStatusColors.current
    val overdue = !t.completed && t.dueDate.isBefore(today)
    val color = course?.let { habitColor(it.colorIndex) } ?: MaterialTheme.colorScheme.primary
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CheckCircle(t.completed, color, onToggle, label = t.title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val due = t.dueDate.relativeLabel(today) + (t.dueMinutes?.let { ", " + formatMinutes(it) } ?: "")
                Text(
                    listOfNotNull(
                        course?.let { it.code.ifBlank { it.name } }, due,
                        t.academicStatus.takeIf { t.kind.assignment || t.kind.exam }?.label,
                        t.score?.let { sc -> t.maxScore?.let { "${com.lifetrack.app.util.formatNumber(sc)}/${com.lifetrack.app.util.formatNumber(it)}" } }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overdue) status.missed else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusChip(if (overdue) "Overdue" else t.kind.label, if (overdue) status.missed else color)
        }
    }
}

@Composable
private fun CourseCard(item: CourseItem, onClick: () -> Unit) {
    val c = item.course
    val color = habitColor(c.colorIndex)
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.AutoStories, null, tint = color)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(c.code, c.semester, c.instructor, if (c.creditHours > 0) "${c.creditHours} cr" else "").filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Subject" },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item.avgScore?.let { Text("$it%", style = MaterialTheme.typography.titleMedium, color = color) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${item.upcoming} upcoming · ${formatDuration(item.weekMinutes)} this week · ${formatDuration(item.totalMinutes)} total",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (item.progress.total > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (item.progress.percent ?: 0) / 100f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = color, trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {}
                )
                Text("Syllabus ${item.progress.percent}% · ${item.progress.completed}/${item.progress.total} topics", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (c.weeklyGoalMinutes > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (item.weekMinutes.toFloat() / c.weeklyGoalMinutes).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.tertiary, trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {}
                )
                Text("Weekly target ${formatDuration(c.weeklyGoalMinutes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun LogTimeDialog(
    courses: List<CourseEntity>, topics: List<TopicEntity>, today: LocalDate, onDismiss: () -> Unit,
    onLog: (Long?, Long?, LocalDate, Int, String) -> Unit
) {
    var course by remember { mutableStateOf<Long?>(null) }
    var topic by remember { mutableStateOf<Long?>(null) }
    var minutes by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today) }
    var pick by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log study time") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { pick = true }) { Icon(Icons.Filled.Event, null); Spacer(Modifier.width(6.dp)); Text(date.relativeLabel(today)) }
                OutlinedTextField(
                    minutes, { v -> minutes = v.filter { it.isDigit() }.take(4) }, label = { Text("Minutes of focused study") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                ChipRow(listOf<Pair<Long?, String>>(null to "General") + courses.map { it.id to it.code.ifBlank { it.name } }, course) { course = it; topic = null }
                val t = topics.filter { it.courseId == course }
                if (course != null && t.isNotEmpty()) ChipRow(listOf<Pair<Long?, String>>(null to "Any topic") + t.map { it.id to it.title }, topic) { topic = it }
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = (minutes.toIntOrNull() ?: 0) > 0, onClick = { onLog(course, topic, date, minutes.toInt(), note) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
    if (pick) com.lifetrack.app.ui.components.DatePickerDialogCompat(date, null, onDismiss = { pick = false }) { date = if (it.isAfter(today)) today else it; pick = false }
}

/** Add or edit a course. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CourseDialog(course: CourseEntity?, onDismiss: () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.lifetrack.app.LifeTrackApp
    val c = app.container
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(course?.name ?: "") }
    var code by remember { mutableStateOf(course?.code ?: "") }
    var instructor by remember { mutableStateOf(course?.instructor ?: "") }
    var credits by remember { mutableStateOf((course?.creditHours ?: 3).toString()) }
    var goal by remember { mutableStateOf(course?.weeklyGoalMinutes?.takeIf { it > 0 }?.let { com.lifetrack.app.util.formatNumber(it / 60.0) } ?: "") }
    var color by remember { mutableStateOf(course?.colorIndex ?: 0) }
    var description by remember { mutableStateOf(course?.description ?: "") }
    var semester by remember { mutableStateOf(course?.semester ?: "") }
    var target by remember { mutableStateOf(course?.targetDate) }
    var pickTarget by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (course == null) "New subject" else "Edit subject") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("Subject name") }, placeholder = { Text("e.g. Operating Systems") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(code, { code = it.take(20) }, label = { Text("Code") }, placeholder = { Text("CS-301") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(credits, { v -> credits = v.filter { it.isDigit() }.take(2) }, label = { Text("Credits") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(0.7f))
                }
                OutlinedTextField(instructor, { instructor = it.take(60) }, label = { Text("Instructor (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(semester, { semester = it.take(40) }, label = { Text("Semester (optional)") }, placeholder = { Text("e.g. Fall 2026") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it.take(500) }, label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { pickTarget = true }) { Text(target?.let { "Target: ${it}" } ?: "Target completion date") }
                    if (target != null) TextButton(onClick = { target = null }) { Text("Clear") }
                }
                OutlinedTextField(goal, { v -> goal = v.filter { it.isDigit() || it == '.' }.take(4) }, label = { Text("Weekly study target, hours (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                com.lifetrack.app.ui.components.ColorPickerRow(color) { color = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    val input = com.lifetrack.app.data.repository.CourseInput(
                        name, code, instructor, credits.toIntOrNull() ?: 0, color, ((goal.toDoubleOrNull() ?: 0.0) * 60).toInt(),
                        description, semester, target
                    )
                    try {
                        if (course == null) c.study.addCourse(input) else c.study.updateCourse(course.id, input)
                        onDismiss()
                    } catch (e: IllegalArgumentException) { error = e.message }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
    if (pickTarget) com.lifetrack.app.ui.components.DatePickerDialogCompat(target ?: c.time.today().plusMonths(3), null, onDismiss = { pickTarget = false }) { target = it; pickTarget = false }
}
