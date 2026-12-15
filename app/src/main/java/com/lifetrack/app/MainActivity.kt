package com.lifetrack.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lifetrack.app.data.prefs.AppSettings
import com.lifetrack.app.notifications.NotificationHelper
import com.lifetrack.app.ui.navigation.LifeTrackNavHost
import com.lifetrack.app.ui.theme.LifeTrackTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var deepLink by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as LifeTrackApp).container
        if (savedInstanceState == null) deepLink = intent?.getStringExtra(NotificationHelper.EXTRA_DESTINATION)

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val s = settings ?: AppSettings()
            val scope = rememberCoroutineScope()
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                scope.launch { container.reminders.rescheduleAll() }
            }
            // Ask once for notification permission on Android 13+.
            LaunchedEffect(settings?.permissionPromptShown) {
                val st = settings ?: return@LaunchedEffect
                if (!st.permissionPromptShown && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    container.settings.update { it.copy(permissionPromptShown = true) }
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            LifeTrackTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LifeTrackNavHost(deepLink = deepLink, onDeepLinkHandled = { deepLink = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(NotificationHelper.EXTRA_DESTINATION)?.let { deepLink = it }
    }

    override fun onStart() {
        super.onStart()
        // Catch up on missed-day detection whenever the app comes to the foreground.
        val c = (application as LifeTrackApp).container
        lifecycleScope.launch { runCatching { c.maintenance.run() } }
    }

    override fun onStop() {
        super.onStop()
        // Push the latest changes to Google Drive shortly after the user leaves the app.
        val c = (application as LifeTrackApp).container
        lifecycleScope.launch {
            if (c.settings.current().driveSyncEnabled) runCatching { com.lifetrack.app.data.sync.DriveSyncWorker.syncSoon(this@MainActivity) }
        }
    }
}
