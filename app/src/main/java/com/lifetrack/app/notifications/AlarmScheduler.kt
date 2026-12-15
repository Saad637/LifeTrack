package com.lifetrack.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.lifetrack.app.MainActivity

/**
 * Thin wrapper over AlarmManager. Each alarm is identified by (action, requestCode); setting it again
 * replaces the previous one (FLAG_UPDATE_CURRENT), which prevents duplicate reminders.
 *
 * - Alarm-style reminders use [AlarmManager.setAlarmClock]: the most reliable kind of alarm on Android.
 *   It fires on time in Doze, when the app is closed and when the phone is idle, like the Clock app.
 * - Normal reminders use exact while-idle alarms (allowed through USE_EXACT_ALARM / SCHEDULE_EXACT_ALARM),
 *   falling back to inexact while-idle alarms only if the user revoked the permission.
 */
open class AlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    open fun canScheduleExact(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alarmManager.canScheduleExactAlarms() else true

    private fun intent(action: String, requestCode: Int, extras: Map<String, Long>, triggerAt: Long = 0): Intent =
        Intent(context, ReminderReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderReceiver.EXTRA_REQUEST_CODE, requestCode)
            putExtra(ReminderReceiver.EXTRA_DUE_AT, triggerAt)
            extras.forEach { (k, v) -> putExtra(k, v) }
        }

    open fun set(action: String, requestCode: Int, triggerAtMillis: Long, extras: Map<String, Long> = emptyMap(), alarmClock: Boolean = false) {
        val pi = PendingIntent.getBroadcast(
            context, requestCode, intent(action, requestCode, extras, triggerAtMillis),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            when {
                alarmClock && canScheduleExact() -> {
                    val show = PendingIntent.getActivity(
                        context, requestCode, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, show), pi)
                }
                canScheduleExact() -> alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                else -> alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    open fun cancel(action: String, requestCode: Int) {
        val pi = PendingIntent.getBroadcast(
            context, requestCode, Intent(context, ReminderReceiver::class.java).setAction(action),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }
}
