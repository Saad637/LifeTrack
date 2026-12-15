package com.lifetrack.app.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.TaskInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationTest {
    private lateinit var app: LifeTrackApp
    private val c get() = app.container
    private val nm get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val am get() = shadowOf(app.getSystemService(AlarmManager::class.java))

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext<Application>() as LifeTrackApp
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun broadcastAndWait(intent: Intent, check: () -> Boolean) {
        app.sendBroadcast(intent)
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            if (check()) return
            Thread.sleep(25)
        }
    }

    @Test fun channelsCreated() {
        val channels = app.getSystemService(NotificationManager::class.java).notificationChannels.map { it.id }.toSet()
        assertTrue(channels.containsAll(listOf(NotificationHelper.CHANNEL_HABITS, NotificationHelper.CHANNEL_TASKS, NotificationHelper.CHANNEL_DAILY)))
    }

    @Test fun habitWithReminderSchedulesExactlyOneAlarm_andCancelsWhenPaused() = runBlocking {
        c.reminders.rescheduleAll() // daily plan/pending/summary alarms (normally armed at app start)
        Thread.sleep(300)
        val before = am.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == ReminderScheduler.ACTION_HABIT }.size
        val id = c.habits.add(HabitInput(name = "Practice English", reminderEnabled = true, reminderMinutes = 23 * 60 + 59))
        assertEquals(before + 1, am.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == ReminderScheduler.ACTION_HABIT }.size)
        // Editing re-arms the same alarm instead of adding a duplicate.
        c.habits.update(id, HabitInput(name = "Practice English", reminderEnabled = true, reminderMinutes = 23 * 60 + 58))
        c.reminders.rescheduleAll()
        // Every alarm for this habit uses the same PendingIntent identity (action + request code), which
        // Android's AlarmManager treats as one alarm: re-scheduling replaces it instead of adding another.
        val habitAlarms = am.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == ReminderScheduler.ACTION_HABIT }
        assertTrue(habitAlarms.isNotEmpty())
        assertEquals(setOf(ReminderScheduler.habitRequestCode(id)), habitAlarms.map { shadowOf(it.operation).requestCode }.toSet())
        // The latest schedule is for 23:58 today.
        val latest = habitAlarms.maxOf { it.triggerAtTime }
        val expected = c.time.today().atTime(23, 58).atZone(c.time.zone()).toInstant().toEpochMilli()
        assertEquals(expected, latest)

        c.habits.setState(id, HabitState.PAUSED)
        assertTrue(am.scheduledAlarms.none { shadowOf(it.operation).savedIntent.action == ReminderScheduler.ACTION_HABIT })
    }

    @Test fun habitReminderShowsNotificationOnlyIfNotDone() {
        val id = runBlocking { c.habits.add(HabitInput(name = "Read 10 pages")) }
        val intent = Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_HABIT).putExtra(ReminderScheduler.EXTRA_HABIT_ID, id)
        broadcastAndWait(intent) { nm.allNotifications.isNotEmpty() }
        val n = nm.getNotification(NotificationHelper.habitNotificationId(id))
        assertNotNull(n)
        assertEquals("Habit: Read 10 pages", n.extras.getString("android.title"))
        assertEquals(1, n.actions.size)

        // Fire again: the same id is reused, so there is never a duplicate notification.
        broadcastAndWait(intent) { false }
        assertEquals(1, nm.allNotifications.size)

        // Once completed, a reminder is not shown.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking { c.habits.toggleToday(id) }
        broadcastAndWait(intent) { false }
        assertTrue(nm.allNotifications.isEmpty())
    }

    @Test fun markDoneActionCompletesHabit() {
        val id = runBlocking { c.habits.add(HabitInput(name = "Exercise")) }
        val intent = Intent(app, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_COMPLETE_HABIT)
            .putExtra(ActionReceiver.EXTRA_ID, id).putExtra(ActionReceiver.EXTRA_DATE, c.time.today().toEpochDay())
        broadcastAndWait(intent) { runBlocking { c.database.habitLogDao().get(id, c.time.today()) } != null }
        assertNotNull(runBlocking { c.database.habitLogDao().get(id, c.time.today()) })
    }

    @Test fun taskReminderAndMarkDone() {
        val id = runBlocking { c.tasks.add(TaskInput(title = "Submit report", dueDate = c.time.today())) }
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_TASK).putExtra(ReminderScheduler.EXTRA_TASK_ID, id)) { nm.allNotifications.isNotEmpty() }
        assertNotNull(nm.getNotification(NotificationHelper.taskNotificationId(id)))
        broadcastAndWait(Intent(app, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_COMPLETE_TASK).putExtra(ActionReceiver.EXTRA_ID, id)) {
            runBlocking { c.tasks.get(id)!!.completed }
        }
        assertTrue(runBlocking { c.tasks.get(id)!!.completed })
        assertNull(nm.getNotification(NotificationHelper.taskNotificationId(id)))
    }

    @Test fun pendingAndSummaryNotifications() {
        runBlocking { c.habits.add(HabitInput(name = "Exercise")); c.tasks.add(TaskInput(title = "T", dueDate = c.time.today())) }
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_PENDING)) { nm.getNotification(NotificationHelper.ID_PENDING) != null }
        assertEquals("2 items still pending today", nm.getNotification(NotificationHelper.ID_PENDING).extras.getString("android.title"))
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_SUMMARY)) { nm.getNotification(NotificationHelper.ID_SUMMARY) != null }
        assertTrue(nm.getNotification(NotificationHelper.ID_SUMMARY).extras.getString("android.text")!!.startsWith("Completed 0 of 2"))
        // Daily alarms get re-armed after firing.
        assertTrue(am.scheduledAlarms.any { shadowOf(it.operation).savedIntent.action == ReminderScheduler.ACTION_SUMMARY })
    }

    @Test fun disablingNotificationsCancelsAlarms() = runBlocking {
        c.habits.add(HabitInput(name = "X", reminderEnabled = true, reminderMinutes = 23 * 60 + 59))
        c.reminders.rescheduleAll()
        assertTrue(am.scheduledAlarms.isNotEmpty())
        c.settings.update { it.copy(notificationsEnabled = false) }
        c.reminders.rescheduleAll()
        assertTrue(am.scheduledAlarms.isEmpty())
    }

    @Test fun noNotificationWithoutPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val id = runBlocking { c.habits.add(HabitInput(name = "Read")) }
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_HABIT).putExtra(ReminderScheduler.EXTRA_HABIT_ID, id)) { false }
        assertTrue(nm.allNotifications.isEmpty())
    }
}
