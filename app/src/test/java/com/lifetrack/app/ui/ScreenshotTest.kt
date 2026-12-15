package com.lifetrack.app.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.lifetrack.app.AppContainer
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.MainActivity
import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.prefs.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * Renders key screens with realistic history and saves PNGs to app/build/screenshots so the
 * layouts can be reviewed in light/dark mode and on phone/tablet sizes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class ScreenshotBase {
    @get:Rule(order = 0) val notificationsAllowed = GrantNotificationsRule()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    abstract val suffix: String
    open val dark = false

    private val c: AppContainer get() = (rule.activity.application as LifeTrackApp).container

    private fun seed() = runBlocking {
        val today = c.time.today()
        val start = today.minusDays(75)
        val names = listOf("Study programming 2h", "Practice DSA", "Read 10 pages", "Exercise", "Practice English")
        val rnd = Random(7)
        val dao = c.database.habitDao()
        names.forEachIndexed { i, n ->
            val h = HabitEntity(
                name = n, description = if (i == 1) "Solve 2 LeetCode problems" else "",
                frequency = if (i == 3) Frequency.WEEKDAYS else Frequency.DAILY,
                daysOfWeekMask = if (i == 3) 0b0010101 else HabitEntity.ALL_DAYS_MASK,
                startDate = start, scheduleAnchor = start, colorIndex = i * 2,
                reminderEnabled = i < 2, reminderMinutes = if (i < 2) 7 * 60 + i * 60 else null,
                evaluatedThrough = today.minusDays(1)
            )
            val id = dao.insert(h)
            val logs = mutableListOf<HabitLogEntity>()
            var d = start
            while (d.isBefore(today)) {
                if (com.lifetrack.app.domain.Schedule.isScheduled(h, d)) {
                    val p = 0.55 + 0.4 * (d.toEpochDay() - start.toEpochDay()) / 75.0 - i * 0.05
                    logs += HabitLogEntity(id, d, when { rnd.nextDouble() < p -> LogStatus.COMPLETED; rnd.nextDouble() < 0.15 -> LogStatus.SKIPPED; else -> LogStatus.MISSED })
                }
                d = d.plusDays(1)
            }
            if (i < 2) logs += HabitLogEntity(id, today, LogStatus.COMPLETED)
            c.database.habitLogDao().insertIgnore(logs)
        }
        val t = c.database.taskDao()
        t.insert(TaskEntity(title = "Submit OS assignment", priority = Priority.HIGH, dueDate = today, dueMinutes = 17 * 60))
        t.insert(TaskEntity(title = "Revise DBMS notes", priority = Priority.MEDIUM, dueDate = today, completed = true, completedDate = today))
        t.insert(TaskEntity(title = "Email project supervisor", priority = Priority.LOW, dueDate = today.minusDays(2)))
        t.insert(TaskEntity(title = "Prepare for AI quiz", priority = Priority.HIGH, dueDate = today.plusDays(3)))
        for (k in 1..40) t.insert(TaskEntity(title = "Old task $k", dueDate = today.minusDays(k.toLong()), completed = true, completedDate = today.minusDays(k.toLong())))
        seedStudy(today)
        c.maintenance.run()
        c.settings.update { it.copy(reliabilityBannerDismissed = true) }
        if (dark) c.settings.update { it.copy(themeMode = ThemeMode.DARK) }
    }

    private suspend fun seedStudy(today: java.time.LocalDate) {
        val os = c.study.addCourse(com.lifetrack.app.data.repository.CourseInput("Operating Systems", "CS-301", "Dr. Ahmed", 3, 0, 300))
        val ai = c.study.addCourse(com.lifetrack.app.data.repository.CourseInput("Artificial Intelligence", "CS-315", "Ms. Fatima", 3, 4, 240))
        val db = c.study.addCourse(com.lifetrack.app.data.repository.CourseInput("Database Systems", "CS-307", "", 4, 8))
        val t = c.database.taskDao()
        t.insert(TaskEntity(title = "OS Assignment 3: Scheduling", kind = com.lifetrack.app.data.db.TaskKind.ASSIGNMENT, courseId = os, dueDate = today.plusDays(1), dueMinutes = 23 * 60 + 59, reminderEnabled = true, reminderMinutes = 20 * 60, reminderDaysBefore = 1, alarm = true))
        t.insert(TaskEntity(title = "AI Quiz 2", kind = com.lifetrack.app.data.db.TaskKind.QUIZ, courseId = ai, dueDate = today.plusDays(3), dueMinutes = 10 * 60))
        t.insert(TaskEntity(title = "DBMS Midterm", kind = com.lifetrack.app.data.db.TaskKind.MIDTERM, courseId = db, dueDate = today.plusDays(9), dueMinutes = 9 * 60))
        t.insert(TaskEntity(title = "OS Quiz 1", kind = com.lifetrack.app.data.db.TaskKind.QUIZ, courseId = os, dueDate = today.minusDays(10), completed = true, completedDate = today.minusDays(10), score = 8.0, maxScore = 10.0))
        t.insert(TaskEntity(title = "AI Assignment 1", kind = com.lifetrack.app.data.db.TaskKind.ASSIGNMENT, courseId = ai, dueDate = today.minusDays(6), completed = true, completedDate = today.minusDays(7), score = 17.0, maxScore = 20.0))
        val zone = c.time.zone()
        for (d in 0 until 40) {
            val date = today.minusDays(d.toLong())
            if (d % 4 == 3) continue
            listOf(os to 50 + (d * 7) % 40, ai to 30 + (d * 11) % 50).forEach { (course, m) ->
                c.database.studySessionDao().insert(com.lifetrack.app.data.db.StudySessionEntity(courseId = course, date = date, startedAt = date.atTime(16, 0).atZone(zone).toInstant().toEpochMilli(), minutes = m))
            }
        }
        seedV3(today, os, ai, db)
        seedV4(today, os, ai, db)
        val w = c.trackers.add(com.lifetrack.app.data.repository.TrackerInput("Body weight", "kg", 72.0, higherIsBetter = false, colorIndex = 2))
        listOf(78.4, 77.9, 77.6, 77.0, 76.8, 76.1, 75.9, 75.2).forEachIndexed { i, v ->
            c.database.trackerDao().insertEntry(com.lifetrack.app.data.db.TrackerEntryEntity(trackerId = w, date = today.minusDays((7 - i) * 5L), value = v))
        }
        val sv = c.trackers.add(com.lifetrack.app.data.repository.TrackerInput("Savings", "Rs", 50000.0, cumulative = true, colorIndex = 6))
        listOf(5000.0, 3000.0, 7500.0, 4000.0, 6000.0).forEachIndexed { i, v ->
            c.database.trackerDao().insertEntry(com.lifetrack.app.data.db.TrackerEntryEntity(trackerId = sv, date = today.minusDays((4 - i) * 7L), value = v))
        }
    }

    /** 1.4: a countable habit, a class timetable with attendance, and grades. */
    private suspend fun seedV4(today: java.time.LocalDate, os: Long, ai: Long, dbms: Long) {
        val water = c.habits.add(com.lifetrack.app.data.repository.HabitInput("Drink water", targetCount = 8, unit = "glasses", colorIndex = 5))
        c.habits.setCount(water, today, 5)
        val cd = c.database.courseDao()
        listOf(os, ai, dbms).forEach { id -> cd.get(id)?.let { cd.update(it.copy(semester = "Fall 2026")) } }
        val past = c.study.addCourse(com.lifetrack.app.data.repository.CourseInput("Calculus II", "MTH-102", "", 3, 6, semester = "Spring 2026"))
        val prog = c.study.addCourse(com.lifetrack.app.data.repository.CourseInput("Object Oriented Programming", "CS-201", "", 4, 10, semester = "Spring 2026"))
        c.study.setGrade(past, 3.33); c.study.setGrade(prog, 4.0); c.study.setArchived(past, true); c.study.setArchived(prog, true)
        c.study.setGrade(os, 3.67)
        val todayDow = today.dayOfWeek.value
        val other = if (todayDow == 7) 1 else todayDow + 1
        val tt = c.timetable
        tt.addSlot(com.lifetrack.app.data.repository.SlotInput(ai, todayDow, 0, 50, "C-04"))
        tt.addSlot(com.lifetrack.app.data.repository.SlotInput(dbms, todayDow, 23 * 60, 23 * 60 + 50, "Lab 2", com.lifetrack.app.data.db.ClassKind.LAB))
        tt.addSlot(com.lifetrack.app.data.repository.SlotInput(os, other, 9 * 60, 10 * 60 + 30, "B-12"))
        tt.addSlot(com.lifetrack.app.data.repository.SlotInput(os, if (other == 7) 1 else other + 1, 11 * 60, 12 * 60 + 30, "B-12"))
        for (w in 1..8) {
            val d = today.minusWeeks(w.toLong())
            tt.mark(os, d.plusDays(1), 540, if (w == 3 || w == 6) com.lifetrack.app.data.db.AttendanceStatus.ABSENT else com.lifetrack.app.data.db.AttendanceStatus.PRESENT)
            tt.mark(ai, d, 0, if (w % 3 == 0) com.lifetrack.app.data.db.AttendanceStatus.ABSENT else if (w == 4) com.lifetrack.app.data.db.AttendanceStatus.CANCELLED else com.lifetrack.app.data.db.AttendanceStatus.PRESENT)
        }
        tt.mark(ai, today, 0, com.lifetrack.app.data.db.AttendanceStatus.PRESENT)
    }

    private suspend fun seedV3(today: java.time.LocalDate, os: Long, ai: Long, dbms: Long) {
        val st = c.study
        val u1 = st.addTopic(os, "Process management", com.lifetrack.app.data.db.TopicLevel.UNIT)
        val sched = st.addTopic(os, "CPU scheduling", com.lifetrack.app.data.db.TopicLevel.CHAPTER, u1)
        val tps = listOf("FCFS & SJF", "Round robin", "Priority scheduling", "Multilevel queues").map { st.addTopic(os, it, com.lifetrack.app.data.db.TopicLevel.TOPIC, sched) }
        val sync = st.addTopic(os, "Synchronization", com.lifetrack.app.data.db.TopicLevel.CHAPTER, u1)
        val tps2 = listOf("Semaphores", "Deadlocks").map { st.addTopic(os, it, com.lifetrack.app.data.db.TopicLevel.TOPIC, sync) }
        val u2 = st.addTopic(os, "Memory management", com.lifetrack.app.data.db.TopicLevel.UNIT)
        listOf("Paging", "Segmentation", "Virtual memory").forEach { st.addTopic(os, it, com.lifetrack.app.data.db.TopicLevel.TOPIC, u2) }
        st.setTopicStatus(tps[0], com.lifetrack.app.data.db.TopicStatus.COMPLETED); st.setTopicStatus(tps[1], com.lifetrack.app.data.db.TopicStatus.COMPLETED)
        st.setTopicStatus(tps[2], com.lifetrack.app.data.db.TopicStatus.IN_PROGRESS); st.setTopicStatus(tps2[1], com.lifetrack.app.data.db.TopicStatus.NEEDS_REVISION)
        val exam = c.tasks.add(com.lifetrack.app.data.repository.TaskInput("OS Midterm", dueDate = today.plusDays(12), dueMinutes = 9 * 60, kind = com.lifetrack.app.data.db.TaskKind.MIDTERM, courseId = os))
        st.setExamTopics(exam, (tps + tps2).toSet()); st.setRevised(exam, tps[0], true); st.setRevised(exam, tps[1], true)
        c.tasks.add(com.lifetrack.app.data.repository.TaskInput("Practise round robin problems", dueDate = today, kind = com.lifetrack.app.data.db.TaskKind.STUDY, courseId = os, topicId = tps[1], estimatedMinutes = 45))
        c.tasks.add(com.lifetrack.app.data.repository.TaskInput("Read AI chapter 4", dueDate = today.plusDays(1), kind = com.lifetrack.app.data.db.TaskKind.STUDY, courseId = ai, estimatedMinutes = 60))
        c.tasks.add(com.lifetrack.app.data.repository.TaskInput("DB project: ER diagram", dueDate = today.plusDays(5), kind = com.lifetrack.app.data.db.TaskKind.PROJECT, courseId = dbms, academicStatus = com.lifetrack.app.data.db.AcademicStatus.IN_PROGRESS))
        val probs = listOf(Triple("Two Sum", "Arrays", com.lifetrack.app.data.db.ProblemDifficulty.EASY), Triple("Valid Parentheses", "Stacks", com.lifetrack.app.data.db.ProblemDifficulty.EASY),
            Triple("Merge Intervals", "Arrays", com.lifetrack.app.data.db.ProblemDifficulty.MEDIUM), Triple("Course Schedule", "Graphs", com.lifetrack.app.data.db.ProblemDifficulty.MEDIUM),
            Triple("LRU Cache", "Hashing", com.lifetrack.app.data.db.ProblemDifficulty.MEDIUM), Triple("Word Ladder", "Graphs", com.lifetrack.app.data.db.ProblemDifficulty.HARD))
        probs.forEachIndexed { i, (n, cat, d) -> st.addProblem(com.lifetrack.app.data.repository.ProblemInput(n, if (i % 2 == 0) "C++" else "Python", cat, d, today.minusDays(i * 2L), 15 + i * 8)) }
    }

    private fun tab(label: String) {
        rule.onNode(androidx.compose.ui.test.hasText(label) and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab))
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun clickDesc(desc: String) {
        rule.onNode(androidx.compose.ui.test.hasContentDescription(desc)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun scrollTo(text: String) {
        rule.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText(text))
        rule.waitForIdle()
    }

    private fun back() { rule.activity.onBackPressedDispatcher.let { rule.runOnUiThread { it.onBackPressed() } }; rule.waitForIdle() }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(300)
        rule.waitForIdle()
        var captured: Bitmap? = null
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            captured = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val bmp = captured!!
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "${name}_$suffix.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitText(t: String) = rule.waitForScrolling(t, 8_000)

    private fun click(text: String) {
        // The list can recompose (and drop the node) between finding and clicking it, so retry a couple of times.
        var last: Throwable? = null
        repeat(3) {
            try {
                rule.waitForScrolling(text, 8_000, substring = false)
                val n = rule.onAllNodesWithText(text)[0]
                if (androidx.compose.ui.semantics.SemanticsActions.OnClick in n.fetchSemanticsNode().config) n.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) else n.performClick()
                rule.waitForIdle()
                return
            } catch (e: AssertionError) { last = e; rule.waitForIdle() }
        }
        throw last!!
    }

    @Test fun captureScreens() {
        seed()
        waitText("Daily progress"); Thread.sleep(500)
        shot("1_home")
        click("Habits"); waitText("Active (6)"); shot("2_habits")
        click("Practice DSA"); waitText("Current streak"); shot("3_habit_detail")
        back()
        tab("Tasks"); waitText("Today ("); shot("4_tasks")
        tab("Study"); waitText("Study timer"); Thread.sleep(300); shot("10_study")
        scrollTo("Operating Systems"); click("Operating Systems"); waitText("Syllabus progress"); Thread.sleep(300); shot("11_course")
        back()
        back()
        tab("Home"); waitText("Daily progress")
        clickDesc("Analytics"); Thread.sleep(800); waitText("Overall completion"); shot("5_analytics_week")
        click("Monthly"); Thread.sleep(800); waitText("Overall completion"); shot("6_analytics_month")
        click("Yearly"); Thread.sleep(800); waitText("Overall completion"); shot("7_analytics_year")
        back()
        waitText("Daily progress")
        clickDesc("Settings"); waitText("Theme"); shot("8_settings")
        back()
        waitText("Daily progress")
        click("Progress trackers")
        waitText("Body weight"); Thread.sleep(500); shot("14_trackers")
        back()
        // New 1.3 pages.
        tab("Study"); waitText("Study timer")
        clickDesc("Study analytics"); waitText("Study time"); Thread.sleep(500); shot("21_study_analytics"); back()
        scrollTo("Exams"); click("Exams"); waitText("OS Midterm"); click("OS Midterm"); waitText("Topics to prepare"); Thread.sleep(300); shot("22_exam_detail"); back(); back()
        scrollTo("Programming"); click("Programming"); waitText("Two Sum"); Thread.sleep(300); shot("23_programming"); back()
        scrollTo("Study tasks"); click("Study tasks"); waitText("Practise round robin"); shot("24_study_tasks"); back()
        scrollTo("Operating Systems"); click("Operating Systems"); waitText("Syllabus progress"); scrollTo("CPU scheduling"); Thread.sleep(300); shot("25_syllabus"); back()
        // New 1.4 pages.
        scrollTo("Grades & CGPA"); click("Timetable"); waitText("Room B-12"); Thread.sleep(300); shot("26_timetable"); back()
        scrollTo("Grades & CGPA"); click("Grades & CGPA"); waitText("Spring 2026"); Thread.sleep(300); shot("27_grades"); back()
        scrollTo("Operating Systems"); click("Operating Systems"); waitText("Attendance"); Thread.sleep(300); shot("28_course_attendance"); back()
        tab("Home"); waitText("Daily progress")
        clickDesc("Settings"); waitText("Next reminders"); rule.onAllNodesWithText("Recent reminder activity")[0].performScrollTo(); Thread.sleep(300); shot("29_reminder_check")
    }
}

@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PhoneLightScreenshots : ScreenshotBase() { override val suffix = "phone_light" }

@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class PhoneDarkScreenshots : ScreenshotBase() { override val suffix = "phone_dark"; override val dark = true }

@Config(sdk = [34], qualifiers = "w320dp-h568dp-xhdpi")
class SmallPhoneScreenshots : ScreenshotBase() { override val suffix = "small_phone" }

@Config(sdk = [34], qualifiers = "w840dp-h1280dp-mdpi")
class TabletScreenshots : ScreenshotBase() { override val suffix = "tablet" }
