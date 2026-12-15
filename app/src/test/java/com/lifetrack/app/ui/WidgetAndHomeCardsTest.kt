package com.lifetrack.app.ui

import android.appwidget.AppWidgetManager
import android.view.View
import android.widget.TextView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.MainActivity
import com.lifetrack.app.R
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.widget.TodayWidget
import com.lifetrack.app.widget.TodayWidgetProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class WidgetAndHomeCardsTest {
    @get:Rule(order = 0) val notificationsAllowed = GrantNotificationsRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val c get() = (rule.activity.application as LifeTrackApp).container

    private fun waitText(t: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun completedPendingAndStreakCardsOpenDetails() {
        runBlocking {
            val a = c.habits.add(HabitInput(name = "Exercise"))
            c.habits.add(HabitInput(name = "Read 10 pages"))
            c.habits.toggleToday(a)
            c.tasks.add(TaskInput(title = "Submit report", dueDate = c.time.today()))
        }
        waitText("Daily progress")
        rule.onNodeWithText("Pending").performSemanticsAction(SemanticsActions.OnClick)
        waitText("Still to do today (2)")
        rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Completed").performSemanticsAction(SemanticsActions.OnClick)
        waitText("Completed today (1)")
        rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Best streak").performSemanticsAction(SemanticsActions.OnClick)
        waitText("Current streaks")
    }

    @Test fun widgetShowsTodayProgressAndPendingItems() {
        val app = ApplicationProvider.getApplicationContext<LifeTrackApp>()
        val widgetId = shadowOf(AppWidgetManager.getInstance(app)).createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        // Let the app's start-up work (maintenance, library seeding) finish before changing data.
        rule.waitUntil(10_000) { c.startupDone.isCompleted }
        runBlocking {
            val a = c.habits.add(HabitInput(name = "Exercise"))
            c.habits.add(HabitInput(name = "Practice DSA"))
            c.habits.toggleToday(a)
            c.tasks.add(TaskInput(title = "Submit report", dueDate = c.time.today()))
            TodayWidget.updateAll(app)
        }
        val view = shadowOf(AppWidgetManager.getInstance(app)).getViewFor(widgetId)
        assertEquals("33%", view.findViewById<TextView>(R.id.widget_percent).text.toString())
        assertEquals("1 of 3 done", view.findViewById<TextView>(R.id.widget_summary).text.toString())
        val row1 = view.findViewById<android.view.ViewGroup>(R.id.row1)
        assertEquals(View.VISIBLE, row1.visibility)
        val texts = listOf(R.id.row1, R.id.row2).map { view.findViewById<android.view.ViewGroup>(it).findViewById<TextView>(R.id.row_text).text.toString() }
        assertEquals(listOf("Practice DSA", "Submit report"), texts)
        assertEquals(View.GONE, view.findViewById<View>(R.id.row3).visibility)
        assertTrue(view.findViewById<View>(R.id.widget_empty).visibility == View.GONE)
    }
}
