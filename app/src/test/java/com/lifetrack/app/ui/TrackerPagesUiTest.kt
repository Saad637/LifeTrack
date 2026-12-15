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
import com.lifetrack.app.data.db.*
import com.lifetrack.app.data.repository.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opens every study page with real data in it, and drives the main actions on them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class TrackerPagesUiTest {
    @get:Rule(order = 0) val notificationsAllowed = GrantNotificationsRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val c get() = (rule.activity.application as LifeTrackApp).container

    private fun waitFor(text: String) = rule.waitForScrolling(text)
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


    @Test fun studyPagesOpenWithRealData() {
        waitFor("Welcome to LifeTrack")
        val examId = runBlocking {
            val course = c.study.addCourse(CourseInput("Data Structures", "CS-201", semester = "Fall 2026"))
            val unit = c.study.addTopic(course, "Trees", TopicLevel.UNIT)
            val bst = c.study.addTopic(course, "Binary search trees", TopicLevel.TOPIC, unit)
            c.study.addTopic(course, "AVL trees", TopicLevel.TOPIC, unit)
            c.study.setTopicStatus(bst, TopicStatus.COMPLETED)
            val today = c.time.today()
            c.tasks.add(TaskInput("Practise BST insert", dueDate = today, kind = TaskKind.STUDY, courseId = course, topicId = bst, estimatedMinutes = 30))
            c.tasks.add(TaskInput("Lab 4 report", dueDate = today.plusDays(3), kind = TaskKind.ASSIGNMENT, courseId = course))
            val exam = c.tasks.add(TaskInput("DS Midterm", dueDate = today.plusDays(6), kind = TaskKind.MIDTERM, courseId = course))
            c.study.setExamTopics(exam, setOf(bst))
            c.study.logSession(course, today, 50, "Trees", topicId = bst)
            c.study.addProblem(ProblemInput("Two Sum", "C++", "Arrays", ProblemDifficulty.EASY, today, 10))
            exam
        }
        tab("Study")
        waitFor("Data Structures")
        scrollTo("Study tasks"); clickText("Study tasks")
        waitFor("Practise BST insert")
        back()

        clickText("Assignments")
        waitFor("Lab 4 report")
        back()

        clickText("Exams")
        waitFor("DS Midterm")
        clickText("DS Midterm")
        waitFor("Binary search trees")
        // Mark the exam topic as revised from the exam page.
        rule.onAllNodesWithText("Binary search trees").onFirst().performClick()
        rule.waitUntil(5_000) { runBlocking { c.database.topicDao().examTopics(examId) }.single().revised }
        back(); back()

        clickText("Programming")
        waitFor("Two Sum")
        back()

        rule.onNodeWithContentDescription("Study analytics").performClick(); rule.waitForIdle()
        waitFor("Study analytics")
        waitFor("Study time")
        back()

        // Subject page shows the syllabus with leaf-only progress (1 of 2 topics = 50%).
        scrollTo("Data Structures"); clickText("Data Structures")
        waitFor("Syllabus")
        waitFor("50%")
        waitFor("AVL trees")
        assertTrue(runBlocking { c.database.topicDao().getAll() }.size == 3)
    }

    @Test fun homeOverviewSwitchesPeriodAndDashboards() {
        waitFor("Welcome to LifeTrack")
        runBlocking { c.study.logSession(null, c.time.today(), 40) }
        scrollTo("Overview")
        waitFor("40m / 4h")
        clickText("Week")
        waitFor("Studied on")
        clickText("Month")
        rule.waitForIdle()
        assertEquals(1, runBlocking { c.database.studySessionDao().getAll() }.size)
    }
}
