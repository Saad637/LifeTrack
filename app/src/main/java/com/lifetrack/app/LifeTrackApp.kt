package com.lifetrack.app

import android.app.Application
import com.lifetrack.app.notifications.MaintenanceWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.FlowPreview::class)
class LifeTrackApp : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this, appScope)
        container.notifications.createChannels()
        runCatching { MaintenanceWorker.enqueue(this) }
        appScope.launch {
            runCatching {
                container.maintenance.run()
                container.reminders.rescheduleAll()
            }
            runCatching { container.restoreRunningNotifications() }
            runCatching { com.lifetrack.app.data.sync.DriveSyncWorker.schedule(this@LifeTrackApp, container.settings.current().driveSyncEnabled) }
            container.startupDone.complete(Unit)
        }
        // Keep the home-screen widget in step with every data change and with the date.
        appScope.launch {
            kotlinx.coroutines.flow.combine(
                kotlinx.coroutines.flow.combine(container.today, container.habits.habits, container.habits.allLogs, container.tasks.tasks) { _, _, _, _ -> Unit },
                kotlinx.coroutines.flow.combine(container.habits.counts, container.database.studySessionDao().observeAll(), container.settings.settings, container.study.courses) { _, _, _, _ -> Unit }
            ) { _, _ -> Unit }
                .debounce(300)
                .collect { runCatching { com.lifetrack.app.widget.WidgetUpdater.updateAll(this@LifeTrackApp) } }
        }
        // When the date rolls over while the app is running, close out yesterday immediately.
        appScope.launch {
            container.today.drop(1).collect { day ->
                runCatching {
                    container.maintenance.run(day)
                    container.reminders.rescheduleAll()
                }
            }
        }
    }
}
