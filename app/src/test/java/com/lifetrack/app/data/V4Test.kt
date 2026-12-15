package com.lifetrack.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.AttendanceEntity
import com.lifetrack.app.data.db.AttendanceStatus
import com.lifetrack.app.data.db.ClassSlotEntity
import com.lifetrack.app.data.db.CourseEntity
import com.lifetrack.app.data.db.HabitState
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.repository.CourseInput
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.HabitRepository
import com.lifetrack.app.data.repository.MaintenanceRepository
import com.lifetrack.app.data.repository.ReminderSync
import com.lifetrack.app.data.repository.SlotInput
import com.lifetrack.app.data.repository.StudyRepository
import com.lifetrack.app.data.repository.TimetableRepository
import com.lifetrack.app.domain.AttendanceStats
import com.lifetrack.app.domain.FixedTimeSource
import com.lifetrack.app.domain.StudyPlanner
import com.lifetrack.app.notifications.ReminderScheduler
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** v1.4: countable habits, habit order, timetable, attendance and grades. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V4Test {
    private lateinit var db: AppDatabase
    private lateinit var time: FixedTimeSource
    private lateinit var habits: HabitRepository
    private lateinit var study: StudyRepository
    private lateinit var timetable: TimetableRepository
    private val changes = mutableListOf<Long?>()
    private val monday = LocalDate.of(2026, 3, 2) // a Monday

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        time = FixedTimeSource(monday.atTime(9, 0))
        habits = HabitRepository(db, time, MaintenanceRepository(db, time), ReminderSync.None)
        study = StudyRepository(db, (ctx as com.lifetrack.app.LifeTrackApp).container.settings, time)
        timetable = TimetableRepository(db, time) { changes += it }
    }

    @After fun tearDown() = db.close()

    private inline fun expectError(contains: String, block: () -> Unit) {
        try { block(); fail("Expected an error containing '$contains'") } catch (e: IllegalArgumentException) {
            assertTrue("'${e.message}' should contain '$contains'", e.message!!.contains(contains, ignoreCase = true))
        }
    }

    private fun status(id: Long, date: LocalDate) = runBlocking { db.habitLogDao().get(id, date)?.status }
    private fun count(id: Long, date: LocalDate) = runBlocking { db.habitCountDao().get(id, date)?.count ?: 0 }

    // ------------------------------------------------------------ countable habits

    @Test fun countableHabitCompletesOnlyAtTarget() = runBlocking<Unit> {
        val id = habits.add(HabitInput("Drink water", targetCount = 8, unit = "glasses"))
        val h = habits.get(id)!!
        assertTrue(h.measurable); assertEquals("glasses", h.unit)
        repeat(7) { habits.addCount(id) }
        assertEquals(7, count(id, monday))
        assertNull("7 of 8 is not done yet", status(id, monday))
        habits.addCount(id)
        assertEquals(LogStatus.COMPLETED, status(id, monday))
        habits.addCount(id) // going past the target is allowed and stays completed
        assertEquals(9, count(id, monday)); assertEquals(LogStatus.COMPLETED, status(id, monday))
        habits.addCount(id, -3)
        assertNull("dropping below the target today makes it pending again", status(id, monday))
    }

    @Test fun quickRepeatedTapsAllCount() = runBlocking<Unit> {
        val id = habits.add(HabitInput("Water", targetCount = 8))
        kotlinx.coroutines.coroutineScope { repeat(5) { launch(kotlinx.coroutines.Dispatchers.IO) { habits.addCount(id) } } }
        assertEquals(5, count(id, monday))
    }

    @Test fun countableHabitPastDayBelowTargetBecomesMissed() = runBlocking<Unit> {
        time.dateTime = monday.minusDays(1).atTime(9, 0)
        val id = habits.add(HabitInput("Pages read", targetCount = 20, unit = "pages"))
        time.dateTime = monday.atTime(9, 0)
        val yesterday = monday.minusDays(1)
        habits.setCount(id, yesterday, 20)
        assertEquals(LogStatus.COMPLETED, status(id, yesterday))
        habits.setCount(id, yesterday, 5)
        assertEquals(LogStatus.MISSED, status(id, yesterday))
        expectError("future") { habits.setCount(id, monday.plusDays(1), 3) }
    }

    @Test fun tickingACountableHabitFillsTheTargetAndUntickingClearsIt() = runBlocking<Unit> {
        val id = habits.add(HabitInput("Push-ups", targetCount = 30))
        habits.toggleToday(id)
        assertEquals(LogStatus.COMPLETED, status(id, monday)); assertEquals(30, count(id, monday))
        habits.toggleToday(id)
        assertNull(status(id, monday)); assertEquals(0, count(id, monday))
    }

    @Test fun countableHabitValidation() = runBlocking<Unit> {
        expectError("target") { habits.add(HabitInput("Water", targetCount = 0)) }
        expectError("target") { habits.add(HabitInput("Water", targetCount = 10_001)) }
        expectError("unit") { habits.add(HabitInput("Water", targetCount = 8, unit = "x".repeat(21))) }
        val plain = habits.add(HabitInput("Pray"))
        assertTrue(!habits.get(plain)!!.measurable)
    }

    @Test fun habitsCanBeReordered() = runBlocking<Unit> {
        val a = habits.add(HabitInput("A")); val b = habits.add(HabitInput("B")); val c = habits.add(HabitInput("C"))
        fun order() = runBlocking { db.habitDao().getAll().map { it.name } }
        assertEquals(listOf("A", "B", "C"), order())
        habits.move(c, -1)
        assertEquals(listOf("A", "C", "B"), order())
        habits.move(a, +1)
        assertEquals(listOf("C", "A", "B"), order())
        habits.move(c, -1) // already first: nothing happens
        assertEquals(listOf("C", "A", "B"), order())
        habits.setState(b, HabitState.ARCHIVED)
        val d = habits.add(HabitInput("D"))
        assertEquals("new habits go to the end", "D", order().filter { it != "B" }.last())
        assertTrue(habits.get(d)!!.position > habits.get(a)!!.position)
    }

    // ------------------------------------------------------------ timetable

    @Test fun timetableValidatesAndRejectsOverlaps() = runBlocking<Unit> {
        val os = study.addCourse(CourseInput("Operating Systems", "CS-301"))
        val db2 = study.addCourse(CourseInput("Databases", "CS-302"))
        val id = timetable.addSlot(SlotInput(os, 1, 9 * 60, 10 * 60 + 30, room = " B-12 "))
        assertEquals("B-12", timetable.allSlots().single().room)
        assertEquals(listOf<Long?>(null), changes)
        expectError("overlaps with Operating Systems") { timetable.addSlot(SlotInput(db2, 1, 10 * 60, 11 * 60)) }
        timetable.addSlot(SlotInput(db2, 1, 10 * 60 + 30, 12 * 60)) // back to back is fine
        timetable.addSlot(SlotInput(db2, 2, 9 * 60, 10 * 60))       // other day is fine
        expectError("end after") { timetable.addSlot(SlotInput(os, 3, 10 * 60, 10 * 60)) }
        expectError("6 hours") { timetable.addSlot(SlotInput(os, 3, 8 * 60, 15 * 60)) }
        expectError("subject") { timetable.addSlot(SlotInput(999, 3, 8 * 60, 9 * 60)) }
        expectError("40 characters") { timetable.addSlot(SlotInput(os, 3, 8 * 60, 9 * 60, room = "r".repeat(41))) }
        // Editing a class doesn't clash with itself.
        timetable.updateSlot(id, SlotInput(os, 1, 8 * 60 + 30, 10 * 60 + 30))
        assertEquals(8 * 60 + 30, db.timetableDao().getSlot(id)!!.startMinutes)
        timetable.deleteSlot(id)
        assertEquals(id, changes.last())
        // Deleting a subject deletes its classes and attendance.
        timetable.mark(db2, monday, 10 * 60 + 30, AttendanceStatus.PRESENT)
        db.courseDao().delete(db2)
        assertEquals(0, timetable.allSlots().size)
        assertEquals(0, db.timetableDao().getAttendance().size)
    }

    @Test fun attendanceMarkingAndStats() = runBlocking<Unit> {
        val os = study.addCourse(CourseInput("Operating Systems"))
        timetable.mark(os, monday, 540, AttendanceStatus.PRESENT)
        timetable.mark(os, monday, 540, AttendanceStatus.LATE) // re-marking replaces it
        timetable.mark(os, monday.minusDays(2), 540, AttendanceStatus.ABSENT)
        timetable.mark(os, monday.minusDays(4), 540, AttendanceStatus.CANCELLED)
        timetable.mark(os, monday.minusDays(7), 540, AttendanceStatus.PRESENT)
        expectError("future") { timetable.mark(os, monday.plusDays(1), 540, AttendanceStatus.PRESENT) }
        val records = db.timetableDao().getAttendance()
        assertEquals(4, records.size)
        val st = StudyPlanner.attendance(os, records)
        assertEquals(AttendanceStats(attended = 2, missed = 1, cancelled = 1), st)
        assertEquals(67, st.percent)
        timetable.mark(os, monday.minusDays(2), 540, null)
        assertEquals(100, StudyPlanner.attendance(os, db.timetableDao().getAttendance()).percent)
    }

    @Test fun attendanceAdviceNumbers() {
        assertNull(AttendanceStats(0, 0, 3).percent)
        // 6 of 10 = 60%; reaching 75% needs 6 more in a row (12/16 = 75%).
        assertEquals(6, AttendanceStats(6, 4, 0).neededFor(75))
        assertEquals(0, AttendanceStats(6, 4, 0).canMiss(75))
        // 18 of 20 = 90%; can miss 4 more (18/24 = 75%) but not 5.
        assertEquals(0, AttendanceStats(18, 2, 0).neededFor(75))
        assertEquals(4, AttendanceStats(18, 2, 0).canMiss(75))
        assertEquals(0, AttendanceStats(0, 0, 0).neededFor(75))
    }

    // ------------------------------------------------------------ grades

    @Test fun gpaIsCreditWeightedPerSemesterAndOverall() = runBlocking<Unit> {
        val a = study.addCourse(CourseInput("OS", semester = "Fall 2026", creditHours = 3))
        val b = study.addCourse(CourseInput("DB", semester = "Fall 2026", creditHours = 4))
        val c = study.addCourse(CourseInput("Calculus", semester = "Spring 2026", creditHours = 3))
        study.addCourse(CourseInput("Ungraded", semester = "Fall 2026", creditHours = 3))
        study.setGrade(a, 4.0); study.setGrade(b, 3.0); study.setGrade(c, 2.0)
        expectError("between 0.0 and 4.0") { study.setGrade(a, 4.5) }
        val courses = db.courseDao().getAll()
        // (4*3 + 3*4 + 2*3) / 10 = 3.0
        assertEquals(3.0, StudyPlanner.gpa(courses)!!, 0.001)
        val fall = StudyPlanner.semesters(courses).first { it.semester == "Fall 2026" }
        assertEquals((12 + 12) / 7.0, fall.gpa!!, 0.001)
        assertEquals(2, fall.gradedCourses)
        assertEquals("A", StudyPlanner.gradeLabel(4.0)); assertEquals("B+", StudyPlanner.gradeLabel(3.33)); assertNull(StudyPlanner.gradeLabel(null))
        study.setGrade(a, null)
        assertNull(db.courseDao().get(a)!!.gradePoints)
        assertNull(StudyPlanner.gpa(emptyList()))
    }

    // ------------------------------------------------------------ class reminder times

    @Test fun classReminderTimes() {
        val slot = ClassSlotEntity(id = 3, courseId = 1, dayOfWeek = 1, startMinutes = 10 * 60, endMinutes = 11 * 60 + 30)
        // Monday 9:00: the 10:00 class is reminded at 9:50 today.
        assertEquals(monday.atTime(9, 50), ReminderScheduler.nextClassAlert(slot, 10, monday.atTime(9, 0)))
        // Monday 9:55: today's reminder time has passed, so next Monday.
        assertEquals(monday.plusDays(7).atTime(9, 50), ReminderScheduler.nextClassAlert(slot, 10, monday.atTime(9, 55)))
        assertEquals(monday.atTime(11, 30), ReminderScheduler.nextClassEnd(slot, monday.atTime(9, 55)))
        assertEquals(monday.plusDays(7).atTime(11, 30), ReminderScheduler.nextClassEnd(slot, monday.atTime(12, 0)))
        val nextClass = StudyPlanner.nextClass(monday.atTime(12, 0), listOf(slot))!!
        assertEquals(monday.plusDays(7), nextClass.first)
        assertEquals(listOf(slot), StudyPlanner.classesOn(monday, listOf(slot)))
        assertTrue(StudyPlanner.classesOn(monday.plusDays(1), listOf(slot)).isEmpty())
    }
}
