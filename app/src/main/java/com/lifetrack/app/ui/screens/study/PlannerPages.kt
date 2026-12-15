package com.lifetrack.app.ui.screens.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifetrack.app.data.db.AttendanceEntity
import com.lifetrack.app.data.db.AttendanceStatus
import com.lifetrack.app.data.db.ClassKind
import com.lifetrack.app.data.db.ClassSlotEntity
import com.lifetrack.app.data.db.CourseEntity
import com.lifetrack.app.data.repository.SlotInput
import com.lifetrack.app.domain.AttendanceStats
import com.lifetrack.app.domain.StudyPlanner
import com.lifetrack.app.ui.components.*
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatMinutes
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

private fun dayName(d: Int) = DayOfWeek.of(d).name.lowercase().replaceFirstChar { it.uppercase() }

/** Colour for an attendance status. */
@Composable
fun attendanceColor(s: AttendanceStatus?) = when (s) {
    AttendanceStatus.PRESENT -> LocalStatusColors.current.completed
    AttendanceStatus.LATE -> MaterialTheme.colorScheme.tertiary
    AttendanceStatus.ABSENT -> LocalStatusColors.current.missed
    AttendanceStatus.CANCELLED -> LocalStatusColors.current.skipped
    null -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** One line of attendance advice against the university's minimum. */
fun attendanceAdvice(st: AttendanceStats, target: Int): String = when {
    st.held == 0 -> "No classes marked yet"
    (st.percent ?: 0) >= target -> st.canMiss(target).let { if (it == 0) "At ${target}% exactly: don't miss the next class" else "You can miss $it more class${if (it == 1) "" else "es"} and stay above $target%" }
    else -> st.neededFor(target).let { "Below $target%: attend the next $it class${if (it == 1) "" else "es"} in a row to get back" }
}

/** A class row with attendance buttons (only for classes that have started). */
@Composable
fun ClassRow(
    slot: ClassSlotEntity, course: CourseEntity?, date: LocalDate, record: AttendanceEntity?, canMark: Boolean,
    onMark: (AttendanceStatus?) -> Unit, onClick: (() -> Unit)? = null
) {
    val color = habitColor(course?.colorIndex ?: 0)
    Card(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 4.dp, height = 34.dp).padding(end = 0.dp)) { Surface(color = color, shape = RoundedCornerShape(2.dp), modifier = Modifier.fillMaxSize()) {} }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(course?.name ?: "Subject", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${formatMinutes(slot.startMinutes)}–${formatMinutes(slot.endMinutes)} · ${slot.kind.label}" + (slot.room.takeIf { it.isNotBlank() }?.let { " · Room $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                record?.let { StatusChip(it.status.label, attendanceColor(it.status)) }
            }
            if (canMark) Row(Modifier.padding(top = 6.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AttendanceStatus.entries.forEach { st ->
                    FilterChip(
                        selected = record?.status == st,
                        onClick = { onMark(if (record?.status == st) null else st) },
                        label = { Text(st.label) }
                    )
                }
            }
        }
    }
}

