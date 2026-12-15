package com.lifetrack.app.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.data.db.AttendanceStatus
import com.lifetrack.app.data.repository.CourseInput
import com.lifetrack.app.data.repository.SlotInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowLooper

/** Class reminders, attendance prompts and the reminder activity log. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClassReminderTest {
    private lateinit var app: LifeTrackApp
    private val c get() = app.container
    private val nm get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val am get() = shadowOf(app.getSystemService(AlarmManager::class.java))

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext<Application>() as LifeTrackApp
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        runBlocking { c.startupDone.await() }
        ReminderLog.clear(app)
    }

    private fun waitFor(check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) { ShadowLooper.idleMainLooper(); if (check()) return; Thread.sleep(25) }
    }

    private fun classAlarms(action: String) = am.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == action }

    @Test fun addingAClassSchedulesReminderAndAttendanceAlarmsAndDeletingCancelsThem() = runBlocking<Unit> {
        val os = c.study.addCourse(CourseInput("Operating Systems", "CS-301"))
        val day = c.time.today().dayOfWeek.value
        val slot = c.timetable.addSlot(SlotInput(os, day, 23 * 60, 23 * 60 + 50, room = "B-12"))
        waitFor { classAlarms(ReminderScheduler.ACTION_CLASS).isNotEmpty() && classAlarms(ReminderScheduler.ACTION_CLASS_END).isNotEmpty() }
        val soon = classAlarms(ReminderScheduler.ACTION_CLASS).single()
        assertEquals(ReminderScheduler.classRequestCode(slot), shadowOf(soon.operation).requestCode)
        assertEquals(slot, shadowOf(soon.operation).savedIntent.getLongExtra(ReminderScheduler.EXTRA_SLOT_ID, -1))
        assertTrue(c.reminders.upcoming(20).any { it.first == "Class: Operating Systems" })
        // Turning class reminders off cancels the "class soon" alarm but keeps the attendance prompt.
        c.settings.update { it.copy(classReminders = false) }
        c.reminders.scheduleClasses()
        assertTrue(classAlarms(ReminderScheduler.ACTION_CLASS).isEmpty())
        assertEquals(1, classAlarms(ReminderScheduler.ACTION_CLASS_END).size)
        c.timetable.deleteSlot(slot)
        waitFor { classAlarms(ReminderScheduler.ACTION_CLASS_END).isEmpty() }
        assertTrue(classAlarms(ReminderScheduler.ACTION_CLASS_END).isEmpty())
    }

    @Test fun classReminderNotificationAndAttendancePromptWork() = runBlocking<Unit> {
        val os = c.study.addCourse(CourseInput("Operating Systems", "CS-301"))
        val today = c.time.today()
        val slot = c.timetable.addSlot(SlotInput(os, today.dayOfWeek.value, 0, 30, room = "B-12"))
        val nid = c.notifications.classNotificationId(slot)

        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_CLASS).putExtra(ReminderScheduler.EXTRA_SLOT_ID, slot))
        waitFor { nm.getNotification(nid) != null }
        val soon = nm.getNotification(nid)
        assertNotNull("class reminder is shown", soon)
        assertTrue(soon.extras.getString("android.title")!!.contains("Operating Systems"))
        assertTrue(soon.extras.getCharSequence("android.text")!!.contains("Room B-12"))
        waitFor { ReminderLog.events(app).isNotEmpty() }
        assertEquals("Class: Operating Systems", ReminderLog.events(app).first().title)

        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_CLASS_END)
            .putExtra(ReminderScheduler.EXTRA_SLOT_ID, slot).putExtra(ReminderScheduler.EXTRA_EPOCH_DAY, today.toEpochDay()))
        waitFor { nm.getNotification(nid)?.actions?.size == 3 }
        val prompt = nm.getNotification(nid)
        assertEquals(listOf("Present", "Absent", "Cancelled"), prompt.actions.map { it.title.toString() })

        // Tapping "Present" records attendance and clears the notification.
        val present = shadowOf(prompt.actions[0].actionIntent).savedIntent
        app.sendBroadcast(present)
        waitFor { runBlocking { c.database.timetableDao().getAttendance(os, today, 0) } != null && nm.getNotification(nid) == null }
        assertEquals(AttendanceStatus.PRESENT, c.database.timetableDao().getAttendance(os, today, 0)?.status)
        assertEquals(null, nm.getNotification(nid))
    }

    @Test fun blockedNotificationsAreLoggedNotSilentlyLost() = runBlocking<Unit> {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        nm.setNotificationsEnabled(false)
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_TEST))
        waitFor { ReminderLog.events(app).isNotEmpty() }
        val e = ReminderLog.events(app).first()
        assertTrue(e.outcome, e.outcome.startsWith("Blocked"))
    }
}
