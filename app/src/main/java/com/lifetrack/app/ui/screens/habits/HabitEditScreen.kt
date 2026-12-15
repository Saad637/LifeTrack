package com.lifetrack.app.ui.screens.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifetrack.app.AppContainer
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.domain.Schedule
import com.lifetrack.app.ui.appViewModel
import com.lifetrack.app.ui.components.TimePickerDialog
import com.lifetrack.app.ui.theme.HabitPalette
import com.lifetrack.app.util.formatMinutes
import com.lifetrack.app.util.narrow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek

data class HabitForm(
    val loaded: Boolean = false,
    val isEdit: Boolean = false,
    val name: String = "",
    val description: String = "",
    val frequency: Frequency = Frequency.DAILY,
    val daysMask: Int = HabitEntity.ALL_DAYS_MASK,
    val interval: String = "2",
    val reminderEnabled: Boolean = false,
    val reminderMinutes: Int = 8 * 60,
    val alarm: Boolean = false,
    val colorIndex: Int = 0,
    /** Measurable habit: a daily target such as 8 (glasses). */
    val measurable: Boolean = false,
    val target: String = "8",
    val unit: String = "",
    val error: String? = null,
    val saved: Boolean = false,
    val saving: Boolean = false
)

class HabitEditViewModel(private val c: AppContainer, private val habitId: Long?) : ViewModel() {
    private val _form = MutableStateFlow(HabitForm())
    val form = _form.asStateFlow()

    init {
        viewModelScope.launch {
            val h = habitId?.let { c.habits.get(it) }
            _form.value = if (h == null) HabitForm(loaded = true, colorIndex = (System.currentTimeMillis() % HabitPalette.size).toInt())
            else HabitForm(
                loaded = true,
                isEdit = true,
                name = h.name,
                description = h.description,
                frequency = h.frequency,
                daysMask = h.daysOfWeekMask,
                interval = h.intervalDays.toString(),
                reminderEnabled = h.reminderEnabled,
                reminderMinutes = h.reminderMinutes ?: 8 * 60,
                alarm = h.alarm,
                colorIndex = h.colorIndex,
                measurable = h.measurable,
                target = if (h.measurable) h.targetCount.toString() else "8",
                unit = h.unit
            )
        }
    }

    fun edit(transform: (HabitForm) -> HabitForm) = _form.update { transform(it).copy(error = null) }

