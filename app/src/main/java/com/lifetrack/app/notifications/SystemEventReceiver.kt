package com.lifetrack.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lifetrack.app.LifeTrackApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Alarms are cleared on reboot and become wrong after a time or timezone change, so on these events
 * missed-day detection runs for the new current date and every alarm is recreated.
 */
class SystemEventReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val pending: PendingResult? = goAsync()
        val c = (context.applicationContext as LifeTrackApp).container
        scope.launch {
            try {
                c.maintenance.run()
                c.reminders.rescheduleAll()
                runCatching { c.restoreRunningNotifications() }
            } finally {
                pending?.finish()
            }
        }
    }
}
