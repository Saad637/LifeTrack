package com.lifetrack.app.widget

import kotlinx.coroutines.sync.withLock

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.MainActivity
import com.lifetrack.app.R
import com.lifetrack.app.domain.HabitStats
import com.lifetrack.app.domain.Productivity
import com.lifetrack.app.notifications.ActionReceiver
import com.lifetrack.app.notifications.NotificationHelper
import com.lifetrack.app.util.formatMinutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

/** Home-screen widget: today's progress plus up to four items still to do, each with a tap-to-complete circle. */
class TodayWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending: PendingResult? = goAsync()
        scope.launch {
            try { TodayWidget.updateAll(context) } finally { pending?.finish() }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

object TodayWidget {
    private val dateFormat = DateTimeFormatter.ofPattern("EEE, d MMM")
    private val rows = listOf(R.id.row1, R.id.row2, R.id.row3, R.id.row4)

    private sealed interface Item {
        val title: String
        val meta: String
        data class Habit(val id: Long, override val title: String, override val meta: String) : Item
        data class Task(val id: Long, override val title: String, override val meta: String) : Item
    }

    /** One update at a time, so a slower update that read older data can never overwrite a newer one. */
    private val lock = kotlinx.coroutines.sync.Mutex()

    suspend fun updateAll(context: Context) = lock.withLock {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidgetProvider::class.java))
        if (ids.isEmpty()) return@withLock
        val views = build(context)
        manager.updateAppWidget(ids, views)
    }

    private suspend fun build(context: Context): RemoteViews {
        val c = (context.applicationContext as LifeTrackApp).container
        val db = c.database
        val today = c.time.today()
        val habits = db.habitDao().getAll()
        val logs = db.habitLogDao().getRange(today, today)
        val tasks = db.taskDao().getAll()
        val stats = Productivity.daily(today, today, today, habits, logs, tasks, db.taskMissDao().getRange(today, today)).first()

        val logged = logs.map { it.habitId }.toSet()
        val items = habits.filter { HabitStats.isDueOn(it, today) && it.id !in logged }
            .sortedBy { it.reminderMinutes ?: Int.MAX_VALUE }
            .map { Item.Habit(it.id, it.name, it.reminderMinutes?.takeIf { _ -> it.reminderEnabled }?.let(::formatMinutes) ?: "Habit") } +
            tasks.filter { !it.completed && it.dueDate == today }
                .sortedWith(compareByDescending<com.lifetrack.app.data.db.TaskEntity> { it.priority }.thenBy { it.dueMinutes ?: Int.MAX_VALUE })
                .map { Item.Task(it.id, it.title, it.dueMinutes?.let(::formatMinutes) ?: "Task") }
        val overdue = tasks.count { !it.completed && it.dueDate.isBefore(today) }

        val v = RemoteViews(context.packageName, R.layout.widget_today)
        val pct = stats.score ?: 0
        v.setTextViewText(R.id.widget_date, today.format(dateFormat).uppercase())
        v.setTextViewText(R.id.widget_percent, "$pct%")
        v.setTextViewText(
            R.id.widget_summary,
            if (stats.total == 0) "Nothing planned today" else "${stats.done} of ${stats.total} done" + if (overdue > 0) " · $overdue overdue" else ""
        )
        v.setProgressBar(R.id.widget_progress, 100, pct, false)
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, "home", 4_999_999))

        rows.forEachIndexed { i, rowId ->
            val item = items.getOrNull(i)
            if (item == null) { v.setViewVisibility(rowId, View.GONE); return@forEachIndexed }
            v.setViewVisibility(rowId, View.VISIBLE)
            // Each row is an <include>, so reach its children through a nested RemoteViews.
            val row = RemoteViews(context.packageName, R.layout.widget_row)
            row.setViewVisibility(R.id.row_text, View.VISIBLE)
            row.setTextViewText(R.id.row_text, item.title)
            row.setTextViewText(R.id.row_meta, item.meta)
            val complete = when (item) {
                is Item.Habit -> action(context, ActionReceiver.ACTION_COMPLETE_HABIT, item.id, 5_000_000 + (item.id % 1_000_000).toInt(), today.toEpochDay())
                is Item.Task -> action(context, ActionReceiver.ACTION_COMPLETE_TASK, item.id, 6_000_000 + (item.id % 1_000_000).toInt(), null)
            }
            row.setOnClickPendingIntent(R.id.row_check, complete)
            row.setOnClickPendingIntent(R.id.row_text, openApp(context, if (item is Item.Habit) "habit/${item.id}" else "tasks", 7_000_000 + i))
            v.removeAllViews(rowId)
            v.addView(rowId, row)
        }
        val extra = items.size - rows.size
        v.setViewVisibility(R.id.widget_more, if (extra > 0) View.VISIBLE else View.GONE)
        if (extra > 0) v.setTextViewText(R.id.widget_more, "+$extra more")
        v.setViewVisibility(R.id.widget_empty, if (items.isEmpty()) View.VISIBLE else View.GONE)
        if (items.isEmpty()) v.setTextViewText(
            R.id.widget_empty,
            if (habits.isEmpty() && tasks.isEmpty()) "Tap to add your first habit or task" else "All done for today 🎉"
        )
        return v
    }

    private fun openApp(context: Context, destination: String, rc: Int): PendingIntent =
        PendingIntent.getActivity(
            context, rc,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(NotificationHelper.EXTRA_DESTINATION, destination),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun action(context: Context, action: String, id: Long, rc: Int, epochDay: Long?): PendingIntent =
        PendingIntent.getBroadcast(
            context, rc,
            Intent(context, ActionReceiver::class.java).setAction(action).putExtra(ActionReceiver.EXTRA_ID, id)
                .apply { epochDay?.let { putExtra(ActionReceiver.EXTRA_DATE, it) } },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
