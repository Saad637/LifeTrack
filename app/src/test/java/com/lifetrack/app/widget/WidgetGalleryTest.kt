package com.lifetrack.app.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders every widget, at its sizes and in several styles, onto a wallpaper-like background: build/screenshots/30_*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class WidgetGalleryBase {
    abstract val suffix: String
    private val app get() = ApplicationProvider.getApplicationContext<LifeTrackApp>()
    private val c get() = app.container

    private fun seed() = runBlocking {
        c.startupDone.await()
        val today = c.time.today()
        val names = listOf("Read Quran", "Practice DSA", "Morning walk", "Revise OS notes")
        val ids = names.mapIndexed { i, n -> c.habits.add(HabitInput(n, colorIndex = i * 2, reminderEnabled = i == 1, reminderMinutes = if (i == 1) 20 * 60 else null)) }
        val water = c.habits.add(HabitInput("Drink water", targetCount = 8, unit = "glasses", colorIndex = 5))
        val dao = c.database.habitDao()
        ids.forEach { id -> dao.update(dao.get(id)!!.copy(startDate = today.minusDays(14), scheduleAnchor = today.minusDays(14), evaluatedThrough = today.minusDays(1))) }
        val logs = ids.flatMapIndexed { i, id -> (1..13).map { d -> HabitLogEntity(id, today.minusDays(d.toLong()), if ((d + i) % 4 == 0 && d > 3) LogStatus.MISSED else LogStatus.COMPLETED) } }
        c.database.habitLogDao().insertIgnore(logs)
        c.habits.toggleToday(ids[0]); c.habits.toggleToday(ids[2])
        c.habits.setCount(water, today, 5)
        c.tasks.add(TaskInput("Submit OS assignment", priority = Priority.HIGH, dueDate = today, dueMinutes = 17 * 60))
        c.tasks.add(TaskInput("Call the bank", priority = Priority.MEDIUM, dueDate = today, dueMinutes = 11 * 60))
        val done = c.tasks.add(TaskInput("Buy groceries", priority = Priority.LOW, dueDate = today))
        c.tasks.setCompleted(done, true)
        c.database.taskDao().insert(com.lifetrack.app.data.db.TaskEntity(title = "Email project supervisor", dueDate = today.minusDays(2)))
        val os = c.study.addCourse(CourseInput("Operating Systems", "CS-301"))
        c.tasks.add(TaskInput("Practise round robin", dueDate = today, kind = com.lifetrack.app.data.db.TaskKind.STUDY, courseId = os))
        c.study.logSession(os, today, 95)
        (1..5).forEach { c.study.logSession(os, today.minusDays(it.toLong()), 60 + it * 10) }
        c.settings.update { it.copy(dailyStudyGoalMinutes = 180) }
        c.maintenance.run()
        os
    }

    private fun render(kind: WidgetKind, wDp: Int, hDp: Int, cfg: WidgetConfig): Bitmap {
        val manager = AppWidgetManager.getInstance(app)
        val layout = when (kind) { WidgetKind.DASHBOARD -> R.layout.widget_dash_medium; WidgetKind.STUDY -> R.layout.widget_study; WidgetKind.STATS -> R.layout.widget_stats; else -> R.layout.widget_list }
        val id = shadowOf(manager).createWidget(kind.provider, layout)
        manager.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp)
        })
        WidgetPrefs.save(app, id, cfg)
        runBlocking { WidgetUpdater.update(app, kind, intArrayOf(id)) }
        val view = shadowOf(manager).getViewFor(id)
        val d = app.resources.displayMetrics.density
        val w = (wDp * d).toInt(); val h = (hDp * d).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        // Wait out any background refresh from the app so the view isn't swapped between layout and draw.
        Thread.sleep(400); org.robolectric.shadows.ShadowLooper.idleMainLooper()
        val v2 = shadowOf(manager).getViewFor(id)
        if (v2 !== view) { v2.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v2.layout(0, 0, w, h) }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v2.draw(Canvas(it)) }
    }

    @Test fun renderGallery() {
        val os = seed()
        val d = app.resources.displayMetrics.density
        val accentTeal = widgetAccents[1].second
        val shots = listOf(
            Triple("dashboard_2x2", WidgetKind.DASHBOARD, 160 to 160),
            Triple("dashboard_4x2", WidgetKind.DASHBOARD, 330 to 160),
            Triple("dashboard_4x4", WidgetKind.DASHBOARD, 330 to 420),
            Triple("habits", WidgetKind.HABITS, 330 to 340),
            Triple("study", WidgetKind.STUDY, 330 to 320),
            Triple("tasks", WidgetKind.TASKS, 330 to 340),
            Triple("stats", WidgetKind.STATS, 330 to 360)
        )
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmaps = shots.map { (name, kind, size) ->
            val cfg = WidgetConfig(courseId = if (kind == WidgetKind.STUDY) os else null)
            val b = render(kind, size.first, size.second, cfg)
            File(dir, "30_widget_${name}_$suffix.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            name to b
        }
        // Style variants: accent colours, see-through background and compact layout.
        val variants = listOf(
            render(WidgetKind.HABITS, 330, 300, WidgetConfig(accent = accentTeal, background = WidgetBackground.TRANSLUCENT, theme = WidgetTheme.DARK)),
            render(WidgetKind.TASKS, 330, 300, WidgetConfig(accent = widgetAccents[2].second, layout = WidgetLayout.COMPACT, theme = WidgetTheme.LIGHT)),
            render(WidgetKind.DASHBOARD, 330, 160, WidgetConfig(accent = widgetAccents[4].second, background = WidgetBackground.TRANSLUCENT))
        )
        // One "home screen" sheet with everything on a wallpaper gradient.
        val pad = (16 * d).toInt()
        val all = bitmaps.map { it.second } + variants
        val colW = (330 * d).toInt()
        val cols = listOf(all.subList(0, 4), all.subList(4, 7), all.subList(7, all.size))
        val height = cols.maxOf { col -> col.sumOf { it.height + pad } } + pad
        val sheet = Bitmap.createBitmap(cols.size * (colW + pad) + pad, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawRect(0f, 0f, sheet.width.toFloat(), sheet.height.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, sheet.width.toFloat(), sheet.height.toFloat(), 0xFF1E3A8A.toInt(), 0xFFDB2777.toInt(), Shader.TileMode.CLAMP)
        })
        cols.forEachIndexed { ci, col ->
            var y = pad
            col.forEach { b -> canvas.drawBitmap(b, (pad + ci * (colW + pad)).toFloat(), y.toFloat(), null); y += b.height + pad }
        }
        File(dir, "30_widgets_all_$suffix.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

@Config(sdk = [34], qualifiers = "xxhdpi")
class WidgetGalleryLight : WidgetGalleryBase() { override val suffix = "light" }

@Config(sdk = [34], qualifiers = "night-xxhdpi")
class WidgetGalleryDark : WidgetGalleryBase() { override val suffix = "dark" }
