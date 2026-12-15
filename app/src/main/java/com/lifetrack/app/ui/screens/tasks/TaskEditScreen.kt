package com.lifetrack.app.ui.screens.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.db.TaskKind
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.ConfirmDialog
import com.lifetrack.app.ui.components.DatePickerDialogCompat
import com.lifetrack.app.ui.components.TimePickerDialog
import com.lifetrack.app.util.formatMinutes
import com.lifetrack.app.util.fullLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class TaskForm(
    val loaded: Boolean = false,
    val isEdit: Boolean = false,
    val title: String = "",
    val description: String = "",
    val priority: Priority = Priority.MEDIUM,
    val dueDate: LocalDate = LocalDate.now(),
    val originalDueDate: LocalDate? = null,
    val dueMinutes: Int? = null,
    val reminderEnabled: Boolean = false,
    val reminderMinutes: Int = 9 * 60,
    val reminderDaysBefore: Int = 0,
    val alarm: Boolean = false,
    val kind: TaskKind = TaskKind.GENERAL,
    val courseId: Long? = null,
    val score: String = "",
    val maxScore: String = "",
    val topicId: Long? = null,
    val estimated: String = "",
    val academicStatus: com.lifetrack.app.data.db.AcademicStatus = com.lifetrack.app.data.db.AcademicStatus.NOT_STARTED,
    val assignedDate: LocalDate? = null,
    val completed: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
    val saving: Boolean = false
)

