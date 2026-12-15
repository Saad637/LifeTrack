package com.lifetrack.app.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.R
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.Priority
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
import org.robolectric.shadows.ShadowLooper

/** The five home-screen widgets: real data, sizes, per-widget settings and every button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetsTest {
    private lateinit var app: LifeTrackApp
    private val c get() = app.container
    private val manager get() = AppWidgetManager.getInstance(app)
    private val shadowManager get() = shadowOf(manager)
    private val today get() = c.time.today()

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { c.startupDone.await() }
    }

    private fun add(kind: WidgetKind, widthDp: Int = 300, heightDp: Int = 320): Int {
        val layout = when (kind) { WidgetKind.DASHBOARD -> R.layout.widget_dash_medium; WidgetKind.STUDY -> R.layout.widget_study; WidgetKind.STATS -> R.layout.widget_stats; else -> R.layout.widget_list }
        val id = shadowManager.createWidget(kind.provider, layout)
        resize(id, widthDp, heightDp)
        return id
    }

    private fun resize(id: Int, widthDp: Int, heightDp: Int) {
        manager.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
        })
    }

    private fun refresh() = runBlocking { WidgetUpdater.updateAll(app) }
    private fun view(id: Int): View = shadowManager.getViewFor(id)
    private fun texts(v: View): List<String> = when (v) {
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        is TextView -> if (v.visibility == View.VISIBLE) listOf(v.text.toString()) else emptyList()
        else -> emptyList()
    }
    private fun all(id: Int) = texts(view(id)).joinToString(" | ")
    private fun rows(id: Int): List<View> = view(id).findViewById<ViewGroup>(R.id.w_rows).let { g -> (0 until g.childCount).map { g.getChildAt(it) } }
    private fun rowTitled(id: Int, title: String) = rows(id).first { it.findViewById<TextView>(R.id.i_title).text.toString() == title }

    /** Taps a view on the widget (sends its PendingIntent) and waits until [check] holds. */
    private fun tap(v: View, check: () -> Boolean) {
        assertTrue("view must be clickable", v.hasOnClickListeners())
        v.performClick()
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(); if (check()) return; Thread.sleep(20) }
        throw AssertionError("condition not met after tap")
    }
    private fun waitUntil(check: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(); if (check()) return; Thread.sleep(20) }
        throw AssertionError("condition not met")
    }
    private fun log(id: Long) = runBlocking { c.database.habitLogDao().get(id, today) }

    @Test fun allWidgetsAreInTheWidgetPickerWithSettingsScreen() {
        val receivers = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_RECEIVERS).receivers!!.map { it.name }
        WidgetKind.entries.forEach { k -> assertTrue(k.name, k.provider.name in receivers) }
        val infos = manager.installedProviders.associateBy { it.provider.className }
        WidgetKind.entries.forEach { k ->
            // Robolectric reads provider metadata from the manifest; check the XML resources resolve.
            val xml = app.resources.getIdentifier("widget_${k.name.lowercase().replace("dashboard", "dashboard")}_info", "xml", app.packageName)
            assertTrue("${k.name} provider xml", xml != 0 || infos.containsKey(k.provider.name))
        }
        assertNotNull(app.packageManager.getActivityInfo(ComponentName(app, WidgetConfigActivity::class.java), 0))
    }

    @Test fun dashboardShowsRealNumbersAndAdaptsToSize() {
        val id = add(WidgetKind.DASHBOARD, 300, 140)
        runBlocking {
            val a = c.habits.add(HabitInput("Read Quran")); c.habits.add(HabitInput("Practice DSA"))
            c.habits.toggleToday(a)
            c.tasks.add(TaskInput("Submit OS assignment", priority = Priority.HIGH, dueDate = today))
            c.study.logSession(null, today, 50)
            c.settings.update { it.copy(dailyStudyGoalMinutes = 120) }
        }
        refresh()
        // 4×2: ring + four tiles. 1 of 3 items done = 33%.
        assertEquals("33%", view(id).findViewById<TextView>(R.id.w_pct).text.toString())
        assertEquals("1/2", view(id).findViewById<TextView>(R.id.w_tile1_value).text.toString())
        assertEquals("0/1", view(id).findViewById<TextView>(R.id.w_tile2_value).text.toString())
        assertEquals("50m", view(id).findViewById<TextView>(R.id.w_tile3_value).text.toString())
        assertNull(view(id).findViewById<View>(R.id.w_rows))
        // 2×2: just the ring and a summary.
        resize(id, 150, 150); refresh()
        assertNull(view(id).findViewById<View>(R.id.w_tile1_value))
        assertEquals("1 of 3 done", view(id).findViewById<TextView>(R.id.w_sub).text.toString())
        // 4×4: tiles, study goal bar, up-next list and buttons.
        resize(id, 320, 420); refresh()
        val t = all(id)
        assertTrue(t, t.contains("UP NEXT") && t.contains("Practice DSA") && t.contains("Submit OS assignment"))
        assertTrue(t, t.contains("50m / 2h"))
        assertFalse("done items aren't in Up next", rows(id).any { it.findViewById<TextView>(R.id.i_title).text == "Read Quran" })
    }

    @Test fun completeHabitFromWidgetSafelyWithDoubleTaps() {
        val id = add(WidgetKind.HABITS)
        val h = runBlocking { c.habits.add(HabitInput("Morning walk")) }
        val water = runBlocking { c.habits.add(HabitInput("Water", targetCount = 3, unit = "glasses")) }
        refresh()
        assertTrue(all(id).contains("0 of 2 done"))
        val check = rowTitled(id, "Morning walk").findViewById<View>(R.id.i_check)
        tap(check) { log(h)?.status == LogStatus.COMPLETED }
        // A second tap straight away (double tap) must not undo it.
        runBlocking { WidgetActionReceiver.handle(app, WidgetActionReceiver.ACTION_TOGGLE_HABIT, h, id) }
        assertEquals(LogStatus.COMPLETED, log(h)?.status)
        assertEquals(1, runBlocking { c.database.habitLogDao().getForHabit(h) }.size)
        waitUntil { all(id).contains("1 of 2 done") }
        // A later tap undoes it.
        Thread.sleep(1000)
        runBlocking { WidgetActionReceiver.handle(app, WidgetActionReceiver.ACTION_TOGGLE_HABIT, h, id) }
        assertNull(log(h))
        // Countable habit: every tap adds one, and the third completes it.
        refresh()
        repeat(3) { runBlocking { WidgetActionReceiver.handle(app, WidgetActionReceiver.ACTION_TOGGLE_HABIT, water, id) } }
        assertEquals(3, runBlocking { c.database.habitCountDao().get(water, today) }!!.count)
        assertEquals(LogStatus.COMPLETED, log(water)?.status)
        refresh()
        assertTrue(all(id), all(id).contains("3 / 3 glasses"))
    }

    @Test fun completeAndUndoTaskFromWidgetAndOverdueShown() {
        val id = add(WidgetKind.TASKS)
        val t = runBlocking { c.tasks.add(TaskInput("Lab report", priority = Priority.HIGH, dueDate = today, dueMinutes = 17 * 60)) }
        runBlocking { c.database.taskDao().insert(com.lifetrack.app.data.db.TaskEntity(title = "Email supervisor", dueDate = today.minusDays(2))) }
        refresh()
        val text = all(id)
        assertTrue(text, text.contains("1 overdue") && text.contains("Lab report") && text.contains(com.lifetrack.app.util.formatMinutes(17 * 60)) && text.contains("Overdue"))
        tap(rowTitled(id, "Lab report").findViewById(R.id.i_check)) { runBlocking { c.tasks.get(t) }!!.completed }
        waitUntil { all(id).contains("1 left · 1 done") }
        Thread.sleep(1000)
        runBlocking { WidgetActionReceiver.handle(app, WidgetActionReceiver.ACTION_TOGGLE_TASK, t, id) }
        assertFalse(runBlocking { c.tasks.get(t) }!!.completed)
    }

    @Test fun studyWidgetStartsPausesAndStopsTheRealTimer() {
        val os = runBlocking { c.study.addCourse(CourseInput("Operating Systems", "CS-301")) }
        val id = add(WidgetKind.STUDY)
        WidgetPrefs.save(app, id, WidgetConfig(courseId = os))
        runBlocking { c.settings.update { it.copy(dailyStudyGoalMinutes = 60) } }
        refresh()
        assertTrue(all(id), all(id).contains("1h to go") && all(id).contains("Next: Operating Systems"))
        tap(view(id).findViewById(R.id.w_btn1)) { runBlocking { c.study.timerState() } != null }
        assertEquals(os, runBlocking { c.study.timerState() }!!.courseId)
        waitUntil { all(id).contains("Pause") && all(id).contains("● Operating Systems") }
        assertEquals(View.VISIBLE, view(id).findViewById<View>(R.id.w_chrono).visibility)
        Thread.sleep(1000)
        tap(view(id).findViewById(R.id.w_btn1)) { runBlocking { c.study.timerState() }?.paused == true }
        waitUntil { all(id).contains("Resume") }
        Thread.sleep(1000)
        tap(view(id).findViewById(R.id.w_btn2)) { runBlocking { c.study.timerState() } == null }
        waitUntil { all(id).contains("Start") }
    }

    @Test fun statsWidgetShowsTrendFromRealHistory() {
        val id = add(WidgetKind.STATS)
        val h = runBlocking { c.habits.add(HabitInput("Read")) }
        runBlocking {
            val dao = c.database.habitDao()
            dao.update(dao.get(h)!!.copy(startDate = today.minusDays(20), scheduleAnchor = today.minusDays(20), evaluatedThrough = today.minusDays(1)))
            val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
            val logs = (1..13).map { today.minusDays(it.toLong()) }.map { d ->
                HabitLogEntity(h, d, if (d.isBefore(weekStart)) (if (d.dayOfMonth % 2 == 0) LogStatus.COMPLETED else LogStatus.MISSED) else LogStatus.COMPLETED)
            }
            c.database.habitLogDao().insertIgnore(logs)
            c.habits.toggleToday(h)
        }
        refresh()
        val d = runBlocking { WidgetData.load(c) }
        assertEquals(100, d.weekPercent)
        val t = all(id)
        assertTrue(t, t.contains("100%"))
        if (d.trend == "up") assertTrue(t, t.contains("up from ${d.lastWeekPercent}%"))
        assertEquals(7, d.last7.size)
        assertTrue(t.contains("Habit rate (7 days)"))
    }

    @Test fun settingsAreSavedPerWidgetAndRemovedWithIt() {
        val a = add(WidgetKind.HABITS); val b = add(WidgetKind.HABITS)
        val h1 = runBlocking { c.habits.add(HabitInput("Pray")) }
        runBlocking { c.habits.add(HabitInput("Gratitude journal")) }
        WidgetPrefs.save(app, a, WidgetConfig(theme = WidgetTheme.DARK, accent = widgetAccents[1].second, habitIds = setOf(h1), background = WidgetBackground.TRANSLUCENT))
        refresh()
        assertTrue(all(a).contains("Pray")); assertFalse(all(a).contains("Gratitude journal"))
        assertTrue(all(b).contains("Pray") && all(b).contains("Gratitude journal"))
        val title = view(a).findViewById<TextView>(R.id.w_title).currentTextColor
        val titleB = view(b).findViewById<TextView>(R.id.w_title).currentTextColor
        assertTrue("dark widget uses light text", title != titleB)
        assertEquals(WidgetTheme.LIGHT, WidgetPrefs.load(app, b).theme.let { if (it == WidgetTheme.SYSTEM) WidgetTheme.LIGHT else it })
        HabitsWidgetProvider().onDeleted(app, intArrayOf(a))
        assertEquals(WidgetConfig(), WidgetPrefs.load(app, a))
    }

    @Test fun emptyDataShowsFriendlyMessagesNotZerosEverywhere() {
        val ids = WidgetKind.entries.associateWith { add(it) }
        refresh()
        assertTrue(all(ids.getValue(WidgetKind.HABITS)).contains("No habits due today"))
        assertTrue(all(ids.getValue(WidgetKind.TASKS)).contains("No tasks for today"))
        assertTrue(all(ids.getValue(WidgetKind.STUDY)).contains("Start"))
        assertTrue(all(ids.getValue(WidgetKind.STATS)).contains("–"))
        assertTrue(all(ids.getValue(WidgetKind.DASHBOARD)).contains("0%"))
    }

    @Test fun widgetsRefreshAfterAChangeInTheApp() {
        val id = add(WidgetKind.HABITS)
        refresh()
        runBlocking { c.habits.add(HabitInput("New habit from the app")) }
        // The app keeps widgets in step with the database (debounced), without opening the widget.
        waitUntil { all(id).contains("New habit from the app") }
    }
}
