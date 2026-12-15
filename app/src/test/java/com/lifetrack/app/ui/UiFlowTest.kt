package com.lifetrack.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.MainActivity
import com.lifetrack.app.data.db.LogStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class UiFlowTest {
    @get:Rule(order = 0) val notificationsAllowed = GrantNotificationsRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val container get() = (rule.activity.application as LifeTrackApp).container

    private fun waitForText(text: String, substring: Boolean = false) =
        rule.waitUntil(5_000) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    private fun tab(label: String) {
        rule.onNode(hasText(label) and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).performClick()
        rule.waitForIdle()
    }

    @Test fun emptyDashboardShowsWelcome() {
        waitForText("Welcome to LifeTrack")
        rule.onNodeWithText("Daily progress").assertIsDisplayed()
        rule.onNodeWithText("Nothing planned yet for today").assertIsDisplayed()
    }

    @Test fun createHabitThenCompleteUpdatesDashboard() {
        waitForText("Welcome to LifeTrack")
        rule.onNodeWithText("New habit").performClick()
        waitForText("New habit")
        rule.onNode(hasSetTextAction() and hasText("Habit name")).performTextInput("Practice DSA")
        rule.onNodeWithText("Create habit").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("New habit", substring = false).fetchSemanticsNodes().size == 1 && rule.onAllNodesWithText("Today's habits").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("0 of 1 done", substring = true).fetchSemanticsNodes().isNotEmpty() }

        rule.onNodeWithContentDescription("Mark Practice DSA complete").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("100%").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Perfect day! Everything is done 🎉").assertIsDisplayed()
        val logs = runBlocking { container.database.habitLogDao().getForHabit(1) }
        assertEquals(LogStatus.COMPLETED, logs.single().status)
    }

    @Test fun validationErrorShownForEmptyHabitName() {
        waitForText("Welcome to LifeTrack")
        rule.onNodeWithText("New habit").performClick()
        waitForText("New habit")
        rule.onNodeWithText("Create habit").performScrollTo().performClick()
        waitForText("Please enter a habit name")
    }

    @Test fun createTaskAppearsInTasksTab() {
        waitForText("Welcome to LifeTrack")
        rule.onNodeWithText("New task").performClick()
        waitForText("New task")
        rule.onNode(hasSetTextAction() and hasText("Task title")).performTextInput("Submit OS assignment")
        rule.waitForIdle()
        rule.onNodeWithText("High").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("High").assertIsSelected()
        rule.onNodeWithText("Add task").performScrollTo().performClick()
        waitForText("Today's tasks")
        rule.waitUntil(5_000) { runBlocking { container.database.taskDao().getAll() }.any { it.title == "Submit OS assignment" && it.priority == com.lifetrack.app.data.db.Priority.HIGH } }
        rule.onNodeWithText("Tasks").performClick()
        waitForText("Today (1)")
        rule.onNodeWithContentDescription("Mark Submit OS assignment complete").performClick()
        waitForText("Completed (1)")
    }

    @Test fun navigateAllTabs() {
        waitForText("Welcome to LifeTrack")
        rule.onNodeWithText("Habits").performClick()
        waitForText("No active habits")
        rule.onNodeWithText("Tasks").performClick()
        waitForText("Nothing due today")
        tab("Study")
        rule.waitForScrolling("Add your subjects")
        tab("Home")
        waitForText("Welcome to LifeTrack")
        rule.onNodeWithContentDescription("Analytics").performClick()
        waitForText("No habit or task data for this period")
        rule.onNodeWithText("Monthly").performClick()
        rule.onNodeWithText("Yearly").performClick()
        waitForText("No habit or task data for this period")
        rule.onNodeWithContentDescription("Back").performClick()
        waitForText("Welcome to LifeTrack")
        rule.onNodeWithContentDescription("Settings").performClick()
        waitForText("Theme")
        rule.onNodeWithText("Missed history").performScrollTo().performClick()
        waitForText("Nothing missed")
        rule.onNodeWithContentDescription("Back").performClick()
        waitForText("Theme")
    }

    @Test fun habitDetailShowsStatisticsAndCanArchive() {
        val id = runBlocking { container.habits.add(com.lifetrack.app.data.repository.HabitInput(name = "Exercise")) }
        runBlocking { container.habits.toggleToday(id) }
        waitForText("Exercise")
        rule.onNodeWithText("Exercise").performClick()
        waitForText("Current streak")
        rule.onNodeWithText("Longest streak").assertIsDisplayed()
        rule.onNodeWithText("Monthly history").performScrollTo()
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Archive").performClick()
        waitForText("Archived")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Habits").performClick()
        waitForText("Archived (1)")
    }
}