class TaskEditViewModel(
    private val c: AppContainer,
    private val taskId: Long?,
    private val initialKind: TaskKind = TaskKind.GENERAL,
    private val initialCourse: Long? = null
) : ViewModel() {
    private val _form = MutableStateFlow(TaskForm(dueDate = c.time.today()))
    val courses = c.study.courses.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val topics = c.study.topics.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val form = _form.asStateFlow()
    val today: LocalDate get() = c.time.today()

    init {
        viewModelScope.launch {
            val t = taskId?.let { c.tasks.get(it) }
            _form.value = if (t == null) TaskForm(
                loaded = true, dueDate = c.time.today(), kind = initialKind, courseId = initialCourse,
                // Academic deadlines default to a reminder the evening before.
                reminderDaysBefore = if (initialKind.academic) 1 else 0,
                reminderMinutes = if (initialKind.academic) 20 * 60 else 9 * 60,
                assignedDate = if (initialKind.assignment) c.time.today() else null,
                reminderEnabled = initialKind.academic && initialKind != TaskKind.STUDY
            ).let { if (initialKind == TaskKind.STUDY) it.copy(reminderDaysBefore = 0, reminderMinutes = 9 * 60) else it }
            else TaskForm(
                loaded = true, isEdit = true, title = t.title, description = t.description, priority = t.priority,
                dueDate = t.dueDate, originalDueDate = t.dueDate, dueMinutes = t.dueMinutes,
                reminderEnabled = t.reminderEnabled, reminderMinutes = t.reminderMinutes ?: 9 * 60,
                reminderDaysBefore = t.reminderDaysBefore, alarm = t.alarm, kind = t.kind, courseId = t.courseId,
                score = t.score?.let { com.lifetrack.app.util.formatNumber(it) } ?: "",
                maxScore = t.maxScore?.let { com.lifetrack.app.util.formatNumber(it) } ?: "",
                topicId = t.topicId, estimated = t.estimatedMinutes?.toString() ?: "", academicStatus = t.academicStatus,
                assignedDate = t.assignedDate,
                completed = t.completed
            )
        }
    }

    fun edit(transform: (TaskForm) -> TaskForm) = _form.update { transform(it).copy(error = null) }

    fun save() {
        val f = _form.value
        if (f.saving) return
        _form.update { it.copy(saving = true) }
        viewModelScope.launch {
            val input = TaskInput(
                title = f.title, description = f.description, priority = f.priority, dueDate = f.dueDate,
                dueMinutes = f.dueMinutes, reminderEnabled = f.reminderEnabled,
                reminderMinutes = if (f.reminderEnabled) f.reminderMinutes else null,
                reminderDaysBefore = if (f.reminderEnabled) f.reminderDaysBefore else 0,
                alarm = f.reminderEnabled && f.alarm,
                kind = f.kind, courseId = f.courseId,
                score = f.score.toDoubleOrNull(), maxScore = f.maxScore.toDoubleOrNull(),
                topicId = f.topicId?.takeIf { f.courseId != null }, estimatedMinutes = f.estimated.toIntOrNull()?.takeIf { it > 0 },
                academicStatus = if (f.kind.assignment || f.kind.exam) f.academicStatus else null,
                assignedDate = f.assignedDate?.takeIf { f.kind.assignment }
            )
            if ((f.score.isNotBlank() && f.score.toDoubleOrNull() == null) || (f.maxScore.isNotBlank() && f.maxScore.toDoubleOrNull() == null)) {
                _form.update { it.copy(error = "Marks must be numbers", saving = false) }
                return@launch
            }
            try {
                if (taskId == null) c.tasks.add(input) else c.tasks.update(taskId, input)
                _form.update { it.copy(saved = true, saving = false) }
            } catch (e: IllegalArgumentException) {
                _form.update { it.copy(error = e.message, saving = false) }
            }
        }
    }

    fun delete() = viewModelScope.launch {
        taskId?.let { c.tasks.delete(it) }
        _form.update { it.copy(saved = true) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TaskEditScreen(taskId: Long?, onDone: () -> Unit, initialKind: TaskKind = TaskKind.GENERAL, initialCourse: Long? = null) {
    val vm = appViewModel(key = "task-edit-$taskId-$initialKind-$initialCourse") { TaskEditViewModel(it, taskId, initialKind, initialCourse) }
    val f by vm.form.collectAsStateWithLifecycle()
    val courses by vm.courses.collectAsStateWithLifecycle()
    val topics by vm.topics.collectAsStateWithLifecycle()
    var pickAssigned by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickDue by remember { mutableStateOf(false) }
    var pickReminder by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    val today = vm.today

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text((if (f.isEdit) "Edit " else "New ") + if (f.kind.academic) f.kind.label.lowercase() else "task") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (f.isEdit) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete task") }
                    TextButton(onClick = vm::save, enabled = f.loaded && !f.saving) { Text("Save") }
                }
            )
        }
    ) { padding ->
        if (!f.loaded) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = f.title,
                onValueChange = { v -> vm.edit { it.copy(title = v.take(120)) } },
                label = { Text(if (f.kind.academic) "${f.kind.label} title" else "Task title") },
                placeholder = { Text("e.g. Submit OS assignment") },
                singleLine = true,
                isError = f.error != null && f.title.isBlank(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = f.description,
                onValueChange = { v -> vm.edit { it.copy(description = v.take(1000)) } },
                label = { Text("Description (optional)") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            Text("Type", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TaskKind.entries.forEach { k ->
                    FilterChip(selected = f.kind == k, onClick = { vm.edit { it.copy(kind = k) } }, label = { Text(k.label) })
                }
            }
            if (f.kind.academic || courses.isNotEmpty()) {
                Text("Course", style = MaterialTheme.typography.titleSmall)
                if (courses.isEmpty()) Text("Add courses in the Study tab to link items to a course.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = f.courseId == null, onClick = { vm.edit { it.copy(courseId = null) } }, label = { Text("None") })
                    courses.filter { !it.archived || it.id == f.courseId }.forEach { co ->
                        FilterChip(selected = f.courseId == co.id, onClick = { vm.edit { it.copy(courseId = co.id, topicId = null) } }, label = { Text(co.code.ifBlank { co.name }) })
                    }
                }
            }
            val courseTopics = topics.filter { it.courseId == f.courseId }
            if (f.courseId != null && courseTopics.isNotEmpty() && (f.kind == TaskKind.STUDY || f.kind.assignment)) {
                Text("Topic", style = MaterialTheme.typography.titleSmall)
                com.lifetrack.app.ui.components.ChipRow(listOf<Pair<Long?, String>>(null to "None") + courseTopics.map { it.id to it.title }, f.topicId) { id -> vm.edit { it.copy(topicId = id) } }
            }
            if (f.kind == TaskKind.STUDY) {
                OutlinedTextField(
                    f.estimated, { v -> vm.edit { it.copy(estimated = v.filter { ch -> ch.isDigit() }.take(4)) } },
                    label = { Text("Estimated time (minutes)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                )
                Text("Actual time = study timer sessions you link to this task.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (f.kind.assignment || f.kind.exam) {
                Text(if (f.kind.exam) "Preparation status" else "Status", style = MaterialTheme.typography.titleSmall)
                val options = com.lifetrack.app.data.db.AcademicStatus.entries.filter { f.kind.assignment || it != com.lifetrack.app.data.db.AcademicStatus.SUBMITTED }
                com.lifetrack.app.ui.components.ChipRow(options.map { it to it.label }, f.academicStatus) { st -> vm.edit { it.copy(academicStatus = st) } }
            }
            if (f.kind.assignment) {
                ListItem(
                    headlineContent = { Text("Assigned date") },
                    supportingContent = { Text(f.assignedDate?.fullLabel() ?: "Not set") },
                    leadingContent = { Icon(Icons.Filled.Event, null) },
                    trailingContent = { if (f.assignedDate != null) TextButton(onClick = { vm.edit { it.copy(assignedDate = null) } }) { Text("Clear") } },
                    modifier = Modifier.clickable { pickAssigned = true }
                )
            }
            Text("Priority", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Priority.entries.forEachIndexed { i, p ->
                    SegmentedButton(
                        selected = f.priority == p,
                        onClick = { vm.edit { it.copy(priority = p) } },
                        shape = SegmentedButtonDefaults.itemShape(i, Priority.entries.size)
                    ) { Text(p.name.lowercase().replaceFirstChar { it.uppercase() }) }
                }
            }
            ListItem(
                headlineContent = { Text("Due date") },
                supportingContent = { Text(f.dueDate.fullLabel()) },
                leadingContent = { Icon(Icons.Filled.Event, null) },
                modifier = Modifier.clickable { pickDate = true }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { vm.edit { it.copy(dueDate = today) } }, label = { Text("Today") })
                AssistChip(onClick = { vm.edit { it.copy(dueDate = today.plusDays(1)) } }, label = { Text("Tomorrow") })
                AssistChip(onClick = { vm.edit { it.copy(dueDate = today.plusWeeks(1)) } }, label = { Text("Next week") })
            }
            ListItem(
                headlineContent = { Text("Due time (optional)") },
                supportingContent = { Text(f.dueMinutes?.let { formatMinutes(it) + " · deadline alert before this time" } ?: "Any time that day") },
                leadingContent = { Icon(Icons.Filled.Schedule, null) },
                trailingContent = { if (f.dueMinutes != null) TextButton(onClick = { vm.edit { it.copy(dueMinutes = null) } }) { Text("Clear") } },
                modifier = Modifier.clickable { pickDue = true }
            )
            ListItem(
                headlineContent = { Text("Reminder") },
                supportingContent = {
                    Text(
                        if (!f.reminderEnabled) "Off"
                        else formatMinutes(f.reminderMinutes) + when (f.reminderDaysBefore) {
                            0 -> " on the due date"
                            1 -> ", 1 day before"
                            else -> ", ${f.reminderDaysBefore} days before"
                        }
                    )
                },
                leadingContent = { Icon(Icons.Filled.Alarm, null) },
                trailingContent = { Switch(checked = f.reminderEnabled, onCheckedChange = { on -> vm.edit { it.copy(reminderEnabled = on) } }) },
                modifier = Modifier.clickable(enabled = f.reminderEnabled) { pickReminder = true }
            )
            if (f.reminderEnabled) {
                OutlinedButton(onClick = { pickReminder = true }) { Text("Change reminder time") }
                Text("Remind me", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "On the day", 1 to "1 day before", 2 to "2 days before", 3 to "3 days before", 7 to "1 week before").forEach { (d, label) ->
                        FilterChip(selected = f.reminderDaysBefore == d, onClick = { vm.edit { it.copy(reminderDaysBefore = d) } }, label = { Text(label) })
                    }
                }
                com.lifetrack.app.ui.components.AlarmToggle(f.alarm) { on -> vm.edit { it.copy(alarm = on) } }
            }
            if (f.kind.academic && f.isEdit) {
                Text("Marks (optional)", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(f.score, { v -> vm.edit { it.copy(score = v.filter { c -> c.isDigit() || c == '.' }.take(6)) } }, label = { Text("Obtained") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(f.maxScore, { v -> vm.edit { it.copy(maxScore = v.filter { c -> c.isDigit() || c == '.' }.take(6)) } }, label = { Text("Total") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
            }
            f.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = vm::save, enabled = !f.saving, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (f.isEdit) "Save changes" else "Add " + if (f.kind.academic) f.kind.label.lowercase() else "task")
            }
        }
    }
    val minDate = if (f.isEdit && f.originalDueDate != null && f.originalDueDate!!.isBefore(today)) f.originalDueDate else today
    if (pickDate) DatePickerDialogCompat(f.dueDate, minDate, { pickDate = false }) { d -> vm.edit { it.copy(dueDate = d) } }
    if (pickAssigned) DatePickerDialogCompat(f.assignedDate ?: today, null, { pickAssigned = false }) { d -> vm.edit { it.copy(assignedDate = d) } }
    if (pickDue) TimePickerDialog(f.dueMinutes ?: (17 * 60), { pickDue = false }) { m ->
        // Picking a due time switches on a reminder at that time, unless a reminder is already set.
        vm.edit { if (it.reminderEnabled) it.copy(dueMinutes = m) else it.copy(dueMinutes = m, reminderEnabled = true, reminderMinutes = m, reminderDaysBefore = 0) }
    }
    if (pickReminder) TimePickerDialog(f.reminderMinutes, { pickReminder = false }) { m -> vm.edit { it.copy(reminderMinutes = m) } }
    if (confirmDelete) ConfirmDialog("Delete task?", "“${f.title}” will be permanently deleted.", "Delete", onConfirm = vm::delete, onDismiss = { confirmDelete = false }, destructive = true)
}
