package com.lifetrack.app.ui

import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.R
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.widget.TodayWidget
import com.lifetrack.app.widget.TodayWidgetProvider
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the home-screen widget to build/screenshots/9_widget_*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class WidgetShotBase {
    abstract val name: String

    @Test fun renderWidget() {
        val app = ApplicationProvider.getApplicationContext<LifeTrackApp>()
        val c = app.container
        val id = shadowOf(AppWidgetManager.getInstance(app)).createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        runBlocking {
            val a = c.habits.add(HabitInput(name = "Study programming 2h"))
            c.habits.add(HabitInput(name = "Practice DSA", reminderEnabled = true, reminderMinutes = 19 * 60))
            c.habits.add(HabitInput(name = "Read 10 pages"))
            c.habits.toggleToday(a)
            c.tasks.add(TaskInput(title = "Submit OS assignment", priority = Priority.HIGH, dueDate = c.time.today(), dueMinutes = 17 * 60))
            TodayWidget.updateAll(app)
        }
        val view = shadowOf(AppWidgetManager.getInstance(app)).getViewFor(id)
        val d = app.resources.displayMetrics.density
        val w = (340 * d).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, w, view.measuredHeight)
        val bmp = Bitmap.createBitmap(w, view.measuredHeight, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(0xFF7A869A.toInt()); view.draw(this) }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "9_widget_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

@Config(sdk = [34], qualifiers = "xxhdpi")
class WidgetLightShot : WidgetShotBase() { override val name = "light" }

@Config(sdk = [34], qualifiers = "night-xxhdpi")
class WidgetDarkShot : WidgetShotBase() { override val name = "dark" }
