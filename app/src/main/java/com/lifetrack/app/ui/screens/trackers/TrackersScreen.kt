package com.lifetrack.app.ui.screens.trackers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.TrackerEntity
import com.lifetrack.app.data.db.TrackerEntryEntity
import com.lifetrack.app.data.repository.TrackerInput
import com.lifetrack.app.domain.TrackerStats
import com.lifetrack.app.ui.components.ConfirmDialog
import com.lifetrack.app.ui.components.EmptyState
import com.lifetrack.app.ui.components.ValueLineChart
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatNumber
import com.lifetrack.app.util.shortLabel
import kotlinx.coroutines.launch

/** Custom progress trackers: body weight, savings, pages read, water, anything with a number. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackersScreen(onBack: () -> Unit) {
    val c = (androidx.compose.ui.platform.LocalContext.current.applicationContext as LifeTrackApp).container
    val trackers by c.trackers.trackers.collectAsStateWithLifecycle(initialValue = null)
    val entries by c.trackers.entries.collectAsStateWithLifecycle(initialValue = emptyList())
    var edit by remember { mutableStateOf<TrackerEntity?>(null) }
    var create by remember { mutableStateOf(false) }
    var addEntry by remember { mutableStateOf<TrackerEntity?>(null) }
    var history by remember { mutableStateOf<TrackerEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Progress trackers") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        floatingActionButton = { FloatingActionButton(onClick = { create = true }) { Icon(Icons.Filled.Add, "Add tracker") } }
    ) { padding ->
        val list = trackers ?: return@Scaffold
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(Icons.Filled.TrendingUp, "Track anything", "Body weight, money saved, pages read, water, running distance, CGPA… Add a tracker, log a number whenever you want, and see your progress towards your goal.") {
                    FilledTonalButton(onClick = { create = true }) { Text("Add a tracker") }
                }
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(list, key = { it.id }) { t ->
                TrackerCard(t, entries, onAdd = { addEntry = t }, onEdit = { edit = t }, onHistory = { history = t })
            }
        }
    }
    if (create || edit != null) TrackerDialog(edit, onDismiss = { create = false; edit = null })
    addEntry?.let { t -> EntryDialog(t, onDismiss = { addEntry = null }) }
    history?.let { t -> HistoryDialog(t, entries.filter { it.trackerId == t.id }.sortedByDescending { it.date }, onDismiss = { history = null }) }
}

@Composable
private fun TrackerCard(t: TrackerEntity, entries: List<TrackerEntryEntity>, onAdd: () -> Unit, onEdit: () -> Unit, onHistory: () -> Unit) {
    val sum = TrackerStats.summary(t, entries)
    val series = TrackerStats.series(t, entries)
    val color = habitColor(t.colorIndex)
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onHistory),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(8.dp))
                Text(t.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "Edit ${t.name}") }
                FilledTonalButton(onClick = onAdd) { Text(if (t.cumulative) "Add" else "Log") }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(sum.current?.let { formatNumber(it) } ?: "—", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.width(4.dp))
                Text(t.unit, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
                Spacer(Modifier.weight(1f))
                t.target?.let { Text("Goal ${formatNumber(it)} ${t.unit}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (!t.cumulative && sum.change != null && sum.entries > 1) {
                val good = if (t.higherIsBetter) sum.change >= 0 else sum.change <= 0
                Text(
                    (if (sum.change >= 0) "+" else "") + formatNumber(sum.change) + " ${t.unit} since you started",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (good) com.lifetrack.app.ui.theme.LocalStatusColors.current.completed else com.lifetrack.app.ui.theme.LocalStatusColors.current.missed
                )
            }
            sum.progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = color, trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {}
                )
                Text("$p% of goal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (series.size >= 2) ValueLineChart(series.map { it.second }, series.map { it.first.shortLabel().substringAfter(", ") }, color = color, target = t.target)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerDialog(t: TrackerEntity?, onDismiss: () -> Unit) {
    val c = (androidx.compose.ui.platform.LocalContext.current.applicationContext as LifeTrackApp).container
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(t?.name ?: "") }
    var unit by remember { mutableStateOf(t?.unit ?: "") }
    var target by remember { mutableStateOf(t?.target?.let { formatNumber(it) } ?: "") }
    var higher by remember { mutableStateOf(t?.higherIsBetter ?: true) }
    var cumulative by remember { mutableStateOf(t?.cumulative ?: false) }
    var color by remember { mutableStateOf(t?.colorIndex ?: 0) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (t == null) "New tracker" else "Edit tracker") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, placeholder = { Text("e.g. Body weight") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(unit, { unit = it.take(15) }, label = { Text("Unit") }, placeholder = { Text("kg") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(target, { v -> target = v.filter { it.isDigit() || it == '.' || it == '-' }.take(10) }, label = { Text("Goal (optional)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(!cumulative, { cumulative = false }); Text("Each entry is the current value (weight, CGPA)") }
                Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(cumulative, { cumulative = true }); Text("Entries add up (money saved, pages read)") }
                if (!cumulative) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(!higher, { higher = !it }); Text("Lower is better (e.g. losing weight)") }
                com.lifetrack.app.ui.components.ColorPickerRow(color) { color = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (t != null) TextButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(4.dp)); Text("Delete tracker", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    val input = TrackerInput(name, unit, target.toDoubleOrNull(), higher || cumulative, cumulative, color)
                    try {
                        if (t == null) c.trackers.add(input) else c.trackers.update(t.id, input)
                        onDismiss()
                    } catch (e: IllegalArgumentException) { error = e.message }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
    if (confirmDelete && t != null) ConfirmDialog("Delete ${t.name}?", "The tracker and all its entries will be deleted.", "Delete",
        onConfirm = { scope.launch { c.trackers.delete(t.id); onDismiss() } }, onDismiss = { confirmDelete = false }, destructive = true)
}

@Composable
private fun EntryDialog(t: TrackerEntity, onDismiss: () -> Unit) {
    val c = (androidx.compose.ui.platform.LocalContext.current.applicationContext as LifeTrackApp).container
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value, { v -> value = v.filter { it.isDigit() || it == '.' || it == '-' }.take(10) },
                    label = { Text(if (t.cumulative) "Amount to add today" else "Today's value") }, suffix = { Text(t.unit) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(note, { note = it.take(200) }, label = { Text("Note (optional)") }, singleLine = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = value.toDoubleOrNull() != null, onClick = {
                scope.launch {
                    try { c.trackers.addEntry(t.id, value.toDouble(), note = note); onDismiss() } catch (e: IllegalArgumentException) { error = e.message }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun HistoryDialog(t: TrackerEntity, entries: List<TrackerEntryEntity>, onDismiss: () -> Unit) {
    val c = (androidx.compose.ui.platform.LocalContext.current.applicationContext as LifeTrackApp).container
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${t.name} history") },
        text = {
            if (entries.isEmpty()) Text("No entries yet.")
            else LazyColumn(Modifier.height(360.dp)) {
                items(entries, key = { it.id }) { e ->
                    ListItem(
                        headlineContent = { Text("${formatNumber(e.value)} ${t.unit}") },
                        supportingContent = { Text(e.date.shortLabel() + (e.note.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")) },
                        trailingContent = { IconButton(onClick = { scope.launch { c.trackers.deleteEntry(e.id) } }) { Icon(Icons.Filled.Delete, "Delete entry") } }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
