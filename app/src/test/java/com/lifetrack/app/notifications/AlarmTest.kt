package com.lifetrack.app.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TaskKind
import com.lifetrack.app.data.repository.CourseInput
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.TaskInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowLooper
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmTest {
    private lateinit var app: LifeTrackApp
    private val c get() = app.container
    private val nm get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val alarmManager get() = app.getSystemService(AlarmManager::class.java)
    private val am get() = shadowOf(alarmManager)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext<Application>() as LifeTrackApp
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private val shadowApp get() = shadowOf(app)

    /** The ring-service start that the last alarm broadcast requested, or null. */
    private fun ringStart(): Intent? {
        var found: Intent? = null
        while (true) {
            val i = shadowApp.nextStartedService ?: break
            if (i.component?.className == AlarmRingService::class.java.name) found = i
        }
        return found
    }

    /** Runs the alarm ring service for [start] and returns it with the notification it put in the foreground. */
    private fun runRing(start: Intent): Pair<org.robolectric.android.controller.ServiceController<AlarmRingService>, Notification> {
        val ctrl = org.robolectric.Robolectric.buildService(AlarmRingService::class.java, start).create().startCommand(0, 1)
        return ctrl to shadowOf(ctrl.get()).lastForegroundNotification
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

    private fun millis(dt: LocalDateTime) = dt.atZone(c.time.zone()).toInstant().toEpochMilli()

    @Test fun manifestDeclaresAlarmPermissionsAndAlarmScreen() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES)
        val perms = info.requestedPermissions!!.toSet()
        assertTrue(perms.containsAll(listOf("android.permission.USE_EXACT_ALARM", "android.permission.USE_FULL_SCREEN_INTENT",
            "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK")))
        assertTrue(info.activities!!.any { it.name == AlarmActivity::class.java.name })
        val ch = app.getSystemService(NotificationManager::class.java).getNotificationChannel(NotificationHelper.CHANNEL_ALARMS)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, ch.importance)
        assertEquals(android.media.AudioAttributes.USAGE_ALARM, ch.audioAttributes.usage)
    }

    @Test fun alarmStyleHabitIsScheduledAsAlarmClock() = runBlocking {
        val id = c.habits.add(HabitInput(name = "Wake up for Fajr", reminderEnabled = true, reminderMinutes = 23 * 60 + 59, alarm = true))
        val clock = alarmManager.nextAlarmClock
        assertNotNull("alarm-style reminders use setAlarmClock (fires in Doze and with the app closed)", clock)
        assertEquals(millis(c.time.today().atTime(23, 59)), clock!!.triggerTime)
        // A normal reminder is an exact alarm, not an alarm clock.
        c.habits.update(id, HabitInput(name = "Wake up for Fajr", reminderEnabled = true, reminderMinutes = 23 * 60 + 59, alarm = false))
        val habitAlarms = am.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == ReminderScheduler.ACTION_HABIT }
        assertEquals(1, habitAlarms.size)
        assertNull(habitAlarms.single().alarmClockInfo)
    }

    @Test fun alarmRingsFullScreenUntilHandled_snoozeThenDone() {
        val id = runBlocking { c.habits.add(HabitInput(name = "Take medicine", reminderEnabled = true, reminderMinutes = 23 * 60 + 59, alarm = true)) }
        val nid = NotificationHelper.habitNotificationId(id)
        var start: Intent? = null
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_HABIT).putExtra(ReminderScheduler.EXTRA_HABIT_ID, id)) { ringStart()?.also { start = it } != null }
        assertNotNull("the alarm rings from the alarm service (alarm volume, keeps the phone awake)", start)
        val (ring, n) = runRing(start!!)
        assertEquals(NotificationHelper.CHANNEL_ALARM_RING, n.channelId)
        assertNotNull("opens the full-screen alarm", n.fullScreenIntent)
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertEquals(listOf("Done", "Snooze", "Dismiss"), n.actions.map { it.title.toString() })
        assertEquals(nid, AlarmRingService.ringingNid)
        val lock = org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock()
        assertTrue("keeps the phone awake while ringing", lock != null && lock.isHeld)
        // The ringing alarm channel itself is silent: the sound comes from the service on the alarm stream.
        assertNull(app.getSystemService(NotificationManager::class.java).getNotificationChannel(NotificationHelper.CHANNEL_ALARM_RING).sound)

        // Snooze: ringing stops, a new alarm clock is set ~10 minutes later.
        val before = System.currentTimeMillis()
        broadcastAndWait(Intent(app, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_ALARM_SNOOZE)
            .putExtra(ActionReceiver.EXTRA_ID, id).putExtra(ActionReceiver.EXTRA_KIND, AlarmActivity.KIND_HABIT).putExtra(ActionReceiver.EXTRA_NID, nid)) {
            am.scheduledAlarms.any { shadowOf(it.operation).requestCode == ReminderScheduler.habitSnoozeCode(id) }
        }
        val stop = shadowApp.nextStartedService
        assertEquals("snooze stops the ringing", "com.lifetrack.app.ALARM_STOP", stop?.action)
        ring.get().onStartCommand(stop, 0, 2)
        assertFalse("wake lock released", lock!!.isHeld)
        assertNull(AlarmRingService.ringingNid)
        val snooze = am.scheduledAlarms.single { shadowOf(it.operation).requestCode == ReminderScheduler.habitSnoozeCode(id) }
        assertNotNull(snooze.alarmClockInfo)
        assertTrue(snooze.triggerAtTime - before in (9 * 60_000L)..(11 * 60_000L))

        // Snoozed alarm fires again as an alarm; Done marks the habit complete and clears the snooze.
        start = null
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_HABIT)
            .putExtra(ReminderScheduler.EXTRA_HABIT_ID, id).putExtra(ReminderScheduler.EXTRA_SNOOZED, 1L)) { ringStart()?.also { start = it } != null }
        assertNotNull(start)
        broadcastAndWait(Intent(app, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_ALARM_DONE)
            .putExtra(ActionReceiver.EXTRA_ID, id).putExtra(ActionReceiver.EXTRA_KIND, AlarmActivity.KIND_HABIT).putExtra(ActionReceiver.EXTRA_NID, nid)) {
            runBlocking { c.database.habitLogDao().get(id, c.time.today()) } != null
        }
        assertEquals(LogStatus.COMPLETED, runBlocking { c.database.habitLogDao().get(id, c.time.today()) }!!.status)
        assertNull(nm.getNotification(nid))
        assertTrue(am.scheduledAlarms.none { shadowOf(it.operation).requestCode == ReminderScheduler.habitSnoozeCode(id) })
        // Every alarm is recorded in the reminder activity log.
        assertTrue(ReminderLog.events(app).count { it.title == "Habit: Take medicine" && it.outcome == "Rang as an alarm" } == 2)
    }

    @Test fun alarmFallsBackToSoundingNotificationIfServiceCantStart() {
        // A notification-only fallback exists for phones that refuse the service.
        val n = c.notifications.alarmNotification(AlarmSpec(5, AlarmActivity.KIND_TEST, 0, "T", "D"), NotificationHelper.CHANNEL_ALARMS)
        assertEquals(NotificationHelper.CHANNEL_ALARMS, n.channelId)
        val ch = app.getSystemService(NotificationManager::class.java).getNotificationChannel(NotificationHelper.CHANNEL_ALARMS)
        assertEquals(android.media.AudioAttributes.USAGE_ALARM, ch.audioAttributes.usage)
    }

    @Test fun academicTaskAlarmNamesTypeAndCourse() {
        val id = runBlocking {
            val os = c.study.addCourse(CourseInput("Operating Systems", "CS-301"))
            c.tasks.add(TaskInput("Assignment 3", dueDate = c.time.today().plusDays(1), kind = TaskKind.ASSIGNMENT, courseId = os, reminderEnabled = true, reminderMinutes = 23 * 60 + 59, reminderDaysBefore = 1, alarm = true))
        }
        // Reminder is the day before the due date, as an alarm clock.
        assertEquals(millis(c.time.today().atTime(23, 59)), alarmManager.nextAlarmClock!!.triggerTime)
        var start: Intent? = null
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_TASK).putExtra(ReminderScheduler.EXTRA_TASK_ID, id)) { ringStart()?.also { start = it } != null }
        val n = runRing(start!!).second
        assertEquals(NotificationHelper.CHANNEL_ALARM_RING, n.channelId)
        assertEquals("Assignment: Assignment 3", n.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("Operating Systems"))
    }

    @Test fun reminderDaysBeforeTiming() {
        val due = LocalDate.of(2026, 5, 20)
        val t = TaskEntity(id = 1, title = "Exam", dueDate = due, reminderEnabled = true, reminderMinutes = 20 * 60, reminderDaysBefore = 2)
        assertEquals(LocalDateTime.of(2026, 5, 18, 20, 0), ReminderScheduler.taskReminderTime(t, LocalDateTime.of(2026, 5, 10, 9, 0)))
        assertNull("never schedules in the past", ReminderScheduler.taskReminderTime(t, LocalDateTime.of(2026, 5, 18, 21, 0)))
    }

    @Test fun testAlarmButtonRings() {
        c.reminders.scheduleTest(10, alarm = true)
        val a = am.scheduledAlarms.single { shadowOf(it.operation).savedIntent.action == ReminderScheduler.ACTION_TEST }
        assertNotNull(a.alarmClockInfo)
        assertTrue(a.triggerAtTime - System.currentTimeMillis() in 5_000L..15_000L)
        var start: Intent? = null
        broadcastAndWait(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_TEST).putExtra(ReminderScheduler.EXTRA_TEST_ALARM, 1L)) {
            ringStart()?.also { start = it } != null
        }
        val (ring, n) = runRing(start!!)
        assertEquals(NotificationHelper.CHANNEL_ALARM_RING, n.channelId)
        assertEquals(listOf("Snooze", "Dismiss"), n.actions.map { it.title.toString() })
        assertTrue(ReminderLog.events(app).first().let { it.title == "Test alarm" && it.outcome == "Rang as an alarm" })
        ring.destroy()
    }

    @Test fun healthCheckReportsBlockingSettings() {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, false)
        assertTrue(ReminderHealth.hasProblem(app))
        assertFalse(ReminderHealth.checks(app).single { it.kind == ReminderHealth.Kind.BATTERY }.ok)
        assertTrue(ReminderHealth.checks(app).single { it.kind == ReminderHealth.Kind.NOTIFICATIONS }.ok)
        assertTrue(ReminderHealth.checks(app).single { it.kind == ReminderHealth.Kind.EXACT_ALARMS }.ok)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, true)
        assertTrue(ReminderHealth.checks(app).single { it.kind == ReminderHealth.Kind.BATTERY }.ok)
        assertEquals(Intent::class.java, ReminderHealth.fixIntent(app, ReminderHealth.Kind.BATTERY)::class.java)
        assertEquals(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ReminderHealth.fixIntent(app, ReminderHealth.Kind.BATTERY).action)
    }
}
