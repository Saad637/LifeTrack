package com.lifetrack.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.CourseEntity
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.ui.theme.LifeTrackTheme
import kotlinx.coroutines.launch

/**
 * Settings for one widget: theme, accent colour, background, layout and (for some widgets) which habits or subject.
 * Opens when a widget is added (optional on Android 12+) and when it is long-pressed → reconfigure.
 */
class WidgetConfigActivity : ComponentActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Backing out without saving keeps the widget with default settings (we never leave an empty widget behind).
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val kind = WidgetKind.of(AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider?.className) ?: WidgetKind.DASHBOARD
        val c = (application as LifeTrackApp).container
        val initial = WidgetPrefs.load(this, widgetId)
        setContent {
            val s by c.settings.settings.collectAsState(initial = null)
            val habits by c.habits.habits.collectAsState(initial = emptyList())
            val courses by c.study.courses.collectAsState(initial = emptyList())
            LifeTrackTheme(themeMode = s?.themeMode ?: com.lifetrack.app.data.prefs.ThemeMode.SYSTEM) {
                ConfigScreen(kind, initial, habits.filter { it.state != HabitState.ARCHIVED }, courses.filter { !it.archived }, onSave = { save(it) }, onCancel = { finish() })
            }
        }
    }

    private fun save(cfg: WidgetConfig) {
        WidgetPrefs.save(this, widgetId, cfg)
        lifecycleScope.launch {
            runCatching { WidgetUpdater.updateAll(this@WidgetConfigActivity) }
            finish()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConfigScreen(kind: WidgetKind, initial: WidgetConfig, habits: List<HabitEntity>, courses: List<CourseEntity>, onSave: (WidgetConfig) -> Unit, onCancel: () -> Unit) {
    var cfg by remember { mutableStateOf(initial) }
    Scaffold(
        topBar = { TopAppBar(title = { Text("${kind.title} widget") }) },
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(onClick = { onSave(cfg) }, modifier = Modifier.weight(1f)) { Text("Save widget") }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("These settings apply to this widget only. You can change them later: long-press the widget → Reconfigure (or remove and re-add it on older phones).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Section("Theme") {
                Choices(WidgetTheme.entries, cfg.theme, { it.label }) { cfg = cfg.copy(theme = it) }
            }
            Section("Accent colour") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    widgetAccents.forEach { (name, color) ->
                        val sel = cfg.accent == color
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(Color(color))
                                .then(if (sel) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .clickable { cfg = cfg.copy(accent = color) }
                                .semantics { contentDescription = "$name accent"; selected = sel }
                        )
                    }
                }
            }
            Section("Background") { Choices(WidgetBackground.entries, cfg.background, { it.label }) { cfg = cfg.copy(background = it) } }
            Section("Layout") {
                Choices(WidgetLayout.entries, cfg.layout, { it.label }) { cfg = cfg.copy(layout = it) }
                Text("Compact hides the second line under each item and shows fewer rows.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Section("Show") {
                if (kind == WidgetKind.HABITS || kind == WidgetKind.STUDY || kind == WidgetKind.DASHBOARD)
                    Toggle("Streaks", cfg.showStreak) { cfg = cfg.copy(showStreak = it) }
                if (kind == WidgetKind.DASHBOARD) Toggle("Daily study goal bar (large size)", cfg.showStudy) { cfg = cfg.copy(showStudy = it) }
            }
            if (kind == WidgetKind.HABITS) Section("Habits on this widget") {
                Text(if (cfg.habitIds.isEmpty()) "All of today's habits" else "${cfg.habitIds.size} chosen", style = MaterialTheme.typography.bodySmall)
                if (habits.isEmpty()) Text("You have no habits yet.", style = MaterialTheme.typography.bodySmall)
                habits.forEach { h ->
                    Row(Modifier.fillMaxWidth().clickable {
                        cfg = cfg.copy(habitIds = if (h.id in cfg.habitIds) cfg.habitIds - h.id else cfg.habitIds + h.id)
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = h.id in cfg.habitIds, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp)); Text(h.name)
                    }
                }
                if (cfg.habitIds.isNotEmpty()) TextButton(onClick = { cfg = cfg.copy(habitIds = emptySet()) }) { Text("Show all habits") }
            }
            if (kind == WidgetKind.STUDY) Section("Start button studies") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = cfg.courseId == null, onClick = { cfg = cfg.copy(courseId = null) }, label = { Text("General study") })
                    courses.forEach { co -> FilterChip(selected = cfg.courseId == co.id, onClick = { cfg = cfg.copy(courseId = co.id) }, label = { Text(co.code.ifBlank { co.name }) }) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            SegmentedButton(selected = o == selected, onClick = { onPick(o) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label(o)) }
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); Switch(checked = checked, onCheckedChange = onChange)
    }
}
