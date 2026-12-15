package com.lifetrack.app.ui.screens.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.TopicEntity
import com.lifetrack.app.data.db.TopicLevel
import com.lifetrack.app.data.db.TopicStatus
import com.lifetrack.app.domain.StudyAnalytics
import com.lifetrack.app.ui.components.ChipRow
import com.lifetrack.app.ui.components.SectionHeader
import com.lifetrack.app.ui.components.StatusChip
import com.lifetrack.app.ui.theme.LocalStatusColors
import kotlinx.coroutines.launch

@Composable
fun topicStatusColor(st: TopicStatus): Color {
    val sc = LocalStatusColors.current
    return when (st) {
        TopicStatus.NOT_STARTED -> MaterialTheme.colorScheme.outline
        TopicStatus.IN_PROGRESS -> MaterialTheme.colorScheme.primary
        TopicStatus.COMPLETED -> sc.completed
        TopicStatus.NEEDS_REVISION -> sc.skipped
    }
}

fun childLevel(l: TopicLevel?): TopicLevel = when (l) {
    null -> TopicLevel.UNIT
    TopicLevel.UNIT -> TopicLevel.CHAPTER
    TopicLevel.CHAPTER -> TopicLevel.TOPIC
    else -> TopicLevel.SUBTOPIC
}

/** Flattens the syllabus tree in display order with depth. */
fun flattenTopics(topics: List<TopicEntity>): List<Pair<TopicEntity, Int>> {
    val kids = topics.groupBy { it.parentId }
    val ids = topics.map { it.id }.toSet()
    val out = mutableListOf<Pair<TopicEntity, Int>>()
    fun walk(t: TopicEntity, depth: Int) {
        out += t to depth
        kids[t.id].orEmpty().sortedWith(compareBy({ it.position }, { it.id })).forEach { walk(it, depth + 1) }
    }
    // Roots, plus orphans whose parent no longer exists.
    topics.filter { it.parentId == null || it.parentId !in ids }.sortedWith(compareBy({ it.position }, { it.id })).forEach { walk(it, 0) }
    return out
}

/** Syllabus tree (units → chapters → topics → subtopics) for the subject page. */
fun LazyListScope.syllabusItems(courseId: Long, topics: List<TopicEntity>, color: Color) {
    item(key = "syllabus-header") {
        var add by remember { mutableStateOf(false) }
        SectionHeader("Syllabus") {
            TextButton(onClick = { add = true }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Unit / topic") }
        }
        if (topics.isEmpty()) Text(
            "Break the subject into units, chapters, topics and subtopics. Progress is the share of the lowest-level items you've completed.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (add) AddTopicDialog(courseId, null, onDismiss = { add = false })
    }
    val kids = topics.groupBy { it.parentId }
    items(flattenTopics(topics), key = { "t${it.first.id}" }) { (t, depth) ->
        TopicRow(t, depth, kids[t.id].orEmpty().isNotEmpty(), StudyAnalytics.progress(courseId, topics, t.id).percent, color)
    }
}

@Composable
private fun TopicRow(t: TopicEntity, depth: Int, hasChildren: Boolean, percent: Int?, color: Color) {
    var open by remember { mutableStateOf(false) }
    val sc = topicStatusColor(t.status)
    Card(
        Modifier.fillMaxWidth().padding(start = (depth * 16).dp).clickable { open = true },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when {
                    hasChildren -> Icons.Filled.FolderOpen
                    t.status == TopicStatus.COMPLETED -> Icons.Filled.CheckCircle
                    t.status == TopicStatus.NEEDS_REVISION -> Icons.Filled.Replay
                    t.status == TopicStatus.IN_PROGRESS -> Icons.Filled.Pending
                    else -> Icons.Filled.RadioButtonUnchecked
                },
                null, tint = if (hasChildren) color else sc, modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = if (depth == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    t.level.label + (if (t.notes.isNotBlank()) " · has notes" else ""),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (hasChildren) Text("${percent ?: 0}%", style = MaterialTheme.typography.labelLarge, color = color)
            else StatusChip(t.status.label, sc)
        }
    }
    if (open) TopicDialog(t, hasChildren, onDismiss = { open = false })
}

@Composable
fun AddTopicDialog(courseId: Long, parent: TopicEntity?, onDismiss: () -> Unit) {
    val c = (androidx.compose.ui.platform.LocalContext.current.applicationContext as LifeTrackApp).container
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var level by remember { mutableStateOf(childLevel(parent?.level)) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (parent == null) "Add to syllabus" else "Add under ${parent.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipRow(TopicLevel.entries.map { it to it.label }, level) { level = it }
                OutlinedTextField(title, { title = it.take(120) }, label = { Text("${level.label} title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try { c.study.addTopic(courseId, title, level, parent?.id); onDismiss() } catch (e: IllegalArgumentException) { error = e.message }
                }
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun TopicDialog(t: TopicEntity, hasChildren: Boolean, onDismiss: () -> Unit) {
    val c = (androidx.compose.ui.platform.LocalContext.current.applicationContext as LifeTrackApp).container
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(t.title) }
    var notes by remember { mutableStateOf(t.notes) }
    var status by remember { mutableStateOf(t.status) }
    var addChild by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.level.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(120) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (!hasChildren) {
                    Text("Status", style = MaterialTheme.typography.labelLarge)
                    ChipRow(TopicStatus.entries.map { it to it.label }, status) { status = it }
                } else Text("Progress comes from the items inside it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(notes, { notes = it.take(2000) }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Row {
                    IconButton(onClick = { scope.launch { c.study.moveTopic(t.id, -1) } }) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") }
                    IconButton(onClick = { scope.launch { c.study.moveTopic(t.id, 1) } }) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") }
                    if (t.level != TopicLevel.SUBTOPIC) TextButton(onClick = { addChild = true }) { Text("Add inside") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        if (title.trim() != t.title) c.study.renameTopic(t.id, title)
                        if (notes != t.notes) c.study.setTopicNotes(t.id, notes)
                        if (status != t.status) c.study.setTopicStatus(t.id, status)
                        onDismiss()
                    } catch (e: IllegalArgumentException) { error = e.message }
                }
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { if (confirmDelete) { scope.launch { c.study.deleteTopic(t.id) }; onDismiss() } else confirmDelete = true }) {
                    Text(if (confirmDelete) "Tap again" + if (hasChildren) " (deletes all inside)" else "" else "Delete", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
    if (addChild) AddTopicDialog(t.courseId, t, onDismiss = { addChild = false })
}
