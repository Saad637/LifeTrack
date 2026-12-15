package com.lifetrack.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lifetrack.app.MainActivity
import com.lifetrack.app.R

/** Notification channels, ids and builders. Ids are stable per item so a re-fire replaces instead of duplicating. */
/** Everything needed to show (and re-show) one ringing alarm. */
data class AlarmSpec(val nid: Int, val kind: String, val itemId: Long, val title: String, val detail: String, val epochDay: Long? = null)

class NotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_HABITS = "habit_reminders"
        const val CHANNEL_TASKS = "task_reminders"
        const val CHANNEL_DAILY = "daily_reports"
        const val CHANNEL_ALARMS = "alarms"
        /** Silent channel for the ringing alarm notification: the sound comes from [AlarmRingService]. */
        const val CHANNEL_ALARM_RING = "alarm_ring"
        const val CHANNEL_TIMER_ALERTS = "timer_alerts"
        /** Channel from 1.2/1.3 (gym rest timer), deleted on start. */
        private const val OLD_CHANNEL_GYM = "gym_rest"
        const val CHANNEL_TIMERS = "running_timers"

        const val ID_MORNING = 1
        const val ID_MISSED = 2
        const val ID_PENDING = 3
        const val ID_SUMMARY = 4
        const val ID_TEST = 5
        const val ID_REST = 6
        const val ID_STUDY_TIMER = 7
        const val ID_WORKOUT = 8
        const val ID_GYM_DAILY = 9
        const val ID_GYM_MISSED = 10
        const val ID_STUDY_DAILY = 11
        const val ID_POMODORO = 12

        fun habitNotificationId(habitId: Long) = 1_000_000 + (habitId % 1_000_000).toInt()
        fun taskNotificationId(taskId: Long) = 2_000_000 + (taskId % 1_000_000).toInt()
        fun deadlineNotificationId(taskId: Long) = 3_000_000 + (taskId % 1_000_000).toInt()

        const val EXTRA_DESTINATION = "destination"
    }

    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(OLD_CHANNEL_GYM)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_HABITS, "Habit reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Reminders at the time you set for each habit"
                },
                NotificationChannel(CHANNEL_TASKS, "Task reminders & deadlines", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Task reminders and upcoming deadline alerts"
                },
                NotificationChannel(CHANNEL_DAILY, "Daily plan & reports", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Morning plan, missed items, pending reminder and end-of-day summary"
                },
                NotificationChannel(CHANNEL_ALARM_RING, "Alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Reminders set to ring like an alarm. The sound plays on your alarm volume until you respond."
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                },
                NotificationChannel(CHANNEL_ALARMS, "Alarms (backup sound)", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Used only if the alarm sound service can't start"
                    val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 800)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                },
                NotificationChannel(CHANNEL_TIMER_ALERTS, "Study timer alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Tells you when a Pomodoro focus block or break is over"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 300, 200, 300)
                },
                NotificationChannel(CHANNEL_TIMERS, "Running timers", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows a running study timer or workout"
                    setShowBadge(false)
                }
            )
        )
    }

    fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return manager.areNotificationsEnabled()
    }

    private fun openAppIntent(destination: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_DESTINATION, destination)
        }
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionIntent(action: String, id: Long, requestCode: Int, date: Long? = null): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java).apply {
            this.action = action
            putExtra(ActionReceiver.EXTRA_ID, id)
            date?.let { putExtra(ActionReceiver.EXTRA_DATE, it) }
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @Suppress("MissingPermission")
    private fun post(id: Int, builder: NotificationCompat.Builder) {
        if (!canPost()) return
        try {
            manager.notify(id, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call.
        }
    }

    private fun base(channel: String, title: String, text: String, destination: String, requestCode: Int) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent(destination, requestCode))
            .setAutoCancel(true)
            .setColor(ContextCompat.getColor(context, R.color.brand))

    fun showHabitReminder(habitId: Long, name: String, detail: String, epochDay: Long) {
        val nid = habitNotificationId(habitId)
        post(
            nid,
            base(CHANNEL_HABITS, "Habit: $name", detail, "habit/$habitId", nid)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .addAction(R.drawable.ic_notification, "Mark done", actionIntent(ActionReceiver.ACTION_COMPLETE_HABIT, habitId, nid, epochDay))
        )
    }

    fun showTaskReminder(taskId: Long, title: String, detail: String, deadline: Boolean) {
        val nid = if (deadline) deadlineNotificationId(taskId) else taskNotificationId(taskId)
        post(
            nid,
            base(CHANNEL_TASKS, if (deadline) "Due soon: $title" else "Task: $title", detail, "tasks", nid)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .addAction(R.drawable.ic_notification, "Mark done", actionIntent(ActionReceiver.ACTION_COMPLETE_TASK, taskId, nid))
        )
    }

    fun classNotificationId(slotId: Long) = 4_000_000 + (slotId % 1_000_000).toInt()

    /** "Class in 10 minutes" before a timetable class. */
    fun showClassSoon(slotId: Long, title: String, text: String) {
        val nid = classNotificationId(slotId)
        post(nid, base(CHANNEL_TASKS, title, text, "timetable", nid).setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_EVENT).setTimeoutAfter(90 * 60_000L))
    }

    /** After a class ends: "Did you attend?" with Present / Absent buttons. */
    fun showAttendancePrompt(slotId: Long, courseId: Long, epochDay: Long, startMinutes: Int, title: String) {
        val nid = classNotificationId(slotId)
        fun act(status: String, offset: Int) = PendingIntent.getBroadcast(
            context, nid + offset,
            Intent(context, ActionReceiver::class.java).apply {
                action = ActionReceiver.ACTION_ATTENDANCE
                putExtra(ActionReceiver.EXTRA_ID, courseId)
                putExtra(ActionReceiver.EXTRA_DATE, epochDay)
                putExtra(ActionReceiver.EXTRA_START, startMinutes)
                putExtra(ActionReceiver.EXTRA_STATUS, status)
                putExtra(ActionReceiver.EXTRA_NID, nid)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        post(nid, base(CHANNEL_DAILY, "Did you attend $title?", "Tap to record your attendance.", "timetable", nid)
            .addAction(R.drawable.ic_notification, "Present", act("PRESENT", 500_000))
            .addAction(R.drawable.ic_notification, "Absent", act("ABSENT", 600_000))
            .addAction(R.drawable.ic_notification, "Cancelled", act("CANCELLED", 700_000))
            .setTimeoutAfter(12 * 60 * 60_000L))
    }

    fun showDaily(id: Int, title: String, text: String, destination: String) {
        post(id, base(CHANNEL_DAILY, title, text, destination, id))
    }

    fun cancel(id: Int) = manager.cancel(id)

    /** Whether full-screen alarms can be shown (Android 14+ lets the user turn this off). */
    fun canUseFullScreen(): Boolean =
        if (Build.VERSION.SDK_INT >= 34) context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent() else true

    /**
     * Alarm-style reminder. The alarm rings from [AlarmRingService], a foreground service that plays
     * the alarm sound on the alarm volume, vibrates and keeps the phone awake, exactly like the
     * Clock app, so it rings even when the phone is asleep, in Doze or on silent for notifications.
     * It also opens a full-screen alarm over the lock screen. If the service can't be started, it
     * falls back to an insistent notification with the alarm sound. Stops by itself after 10 minutes.
     */
    fun showAlarm(nid: Int, kind: String, itemId: Long, title: String, detail: String, epochDay: Long? = null) {
        val spec = AlarmSpec(nid, kind, itemId, title, detail, epochDay)
        if (AlarmRingService.start(context, spec)) return
        // Fallback: insistent notification on the sounding alarm channel.
        if (!canPost()) return
        try {
            val n = alarmNotification(spec, CHANNEL_ALARMS)
            n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
            @Suppress("MissingPermission")
            manager.notify(nid, n)
        } catch (_: SecurityException) {
        }
    }

    /** The alarm notification: full-screen alarm screen plus Done / Snooze / Dismiss buttons. */
    fun alarmNotification(spec: AlarmSpec, channel: String = CHANNEL_ALARM_RING): android.app.Notification {
        val (nid, kind, itemId, title, detail, epochDay) = spec
        val full = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra(AlarmActivity.EXTRA_KIND, kind)
            putExtra(AlarmActivity.EXTRA_ID, itemId)
            putExtra(AlarmActivity.EXTRA_NID, nid)
            putExtra(AlarmActivity.EXTRA_TITLE, title)
            putExtra(AlarmActivity.EXTRA_TEXT, detail)
            epochDay?.let { putExtra(AlarmActivity.EXTRA_DATE, it) }
        }
        val fullPi = PendingIntent.getActivity(context, nid, full, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun act(action: String, offset: Int) = PendingIntent.getBroadcast(
            context, nid + offset,
            Intent(context, ActionReceiver::class.java).apply {
                this.action = action
                putExtra(ActionReceiver.EXTRA_ID, itemId)
                putExtra(ActionReceiver.EXTRA_KIND, kind)
                putExtra(ActionReceiver.EXTRA_NID, nid)
                epochDay?.let { putExtra(ActionReceiver.EXTRA_DATE, it) }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setTimeoutAfter(AlarmRingService.MAX_RING_MS)
            .setContentIntent(fullPi)
            .setFullScreenIntent(fullPi, true)
        if (kind != AlarmActivity.KIND_TEST) b.addAction(R.drawable.ic_notification, "Done", act(ActionReceiver.ACTION_ALARM_DONE, 100_000))
        b.addAction(R.drawable.ic_notification, "Snooze", act(ActionReceiver.ACTION_ALARM_SNOOZE, 200_000))
        b.addAction(R.drawable.ic_notification, "Dismiss", act(ActionReceiver.ACTION_ALARM_DISMISS, 300_000))
        return b.build()
    }

    /** Shown when an alarm rang for 10 minutes without an answer. */
    fun showUnansweredAlarm(spec: AlarmSpec) {
        post(spec.nid, base(if (spec.kind == AlarmActivity.KIND_HABIT) CHANNEL_HABITS else CHANNEL_TASKS, "Missed alarm: ${spec.title}", spec.detail, if (spec.kind == AlarmActivity.KIND_HABIT) "habit/${spec.itemId}" else "tasks", spec.nid)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_REMINDER).setOnlyAlertOnce(true))
    }

    fun showTest(alarm: Boolean) {
        if (alarm) showAlarm(ID_TEST, AlarmActivity.KIND_TEST, 0, "Test alarm ⏰", "Alarms work, even with LifeTrack closed. Tap Dismiss to stop.")
        else post(ID_TEST, base(CHANNEL_TASKS, "Test reminder ✅", "Reminders work, even with LifeTrack closed.", "settings", ID_TEST).setPriority(NotificationCompat.PRIORITY_HIGH))
    }

    /** Ongoing notification with a live chronometer for a running study timer or workout. */
    fun showRunning(id: Int, title: String, text: String, startedAt: Long, destination: String, chronometer: Boolean = true) {
        post(
            id,
            base(CHANNEL_TIMERS, title, text, destination, id)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setUsesChronometer(chronometer)
                .setWhen(startedAt)
                .setShowWhen(chronometer)
                .setPriority(NotificationCompat.PRIORITY_LOW)
        )
    }

    /** Pomodoro phase change (focus over / break over). Uses the timer alert channel so it vibrates. */
    fun showPomodoro(title: String, text: String) {
        post(ID_POMODORO, base(CHANNEL_TIMER_ALERTS, title, text, "study", ID_POMODORO).setPriority(NotificationCompat.PRIORITY_HIGH).setTimeoutAfter(10 * 60_000L))
    }
}
