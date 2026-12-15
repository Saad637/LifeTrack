package com.lifetrack.app.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.domain.StudyStats
import com.lifetrack.app.notifications.ReminderHealth
import com.lifetrack.app.util.formatDuration
import com.lifetrack.app.util.relativeLabel
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Warns on the dashboard when a setting would stop reminders from ringing while the app is closed. */
@Composable
fun ReliabilityBanner(onFix: () -> Unit) {
    val context = LocalContext.current
    val c = (context.applicationContext as LifeTrackApp).container
    val settings by c.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val habits by c.habits.habits.collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val problem = remember(tick) { ReminderHealth.hasProblem(context) }
    val blocked = remember(tick) { !ReminderHealth.notificationsAllowed(context) }
    val scope = rememberCoroutineScope()
    val s = settings ?: return
    // Only nag when the user actually relies on reminders.
    val usesReminders = habits.any { it.reminderEnabled } || tasks.any { it.reminderEnabled && !it.completed }
    // Notifications switched off blocks everything, so that warning can't be dismissed.
    if (!blocked && (!problem || !usesReminders || s.reliabilityBannerDismissed)) return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onFix)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(8.dp))
                Text(if (blocked) "Notifications are off for LifeTrack" else "Reminders may not ring when LifeTrack is closed", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            Text(
                if (blocked) "No reminder or alarm can appear until you allow notifications. Tap Fix now and switch them on."
                else "A phone setting is blocking alarms or background reminders. It takes a few taps to fix.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer
            )
            Row {
                TextButton(onClick = onFix) { Text("Fix now") }
                if (!blocked) TextButton(onClick = { scope.launch { c.settings.update { it.copy(reliabilityBannerDismissed = true) } } }) { Text("Not now") }
            }
        }
    }
}

/** Study and progress trackers at a glance; each opens its section. */
@Composable
fun ModuleCards(today: LocalDate, onOpen: (String) -> Unit) {
    val c = (LocalContext.current.applicationContext as LifeTrackApp).container
    val tasks by c.tasks.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by c.study.sessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val trackers by c.trackers.trackers.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by c.settings.settings.collectAsStateWithLifecycle(initialValue = null)

    val nextDeadline = tasks.filter { it.kind.academic && !it.completed }.minByOrNull { it.dueDate }
    val studyToday = StudyStats.minutesBetween(sessions, today, today)
    val studying = (settings?.studyTimerStartedAt ?: 0) > 0

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ModuleCard(
            "Study", Icons.Filled.School, MaterialTheme.colorScheme.primary, Modifier.weight(1f),
            headline = if (studying) "Timer running" else "${formatDuration(studyToday)} today",
            detail = nextDeadline?.let { "${it.kind.label} ${it.dueDate.relativeLabel(today).lowercase()}: ${it.title}" } ?: "No upcoming deadlines",
            onClick = { onOpen("study") }
        )
        ModuleCard(
            "Progress trackers", Icons.Filled.TrendingUp, MaterialTheme.colorScheme.secondary, Modifier.weight(1f),
            headline = if (trackers.isEmpty()) "Track any number" else "${trackers.size} tracker${if (trackers.size == 1) "" else "s"}",
            detail = if (trackers.isEmpty()) "Savings, pages read, CGPA…" else trackers.take(3).joinToString(" · ") { it.name },
            onClick = { onOpen("trackers") }
        )
    }
}

@Composable
private fun ModuleCard(title: String, icon: ImageVector, tint: Color, modifier: Modifier, headline: String, detail: String, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, color = tint)
            }
            Spacer(Modifier.height(6.dp))
            Text(headline, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