/** Weekly timetable: add, edit and delete classes; today's classes with attendance. */
@Composable
fun TimetableScreen(onBack: () -> Unit) {
    val c = container()
    val slots by c.timetable.slots.collectAsStateWithLifecycle(initialValue = emptyList())
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val attendance by c.timetable.attendance.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val s = settingsState(c)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<ClassSlotEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    val active = courses.filter { !it.archived }
    val byId = courses.associateBy { it.id }
    val nowMinutes = c.time.now().let { it.hour * 60 + it.minute }

    BackScaffold("Timetable", onBack, snackbar = snackbar, fab = {
        if (active.isNotEmpty()) ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add class") })
    }) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active.isEmpty()) item {
                EmptyState(Icons.Filled.CalendarMonth, "Add a subject first", "Add your subjects in the Study tab, then add their weekly classes here.")
            } else if (slots.isEmpty()) item {
                EmptyState(Icons.Filled.CalendarMonth, "No classes yet", "Add each weekly lecture or lab. LifeTrack reminds you before class and asks if you attended afterwards.")
            }
            (1..7).forEach { d ->
                val list = slots.filter { it.dayOfWeek == d }
                if (list.isEmpty()) return@forEach
                val isToday = d == today.dayOfWeek.value
                item(key = "h$d") { SectionHeader(dayName(d) + if (isToday) " (today)" else "") }
                items(list, key = { "s${it.id}" }) { slot ->
                    val record = if (isToday) attendance.firstOrNull { it.courseId == slot.courseId && it.date == today && it.startMinutes == slot.startMinutes } else null
                    ClassRow(slot, byId[slot.courseId], today, record, canMark = isToday && slot.startMinutes <= nowMinutes, onMark = { st ->
                        scope.launch { runCatching { c.timetable.mark(slot.courseId, today, slot.startMinutes, st) }.onFailure { snackbar.showSnackbar(it.message ?: "Couldn't save") } }
                    }, onClick = { editing = slot })
                }
            }
            if (slots.isNotEmpty()) item {
                Text(
                    if (s.classReminders) "Reminder ${s.classReminderLeadMinutes} min before each class" + (if (s.attendancePrompts) ", and an attendance question when it ends." else ".") + " Change this in Settings → Study."
                    else "Class reminders are off (Settings → Study).",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (adding || editing != null) SlotDialog(
        initial = editing, courses = active.ifEmpty { courses },
        onDismiss = { adding = false; editing = null },
        onSave = { input ->
            val id = editing?.id
            scope.launch {
                runCatching { if (id == null) c.timetable.addSlot(input) else c.timetable.updateSlot(id, input) }
                    .onSuccess { adding = false; editing = null }
                    .onFailure { snackbar.showSnackbar(it.message ?: "Couldn't save") }
            }
        },
        onDelete = editing?.let { e -> { scope.launch { c.timetable.deleteSlot(e.id); editing = null } } }
    )
}

@Composable
private fun SlotDialog(initial: ClassSlotEntity?, courses: List<CourseEntity>, onDismiss: () -> Unit, onSave: (SlotInput) -> Unit, onDelete: (() -> Unit)?) {
    var course by remember { mutableStateOf(initial?.courseId ?: courses.firstOrNull()?.id) }
    var day by remember { mutableIntStateOf(initial?.dayOfWeek ?: LocalDate.now().dayOfWeek.value) }
    var start by remember { mutableIntStateOf(initial?.startMinutes ?: 9 * 60) }
    var end by remember { mutableIntStateOf(initial?.endMinutes ?: (10 * 60 + 30)) }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    var kind by remember { mutableStateOf(initial?.kind ?: ClassKind.LECTURE) }
    var pick by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add class" else "Edit class") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Subject", style = MaterialTheme.typography.labelLarge)
                ChipRow(courses.map { it.id to it.code.ifBlank { it.name } }, course ?: -1L) { course = it }
                Text("Day", style = MaterialTheme.typography.labelLarge)
                ChipRow((1..7).map { it to dayName(it).take(3) }, day) { day = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick = "start" }, modifier = Modifier.weight(1f)) { Text("Starts ${formatMinutes(start)}") }
                    OutlinedButton(onClick = { pick = "end" }, modifier = Modifier.weight(1f)) { Text("Ends ${formatMinutes(end)}") }
                }
                ChipRow(ClassKind.entries.map { it to it.label }, kind) { kind = it }
                OutlinedTextField(room, { room = it.take(40) }, label = { Text("Room (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { course?.let { onSave(SlotInput(it, day, start, end, room, kind)) } }, enabled = course != null) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
    when (pick) {
        "start" -> TimePickerDialog(start, { pick = null }) { m -> start = m; if (end <= m) end = (m + 60).coerceAtMost(1440); pick = null }
        "end" -> TimePickerDialog(end, { pick = null }) { m -> end = m; pick = null }
    }
}

/** Grades: grade per subject, semester GPA and overall CGPA (credit-hour weighted). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun GradesScreen(onBack: () -> Unit) {
    val c = container()
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<CourseEntity?>(null) }
    val semesters = StudyPlanner.semesters(courses)
    val cgpa = StudyPlanner.gpa(courses)
    BackScaffold("Grades & CGPA", onBack) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                CardSection {
                    Text("CGPA", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(cgpa?.let { "%.2f".format(it) } ?: "–", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${courses.count { it.gradePoints != null }} graded subjects · ${courses.filter { it.gradePoints != null }.sumOf { it.creditHours }} credit hours. " +
                            "GPA = Σ(grade points × credit hours) ÷ Σ credit hours. Ungraded subjects don't count.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (courses.isEmpty()) item { EmptyState(Icons.Filled.School, "No subjects yet", "Add subjects in the Study tab (with their semester and credit hours) to calculate your GPA.") }
            semesters.forEach { sem ->
                item(key = "sem${sem.semester}") {
                    SectionHeader("${sem.semester} · GPA ${sem.gpa?.let { "%.2f".format(it) } ?: "–"}")
                }
                items(sem.courses, key = { "c${it.id}" }) { co ->
                    ListItem(
                        headlineContent = { Text(co.name) },
                        supportingContent = { Text("${co.code.ifBlank { "No code" }} · ${co.creditHours} credit hours" + if (co.archived) " · archived" else "") },
                        trailingContent = {
                            AssistChip(onClick = { editing = co }, label = {
                                Text(co.gradePoints?.let { "${StudyPlanner.gradeLabel(it)} (${"%.2f".format(it)})" } ?: "Add grade")
                            })
                        },
                        modifier = Modifier.clickable { editing = co }
                    )
                }
            }
        }
    }
    editing?.let { co ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Grade for ${co.name}") },
            text = {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudyPlanner.gradeScale.forEach { g ->
                        FilterChip(selected = co.gradePoints == g.points, onClick = {
                            scope.launch { c.study.setGrade(co.id, g.points); editing = null }
                        }, label = { Text("${g.label} · ${g.points}") })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { scope.launch { c.study.setGrade(co.id, null); editing = null } }) { Text("Clear grade") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
}

/** Today's classes on the Study dashboard, with quick attendance once a class has started. */
@Composable
fun TodayClassesCard(onOpen: (String) -> Unit) {
    val c = container()
    val slots by c.timetable.slots.collectAsStateWithLifecycle(initialValue = emptyList())
    val courses by c.study.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val attendance by c.timetable.attendance.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by c.today.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    if (slots.isEmpty()) {
        if (courses.any { !it.archived }) OutlinedCard(onClick = { onOpen("timetable") }, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CalendarMonth, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Add your class timetable", style = MaterialTheme.typography.titleSmall)
                    Text("Get a reminder before each class and track attendance.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }
    val byId = courses.associateBy { it.id }
    val todays = StudyPlanner.classesOn(today, slots).filter { byId[it.courseId]?.archived == false }
    val now = c.time.now()
    val nowMinutes = now.hour * 60 + now.minute
    CardSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Today's classes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { onOpen("timetable") }) { Text("Timetable") }
        }
        if (todays.isEmpty()) {
            val next = StudyPlanner.nextClass(now, slots.filter { byId[it.courseId]?.archived == false })
            Text(
                next?.let { (d, sl) -> "No classes today. Next: ${byId[sl.courseId]?.name} on ${dayName(d.dayOfWeek.value)} at ${formatMinutes(sl.startMinutes)}." } ?: "No classes today.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            todays.forEach { slot ->
                val record = attendance.firstOrNull { it.courseId == slot.courseId && it.date == today && it.startMinutes == slot.startMinutes }
                ClassRow(slot, byId[slot.courseId], today, record, canMark = slot.startMinutes <= nowMinutes, onMark = { st ->
                    scope.launch { runCatching { c.timetable.mark(slot.courseId, today, slot.startMinutes, st) } }
                })
            }
        }
    }
}

/** Attendance summary for one subject (on the subject page). */
@Composable
fun AttendanceCard(courseId: Long) {
    val c = container()
    val attendance by c.timetable.attendance.collectAsStateWithLifecycle(initialValue = emptyList())
    val slots by c.timetable.slots.collectAsStateWithLifecycle(initialValue = emptyList())
    val s = settingsState(c)
    val mine = slots.filter { it.courseId == courseId }
    val st = StudyPlanner.attendance(courseId, attendance)
    if (mine.isEmpty() && st.held == 0 && st.cancelled == 0) return
    val target = s.attendanceTarget
    val ok = (st.percent ?: 100) >= target
    CardSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Attendance", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(st.percent?.let { "$it%" } ?: "–", style = MaterialTheme.typography.titleMedium, color = if (ok) LocalStatusColors.current.completed else MaterialTheme.colorScheme.error)
        }
        LinearProgressIndicator(
            progress = { (st.percent ?: 0) / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (ok) LocalStatusColors.current.completed else MaterialTheme.colorScheme.error, drawStopIndicator = {}
        )
        Text("Attended ${st.attended} of ${st.held}" + (if (st.cancelled > 0) " · ${st.cancelled} cancelled (not counted)" else "") + " · minimum $target%", style = MaterialTheme.typography.bodySmall)
        Text(attendanceAdvice(st, target), style = MaterialTheme.typography.bodySmall, color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        if (mine.isNotEmpty()) Text(
            "Classes: " + mine.joinToString(" · ") { "${dayName(it.dayOfWeek).take(3)} ${formatMinutes(it.startMinutes)}" },
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
