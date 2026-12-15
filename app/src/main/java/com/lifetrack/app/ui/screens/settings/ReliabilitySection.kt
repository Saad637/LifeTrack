package com.lifetrack.app.ui.screens.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lifetrack.app.notifications.ReminderHealth
import com.lifetrack.app.ui.theme.LocalStatusColors

/**
 * "Reminders when the app is closed" checklist: shows each permission/battery setting with a Fix
 * button, plus test buttons that ring 10 seconds later so the user can close the app and check.
 */
@Composable
fun ReliabilitySection(tick: Int, onChanged: () -> Unit, onTest: (alarm: Boolean) -> Unit) {
    val context = LocalContext.current
    val checks = remember(tick) { ReminderHealth.checks(context) }
    // If Android doesn't show the permission prompt any more (denied twice), open the settings page instead.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted || !ReminderHealth.notificationsAllowed(context)) ReminderHealth.openFix(context, ReminderHealth.Kind.NOTIFICATIONS)
        onChanged()
    }
    val status = LocalStatusColors.current
    val allOk = checks.all { it.ok || !it.required }
    Text(
        if (allOk) "Everything is set for reminders and alarms to ring on time, even when LifeTrack is closed."
        else "Fix the items below so reminders ring on time when LifeTrack is closed or the phone is locked.",
        style = MaterialTheme.typography.bodySmall,
        color = if (allOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
    checks.forEach { c ->
        ListItem(
            headlineContent = { Text(c.title) },
            supportingContent = { Text(c.detail) },
            leadingContent = {
                when {
                    !c.required -> Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.tertiary)
                    c.ok -> Icon(Icons.Filled.CheckCircle, null, tint = status.completed)
                    else -> Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
                }
            },
            trailingContent = {
                if (!c.ok || !c.required) TextButton(onClick = {
                    if (c.kind == ReminderHealth.Kind.NOTIFICATIONS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else ReminderHealth.openFix(context, c.kind)
                }) { Text(if (c.required) "Fix" else "Open") }
            }
        )
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { onTest(true) }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Alarm, null); Spacer(Modifier.width(6.dp)); Text("Test alarm")
        }
        OutlinedButton(onClick = { onTest(false) }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.NotificationsActive, null); Spacer(Modifier.width(6.dp)); Text("Test reminder")
        }
    }
    Text(
        "Tests ring 10 seconds after you tap. Close the app or lock the phone to check.",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
    ReminderDiagnostics(tick)
}

/** The next reminders that are set, and what happened to the last ones that fired. */
@Composable
private fun ReminderDiagnostics(tick: Int) {
    val context = LocalContext.current
    val c = (context.applicationContext as com.lifetrack.app.LifeTrackApp).container
    var upcoming by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<List<Pair<String, java.time.LocalDateTime>>>(emptyList()) }
    var events by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.lifetrack.app.notifications.ReminderLog.events(context)) }
    androidx.compose.runtime.LaunchedEffect(tick) {
        upcoming = runCatching { c.reminders.upcoming() }.getOrDefault(emptyList())
        events = com.lifetrack.app.notifications.ReminderLog.events(context)
    }
    val today = c.time.today()
    val fmt = java.time.format.DateTimeFormatter.ofPattern("h:mm a")
    fun whenLabel(dt: java.time.LocalDateTime) = when (dt.toLocalDate()) {
        today -> "Today " + dt.format(fmt)
        today.plusDays(1) -> "Tomorrow " + dt.format(fmt)
        else -> dt.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, h:mm a"))
    }
    Text("Next reminders", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
    if (upcoming.isEmpty()) Text(
        "None set. Turn on a reminder on a habit or task (and the reminder switches below) to get notified.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp)
    )
    upcoming.forEach { (label, at) ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
            Text(whenLabel(at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Text("Recent reminder activity", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
    if (events.isEmpty()) Text(
        "Nothing has fired yet. If a reminder time passes and nothing appears here, your phone stopped LifeTrack in the background: allow Autostart / no battery restrictions above.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp)
    )
    val zone = c.time.zone()
    events.take(12).forEach { e ->
        val fired = java.time.Instant.ofEpochMilli(e.firedAt).atZone(zone).toLocalDateTime()
        val late = if (e.lateMinutes >= 2) " · ${e.lateMinutes} min late" else ""
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)) {
            Text(e.title, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            Text(
                "${whenLabel(fired)}$late · ${e.outcome}",
                style = MaterialTheme.typography.labelSmall,
                color = if (e.outcome.startsWith("Blocked") || e.lateMinutes >= 10) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun <T> remember(key: Any, calc: () -> T): T = androidx.compose.runtime.remember(key) { calc() }