    fun save() {
        val f = _form.value
        if (f.saving) return
        _form.update { it.copy(saving = true) }
        viewModelScope.launch {
            val input = HabitInput(
                name = f.name,
                description = f.description,
                frequency = f.frequency,
                daysOfWeekMask = f.daysMask,
                intervalDays = f.interval.toIntOrNull() ?: 0,
                reminderEnabled = f.reminderEnabled,
                reminderMinutes = if (f.reminderEnabled) f.reminderMinutes else null,
                alarm = f.alarm,
                colorIndex = f.colorIndex,
                targetCount = if (f.measurable) (f.target.toIntOrNull() ?: 0) else 1,
                unit = if (f.measurable) f.unit else ""
            )
            try {
                if (habitId == null) c.habits.add(input) else c.habits.update(habitId, input)
                _form.update { it.copy(saved = true, saving = false) }
            } catch (e: IllegalArgumentException) {
                _form.update { it.copy(error = e.message, saving = false) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HabitEditScreen(habitId: Long?, onDone: () -> Unit) {
    val vm = appViewModel(key = "habit-edit-$habitId") { HabitEditViewModel(it, habitId) }
    val f by vm.form.collectAsStateWithLifecycle()
    var showTime by remember { mutableStateOf(false) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (f.isEdit) "Edit habit" else "New habit") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { TextButton(onClick = vm::save, enabled = f.loaded && !f.saving) { Text("Save") } }
            )
        }
    ) { padding ->
        if (!f.loaded) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedTextField(
                value = f.name,
                onValueChange = { v -> vm.edit { it.copy(name = v.take(80)) } },
                label = { Text("Habit name") },
                placeholder = { Text("e.g. Practice DSA") },
                singleLine = true,
                isError = f.error != null && f.name.isBlank(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = f.description,
                onValueChange = { v -> vm.edit { it.copy(description = v.take(500)) } },
                label = { Text("Description (optional)") },
                placeholder = { Text("e.g. Solve 2 LeetCode problems") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )

            Text("Frequency", style = MaterialTheme.typography.titleSmall)
            val options = listOf(Frequency.DAILY to "Every day", Frequency.WEEKDAYS to "Specific days", Frequency.INTERVAL to "Custom")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (freq, label) ->
                    SegmentedButton(
                        selected = f.frequency == freq,
                        onClick = { vm.edit { it.copy(frequency = freq) } },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size)
                    ) { Text(label, maxLines = 1) }
                }
            }
            when (f.frequency) {
                Frequency.WEEKDAYS -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DayOfWeek.entries.forEach { d ->
                            val on = Schedule.maskHas(f.daysMask, d)
                            FilterChip(
                                selected = on,
                                onClick = { vm.edit { it.copy(daysMask = it.daysMask xor (1 shl (d.value - 1))) } },
                                label = { Text(d.name.take(3).lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.edit { it.copy(daysMask = 0b0011111) } }) { Text("Weekdays") }
                        TextButton(onClick = { vm.edit { it.copy(daysMask = 0b1100000) } }) { Text("Weekends") }
                        TextButton(onClick = { vm.edit { it.copy(daysMask = HabitEntity.ALL_DAYS_MASK) } }) { Text("All") }
                    }
                }
                Frequency.INTERVAL -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Repeat every", Modifier.padding(end = 12.dp))
                        OutlinedTextField(
                            value = f.interval,
                            onValueChange = { v -> vm.edit { it.copy(interval = v.filter(Char::isDigit).take(3)) } },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                            modifier = Modifier.widthIn(max = 90.dp)
                        )
                        Text("days", Modifier.padding(start = 12.dp))
                    }
                    Text(
                        "Counted from the day you save. Example: every 2 days = today, the day after tomorrow, …",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Frequency.DAILY -> Unit
            }
            ListItem(
                headlineContent = { Text("Count towards a daily target") },
                supportingContent = { Text(if (f.measurable) "Done when you reach the target. Tap +1 as you go." else "For habits like 8 glasses of water or 20 pages") },
                trailingContent = { Switch(checked = f.measurable, onCheckedChange = { on -> vm.edit { it.copy(measurable = on) } }) }
            )
            if (f.measurable) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = f.target,
                    onValueChange = { v -> vm.edit { it.copy(target = v.filter(Char::isDigit).take(5)) } },
                    label = { Text("Daily target") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = f.unit,
                    onValueChange = { v -> vm.edit { it.copy(unit = v.take(20)) } },
                    label = { Text("Unit (e.g. glasses)") },
                    singleLine = true,
                    modifier = Modifier.weight(1.4f)
                )
            }
            if (f.isEdit) Text(
                "Changing the schedule applies from today. Past history stays as recorded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            ListItem(
                headlineContent = { Text("Reminder") },
                supportingContent = { Text(if (f.reminderEnabled) "Daily at ${formatMinutes(f.reminderMinutes)} on scheduled days" else "Off") },
                leadingContent = { Icon(Icons.Filled.Alarm, null) },
                trailingContent = { Switch(checked = f.reminderEnabled, onCheckedChange = { on -> vm.edit { it.copy(reminderEnabled = on) } }) },
                modifier = Modifier.clickable(enabled = f.reminderEnabled) { showTime = true }
            )
            if (f.reminderEnabled) {
                TextButton(onClick = { showTime = true }) { Text("Change time: ${formatMinutes(f.reminderMinutes)}") }
                com.lifetrack.app.ui.components.AlarmToggle(f.alarm) { on -> vm.edit { it.copy(alarm = on) } }
            }

            Text("Color", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HabitPalette.forEachIndexed { i, color ->
                    ColorDot(color, selected = f.colorIndex == i) { vm.edit { it.copy(colorIndex = i) } }
                }
            }

            f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(4.dp))
            Button(onClick = vm::save, enabled = !f.saving, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (f.isEdit) "Save changes" else "Create habit")
            }
        }
    }
    if (showTime) TimePickerDialog(f.reminderMinutes, { showTime = false }) { m -> vm.edit { it.copy(reminderMinutes = m) } }
}

@Composable
private fun ColorDot(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(color)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (selected) "Selected color" else "Color" },
        contentAlignment = Alignment.Center
    ) { if (selected) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
}
