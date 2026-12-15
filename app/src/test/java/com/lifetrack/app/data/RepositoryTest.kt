package com.lifetrack.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.HabitRepository
import com.lifetrack.app.data.repository.MaintenanceRepository
import com.lifetrack.app.data.repository.ReminderSync
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.data.repository.TaskRepository
import com.lifetrack.app.data.repository.ValidationException
import com.lifetrack.app.domain.Analytics
import com.lifetrack.app.domain.FixedTimeSource
import com.lifetrack.app.domain.HabitStats
import com.lifetrack.app.domain.Period
import com.lifetrack.app.domain.PeriodRange
import com.lifetrack.app.domain.Productivity
import com.lifetrack.app.domain.Schedule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var time: FixedTimeSource
    private lateinit var maintenance: MaintenanceRepository
    private lateinit var habits: HabitRepository
    private lateinit var tasks: TaskRepository

    // 2026-03-02 is a Monday.
    private val monday = LocalDate.of(2026, 3, 2)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        time = FixedTimeSource(monday.atTime(9, 0))
        maintenance = MaintenanceRepository(db, time)
        habits = HabitRepository(db, time, maintenance, ReminderSync.None)
        tasks = TaskRepository(db, time, ReminderSync.None)
    }

    @After fun tearDown() = db.close()

    private fun goTo(date: LocalDate, hour: Int = 9) { time.dateTime = date.atTime(hour, 0) }
    private fun logs(id: Long) = runBlocking { db.habitLogDao().getForHabit(id) }

    @Test fun createEditDeleteHabit() = runBlocking {
        val id = habits.add(HabitInput(name = "  Practice DSA  ", description = "2 problems"))
        val h = habits.get(id)!!
        assertEquals("Practice DSA", h.name)
        assertEquals(monday, h.startDate)

        habits.update(id, HabitInput(name = "Practice DSA daily", description = "3 problems", reminderEnabled = true, reminderMinutes = 480))
        val e = habits.get(id)!!
        assertEquals("Practice DSA daily", e.name)
        assertEquals(480, e.reminderMinutes)

        habits.delete(id)
        assertNull(habits.get(id))
    }

    @Test fun validationRejectsBadInput() = runBlocking {
        for (bad in listOf(
            HabitInput(name = "   "),
            HabitInput(name = "x", frequency = Frequency.WEEKDAYS, daysOfWeekMask = 0),
            HabitInput(name = "x", frequency = Frequency.INTERVAL, intervalDays = 0),
            HabitInput(name = "x", reminderEnabled = true, reminderMinutes = null)
        )) {
            try { habits.add(bad); fail("Expected rejection for $bad") } catch (_: ValidationException) {}
        }
        try { tasks.add(TaskInput(title = "", dueDate = monday)); fail() } catch (_: ValidationException) {}
        try { tasks.add(TaskInput(title = "old", dueDate = monday.minusDays(1))); fail() } catch (_: ValidationException) {}
    }

    @Test fun completeAndUncompleteToday_noDuplicates() = runBlocking {
        val id = habits.add(HabitInput(name = "Read"))
        habits.toggleToday(id)
        habits.toggleToday(id)
        habits.toggleToday(id)
        val l = logs(id)
        assertEquals(1, l.size)
        assertEquals(LogStatus.COMPLETED, l.single().status)
        // Setting the same date again updates the single row, never duplicates it.
        habits.setStatus(id, monday, LogStatus.SKIPPED)
        assertEquals(1, logs(id).size)
        assertEquals(LogStatus.SKIPPED, logs(id).single().status)
    }

    @Test fun futureDatesCannotBeLogged() = runBlocking {
        val id = habits.add(HabitInput(name = "Read"))
        try { habits.setStatus(id, monday.plusDays(1), LogStatus.COMPLETED); fail() } catch (_: ValidationException) {}
    }

    @Test fun missedDetectionMarksOnlyPastScheduledDays() = runBlocking {
        val daily = habits.add(HabitInput(name = "Exercise"))
        val mondayOnly = habits.add(HabitInput(name = "Weekly review", frequency = Frequency.WEEKDAYS, daysOfWeekMask = Schedule.maskOf(listOf(DayOfWeek.MONDAY))))
        habits.toggleToday(daily)

        // Same day: nothing is missed yet (today is still pending, not missed).
        maintenance.run()
        assertTrue(logs(mondayOnly).isEmpty())

        // Tuesday: Monday's weekly habit was not done → missed. Tuesday is not its day → not missed.
        goTo(monday.plusDays(1))
        maintenance.run()
        assertEquals(listOf(monday), logs(mondayOnly).map { it.date })
        assertEquals(LogStatus.MISSED, logs(mondayOnly).single().status)
        // The daily habit was completed Monday, so it isn't missed; Tuesday is today → still pending.
        assertEquals(listOf(LogStatus.COMPLETED), logs(daily).map { it.status })

        // A week later: daily habit missed Tue..Mon (7 days), weekly missed on the 2nd Monday only.
        goTo(monday.plusDays(8))
        maintenance.run()
        assertEquals(7, logs(daily).count { it.status == LogStatus.MISSED })
        assertEquals(listOf(monday, monday.plusDays(7)), logs(mondayOnly).map { it.date })
        // Never marks today or the future as missed.
        assertTrue(logs(daily).none { !it.date.isBefore(monday.plusDays(8)) })
    }

    @Test fun maintenanceIsIdempotent() = runBlocking {
        val id = habits.add(HabitInput(name = "Exercise"))
        goTo(monday.plusDays(5))
        val first = maintenance.run()
        val second = maintenance.run()
        assertEquals(5, first.newHabitMisses)
        assertEquals(0, second.newHabitMisses)
        assertEquals(5, logs(id).size)
    }

    @Test fun userRecordedStatusIsNeverOverwrittenByDetection() = runBlocking {
        val id = habits.add(HabitInput(name = "Exercise"))
        goTo(monday.plusDays(1))
        habits.setStatus(id, monday, LogStatus.SKIPPED)
        maintenance.run()
        assertEquals(LogStatus.SKIPPED, logs(id).single().status)
    }

    @Test fun pausedAndArchivedHabitsAreNotMissed() = runBlocking {
        val id = habits.add(HabitInput(name = "Exercise"))
        goTo(monday.plusDays(2)) // Wed: Mon+Tue missed when pausing
        habits.setState(id, HabitState.PAUSED)
        assertEquals(2, logs(id).size)

        goTo(monday.plusDays(10))
        maintenance.run()
        assertEquals("No misses while paused", 2, logs(id).size)

        habits.setState(id, HabitState.ACTIVE)
        maintenance.run()
        assertEquals("Resuming doesn't back-fill the paused days", 2, logs(id).size)
        goTo(monday.plusDays(12))
        maintenance.run()
        assertEquals("Days after resuming are tracked again", 4, logs(id).size)

        habits.setState(id, HabitState.ARCHIVED)
        goTo(monday.plusDays(30))
        maintenance.run()
        assertEquals(4, logs(id).size)
    }

    @Test fun changingScheduleKeepsHistoryAndAppliesFromToday() = runBlocking {
        val id = habits.add(HabitInput(name = "Gym"))
        goTo(monday.plusDays(3)) // Thursday; Mon-Wed missed under the daily schedule
        habits.update(id, HabitInput(name = "Gym", frequency = Frequency.WEEKDAYS, daysOfWeekMask = Schedule.maskOf(listOf(DayOfWeek.SATURDAY))))
        assertEquals(3, logs(id).size)
        goTo(monday.plusDays(7)) // next Monday; only Saturday was scheduled since the change
        maintenance.run()
        val missed = logs(id).map { it.date }
        assertEquals(listOf(monday, monday.plusDays(1), monday.plusDays(2), monday.plusDays(5)), missed)
    }

    @Test fun deletingHabitOnlyRemovesItsOwnHistory() = runBlocking {
        val a = habits.add(HabitInput(name = "A"))
        val b = habits.add(HabitInput(name = "B"))
        habits.toggleToday(a); habits.toggleToday(b)
        val t = tasks.add(TaskInput(title = "Task", dueDate = monday))
        tasks.setCompleted(t, true)
        habits.delete(a)
        assertTrue(logs(a).isEmpty())
        assertEquals(1, logs(b).size)
        assertNotNull(tasks.get(t))
        assertEquals(1, db.habitDao().getAll().size)
    }

    @Test fun streakCalculatedFromSavedHistory() = runBlocking {
        val id = habits.add(HabitInput(name = "Read"))
        for (i in 0 until 5) {
            goTo(monday.plusDays(i.toLong()))
            maintenance.run()
            if (i != 2) habits.toggleToday(id)
        }
        goTo(monday.plusDays(5)); maintenance.run()
        val s = HabitStats.summary(logs(id))
        assertEquals(2, s.currentStreak)
        assertEquals(2, s.longestStreak)
        assertEquals(1, s.totalMissed)
        assertEquals(80, s.completionRate)
    }

    @Test fun overdueTaskIsMissedAndStaysInHistoryAfterReschedule() = runBlocking {
        val id = tasks.add(TaskInput(title = "Submit assignment", priority = Priority.HIGH, dueDate = monday))
        val future = tasks.add(TaskInput(title = "Future", dueDate = monday.plusDays(10)))
        goTo(monday.plusDays(1))
        maintenance.run()
        val misses = db.taskMissDao().getRange(monday, monday.plusDays(30))
        assertEquals(listOf(id to monday), misses.map { it.taskId to it.date })

        tasks.reschedule(id, monday.plusDays(1))
        maintenance.run()
        assertEquals(1, db.taskMissDao().getRange(monday, monday.plusDays(30)).size)
        assertEquals(monday.plusDays(1), tasks.get(id)!!.dueDate)
        tasks.setCompleted(id, true)
        assertEquals(monday.plusDays(1), tasks.get(id)!!.completedDate)
        // Future task never counted as missed.
        assertTrue(db.taskMissDao().getRange(monday, monday.plusDays(30)).none { it.taskId == future })
        try { tasks.reschedule(future, monday); fail() } catch (_: ValidationException) {}
    }

    @Test fun completeAndDeleteMultipleTasks() = runBlocking {
        val ids = (1..4).map { tasks.add(TaskInput(title = "T$it", dueDate = monday.plusDays((it % 2).toLong()))) }
        tasks.setCompleted(ids[0], true)
        tasks.setCompleted(ids[1], true)
        tasks.setCompleted(ids[1], false)
        tasks.delete(ids[2])
        val all = tasks.tasks.first()
        assertEquals(3, all.size)
        assertEquals(1, all.count { it.completed })
        assertNull(all.firstOrNull { it.id == ids[1] }?.completedDate)
    }

    @Test fun clockMovedBackwardsRemovesFutureMisses() = runBlocking {
        val id = habits.add(HabitInput(name = "Exercise"))
        goTo(monday.plusDays(5))
        maintenance.run()
        assertEquals(5, logs(id).size)
        // User fixes a wrong clock: now it's Wednesday again.
        goTo(monday.plusDays(2))
        maintenance.run()
        assertEquals(listOf(monday, monday.plusDays(1)), logs(id).map { it.date })
        assertEquals(monday.plusDays(1), habits.get(id)!!.evaluatedThrough)
    }

    @Test fun dailyStatsSnapshotStored() = runBlocking {
        val id = habits.add(HabitInput(name = "Read"))
        habits.toggleToday(id)
        goTo(monday.plusDays(2))
        maintenance.run()
        val mon = db.dailyStatDao().get(monday)!!
        assertEquals(1, mon.habitsCompleted); assertEquals(100, mon.score)
        val tue = db.dailyStatDao().get(monday.plusDays(1))!!
        assertEquals(1, tue.habitsMissed); assertEquals(0, tue.score)
    }

    @Test fun analyticsFromDatabaseRecords() = runBlocking {
        val a = habits.add(HabitInput(name = "A"))
        val b = habits.add(HabitInput(name = "B", frequency = Frequency.WEEKDAYS, daysOfWeekMask = 0b0011111))
        // Simulate a week: A done every day except Wed; B done Mon-Thu, missed Fri.
        for (i in 0 until 7) {
            goTo(monday.plusDays(i.toLong()))
            maintenance.run()
            if (i != 2) habits.toggleToday(a)
            if (i in 0..3) habits.toggleToday(b)
        }
        goTo(monday.plusDays(7)); maintenance.run()
        val today = time.today()
        val range = PeriodRange.of(Period.WEEK, monday)
        val r = Analytics.compute(range, today, db.habitDao().getAll(), db.habitLogDao().getRange(range.previous().start, range.end), db.taskDao().getAll(), emptyList())
        assertEquals(10, r.habitsCompleted)
        assertEquals(2, r.habitsMissed)
        assertEquals(83, r.overallRate)
        val byName = r.habitConsistency.associateBy { it.name }
        assertEquals(86, byName["A"]!!.rate)
        assertEquals(80, byName["B"]!!.rate)
        // Saturday: B not scheduled → only A counts.
        val sat = r.days.first { it.date == monday.plusDays(5) }
        assertEquals(1, sat.total)
    }

    @Test fun multipleHabitsSameDayDashboardNumbers() = runBlocking {
        val ids = (1..4).map { habits.add(HabitInput(name = "H$it")) }
        habits.toggleToday(ids[0]); habits.toggleToday(ids[1])
        habits.setStatus(ids[2], monday, LogStatus.SKIPPED)
        tasks.add(TaskInput(title = "T", dueDate = monday))
        val today = Productivity.daily(monday, monday, monday, db.habitDao().getAll(), db.habitLogDao().getRange(monday, monday), db.taskDao().getAll(), emptyList()).single()
        assertEquals(2, today.habitsCompleted)
        assertEquals(1, today.habitsSkipped)
        assertEquals(1, today.habitsPending)
        assertEquals(1, today.tasksPending)
        assertEquals(50, today.score)
    }
}
