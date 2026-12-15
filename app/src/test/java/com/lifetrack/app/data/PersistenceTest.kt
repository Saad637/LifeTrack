package com.lifetrack.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.prefs.SettingsRepository
import com.lifetrack.app.data.prefs.ThemeMode
import com.lifetrack.app.data.repository.HabitInput
import com.lifetrack.app.data.repository.HabitRepository
import com.lifetrack.app.data.repository.MaintenanceRepository
import com.lifetrack.app.data.repository.ReminderSync
import com.lifetrack.app.data.repository.TaskInput
import com.lifetrack.app.data.repository.TaskRepository
import com.lifetrack.app.domain.FixedTimeSource
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** Data is written to the on-disk database, the database is closed (app killed), then reopened. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistenceTest {
    @Test fun dataSurvivesClosingAndReopeningDatabase() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase(AppDatabase.NAME)
        val time = FixedTimeSource(LocalDateTime.of(2026, 3, 2, 9, 0))

        val db1 = AppDatabase.build(ctx)
        val m1 = MaintenanceRepository(db1, time)
        val habitId = HabitRepository(db1, time, m1, ReminderSync.None).add(HabitInput(name = "Persist me"))
        HabitRepository(db1, time, m1, ReminderSync.None).toggleToday(habitId)
        TaskRepository(db1, time, ReminderSync.None).add(TaskInput(title = "Persisted task", dueDate = time.today()))
        db1.close()

        val db2 = AppDatabase.build(ctx)
        assertEquals("Persist me", db2.habitDao().get(habitId)!!.name)
        assertEquals(LogStatus.COMPLETED, db2.habitLogDao().get(habitId, time.today())!!.status)
        assertEquals("Persisted task", db2.taskDao().getAll().single().title)
        db2.close()
    }

    @Test fun settingsPersist() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // Simulates the app being killed and restarted: the first DataStore is shut down before a new one reads the file.
        val scope1 = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.Job())
        // A separate file: the running app keeps its own "settings" store open.
        val repo = SettingsRepository(ctx, scope1, "settings-persist-test")
        repo.update { it.copy(themeMode = ThemeMode.DARK, morningMinutes = 7 * 60, habitReminders = false) }
        scope1.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
        val s = SettingsRepository(ctx, fileName = "settings-persist-test").current()
        assertEquals(ThemeMode.DARK, s.themeMode)
        assertEquals(420, s.morningMinutes)
        assertEquals(false, s.habitReminders)
    }
}
