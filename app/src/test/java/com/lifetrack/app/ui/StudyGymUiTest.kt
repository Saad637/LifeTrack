package com.lifetrack.app.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.MainActivity
import com.lifetrack.app.data.db.TaskKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class StudyGymUiTest {
    @get:Rule(order = 0) val notificationsAllowed = GrantNotificationsRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val c get() = (rule.activity.application as LifeTrackApp).container

    private fun waitFor(text: String) = rule.waitForScrolling(text)
    private fun tab(label: String) {
        rule.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        rule.waitForIdle()
    }
    private fun clickText(t: String) { rule.onNodeWithText(t).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }

    @Test fun addCourseThenAssignmentWithAlarm() {
        waitFor("Welcome to LifeTrack")
        tab("Study")
        waitFor("Add your subjects")
        // Note: the course dialog's text fields can't be driven under Robolectric (text fields inside
        // dialog windows never report idle there), so the course is added through the repository.
        runBlocking { c.study.addCourse(com.lifetrack.app.data.repository.CourseInput("Operating Systems", "CS-301")) }
        waitFor("0 upcoming")

        clickText("Assignment / exam")
        waitFor("New assignment")
        rule.onNode(hasSetTextAction() and hasText("Assignment title")).performTextInput("OS Assignment 3")
        rule.onAllNodesWithText("CS-301").onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Ring like an alarm").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Add assignment").performScrollTo().performClick()
        rule.waitUntil(5_000) { runBlocking { c.database.taskDao().getAll() }.isNotEmpty() }
        val t = runBlocking { c.database.taskDao().getAll() }.single()
        assertEquals(TaskKind.ASSIGNMENT, t.kind)
        assertNotNull(t.courseId)
        assertTrue("academic items default to a reminder the evening before", t.reminderEnabled && t.reminderDaysBefore == 1)
        assertTrue(t.alarm)
        waitFor("Upcoming assignments & exams (1)")
    }

    @Test fun studyTimerStartAndStop() {
        waitFor("Welcome to LifeTrack")
        tab("Study")
        waitFor("Start studying")
        clickText("Start studying")
        rule.waitUntil(5_000) { runBlocking { c.settings.current().studyTimerStartedAt } > 0 }
        waitFor("Stop & save")
        clickText("Discard")
        rule.waitUntil(5_000) { runBlocking { c.settings.current().studyTimerStartedAt } == 0L }
        waitFor("Start studying")
    }

}
