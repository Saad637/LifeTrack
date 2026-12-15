package com.lifetrack.app.notifications

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.flowOn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.prefs.AppSettings
import com.lifetrack.app.ui.theme.LifeTrackTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Full-screen alarm shown over the lock screen when an alarm-style reminder rings. */
class AlarmActivity : ComponentActivity() {

    companion object {
        const val EXTRA_KIND = "kind"
        const val EXTRA_ID = "id"
        const val EXTRA_NID = "nid"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_DATE = "date"
        const val KIND_HABIT = "habit"
        const val KIND_TASK = "task"
        const val KIND_TEST = "test"

        private var current: WeakReference<Activity>? = null

        /** Closes the alarm screen when the alarm was handled from the notification instead. */
        fun closeIfShowing() {
            current?.get()?.let { a -> a.runOnUiThread { a.finish() } }
            current = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        current = WeakReference(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val c = (application as LifeTrackApp).container
        val kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_TEST
        val id = intent.getLongExtra(EXTRA_ID, 0)
        val nid = intent.getIntExtra(EXTRA_NID, 0)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        val date = if (intent.hasExtra(EXTRA_DATE)) LocalDate.ofEpochDay(intent.getLongExtra(EXTRA_DATE, 0)) else null

        fun act(action: String, openApp: Boolean = false) {
            lifecycleScope.launch {
                ActionReceiver.handle(c, action, id, kind, nid, date)
                if (openApp) {
                    getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this@AlarmActivity, null)
                }
                finish()
            }
        }

        setContent {
            var settings by remember { mutableStateOf(AppSettings()) }
            LaunchedEffect(Unit) { settings = c.settings.current() }
            LifeTrackTheme(themeMode = settings.themeMode, dynamicColor = settings.dynamicColor) {
                AlarmScreen(
                    title = title, text = text, kind = kind, snoozeMinutes = settings.snoozeMinutes,
                    onDone = { act(ActionReceiver.ACTION_ALARM_DONE) },
                    onSnooze = { act(ActionReceiver.ACTION_ALARM_SNOOZE) },
                    onDismiss = { act(ActionReceiver.ACTION_ALARM_DISMISS) }
                )
            }
        }
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }
}

@Composable
fun AlarmScreen(title: String, text: String, kind: String, snoozeMinutes: Int, onDone: () -> Unit, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    val now by remember { kotlinx.coroutines.flow.flow { while (true) { emit(LocalTime.now()); delay(1_000) } }.flowOn(kotlinx.coroutines.Dispatchers.Default) }
        .collectAsState(initial = LocalTime.now())
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Filled.Alarm, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(now.format(DateTimeFormatter.ofPattern("h:mm a")), style = MaterialTheme.typography.displayLarge)
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            if (text.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(40.dp))
            if (kind != AlarmActivity.KIND_TEST) {
                Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(60.dp)) { Text("Mark as done", style = MaterialTheme.typography.titleMedium) }
                Spacer(Modifier.height(12.dp))
            }
            FilledTonalButton(onClick = onSnooze, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Snooze $snoozeMinutes min") }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Dismiss") }
        }
    }
}
