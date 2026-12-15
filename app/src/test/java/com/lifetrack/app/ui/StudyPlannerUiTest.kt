package com.lifetrack.app.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.MainActivity
import com.lifetrack.app.data.db.AttendanceStatus
import com.lifetrack.app.data.repository.CourseInput
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.SlotInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v1.4 screens: countable habits on Home, timetable + attendance, grades, reminder diagnostics. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class StudyPlannerUiTest {
    @get:Rule(order = 0) val notificationsAllowed = GrantNotificationsRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val c get() = (rule.activity.application as LifeTrackApp).container

    private fun waitFor(text: String) = try { rule.waitForScrolling(text) } catch (e: Throwable) {
        println("DEBUG waiting for '$text'. Screen: " + rule.dumpTexts()); throw e
    }
    private fun tab(label: String) {
        rule.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        rule.waitForIdle()
    }
    private fun scrollTo(text: String) {
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text, substring = true))
        rule.waitForIdle()
    }
    private fun clickText(t: String) {
        rule.waitForScrolling(t, substring = false)
        val n = rule.onAllNodesWithText(t).onFirst()
        if (SemanticsActions.OnClick in n.fetchSemanticsNode().config) n.performSemanticsAction(SemanticsActions.OnClick) else n.performClick()
        rule.waitForIdle()
    }
    private fun back() { rule.onNodeWithContentDescription("Back").performClick(); rule.waitForIdle() }

    @Test fun plusOneButtonCountsTowardsTheDailyTarget() {
        waitFor("Welcome to LifeTrack")
        val id = runBlocking { c.habits.add(HabitInput("Drink water", targetCount = 3, unit = "glasses")) }
        waitFor("0 / 3 glasses")
        repeat(2) {
            rule.onNodeWithContentDescription("Add 1 to Drink water").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        }
        rule.waitUntil(5_000) { runBlocking { c.database.habitCountDao().get(id, c.time.today()) }?.count == 2 }
        waitFor("2 / 3 glasses")
        assertEquals(null, runBlocking { c.database.habitLogDao().get(id, c.time.today()) })
        rule.onNodeWithContentDescription("Add 1 to Drink water").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(5_000) { runBlocking { c.database.habitLogDao().get(id, c.time.today()) }?.status == com.lifetrack.app.data.db.LogStatus.COMPLETED }
        waitFor("3 / 3 glasses")
    }

    @Test fun timetableAttendanceAndGrades() {
        waitFor("Welcome to LifeTrack")
        val os = runBlocking {
            val os = c.study.addCourse(CourseInput("Operating Systems", "CS-301", semester = "Fall 2026", creditHours = 3))
            // A class that started at midnight today, so attendance can be marked now.
            c.timetable.addSlot(SlotInput(os, c.time.today().dayOfWeek.value, 0, 1, room = "B-12"))
            os
        }
        tab("Study")
        waitFor("Today's classes")
        waitFor("Operating Systems")
        // Mark attendance from the Study dashboard.
        clickText("Present")
        rule.waitUntil(5_000) { runBlocking { c.database.timetableDao().getAttendance(os, c.time.today(), 0) }?.status == AttendanceStatus.PRESENT }

        // Timetable page lists the class.
        scrollTo("Grades & CGPA")
        clickText("Timetable")
        waitFor("Room B-12")
        back()

        // Grades page: give the subject an A, CGPA becomes 4.00.
        scrollTo("Grades & CGPA"); clickText("Grades & CGPA")
        waitFor("CGPA")
        clickText("Add grade")
        clickText("A · 4.0")
        rule.waitUntil(5_000) { runBlocking { c.database.courseDao().get(os) }?.gradePoints == 4.0 }
        waitFor("4.00")
        back()

        // Subject page shows the attendance card: 1 of 1 = 100%.
        tab("Study")
        clickText("CS-301 · Fall 2026 · 3 cr")
        waitFor("Attendance")
        waitFor("Attended 1 of 1")
    }

    @Test fun settingsShowStudyOptionsAndReminderDiagnostics() {
        waitFor("Welcome to LifeTrack")
        rule.onNodeWithContentDescription("Settings").performClick(); rule.waitForIdle()
        waitFor("Next reminders")
        waitFor("Class reminders")
        waitFor("Minimum attendance")
        clickText("Attendance prompts")
        rule.waitUntil(5_000) { runBlocking { c.settings.current() }.attendancePrompts == false }
    }
}
