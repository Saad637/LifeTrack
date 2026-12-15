package com.lifetrack.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.MainActivity
import com.lifetrack.app.R
import com.lifetrack.app.data.db.LogStatus
import com.lifetrack.app.data.db.Priority
import com.lifetrack.app.notifications.ActionReceiver
import com.lifetrack.app.notifications.NotificationHelper
import com.lifetrack.app.ui.theme.habitColor
import com.lifetrack.app.util.formatDuration
import com.lifetrack.app.util.formatMinutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.format.DateTimeFormatter

enum class WidgetKind(val title: String) {
    DASHBOARD("LifeTrack dashboard"), HABITS("Habits"), STUDY("Study"), TASKS("Tasks"), STATS("Productivity stats");

    val provider: Class<out LifeTrackWidgetProvider>
        get() = when (this) {
            DASHBOARD -> DashboardWidgetProvider::class.java
            HABITS -> HabitsWidgetProvider::class.java
            STUDY -> StudyWidgetProvider::class.java
            TASKS -> TasksWidgetProvider::class.java
            STATS -> StatsWidgetProvider::class.java
        }

    companion object {
        fun of(className: String?) = entries.firstOrNull { it.provider.name == className }
    }
}

/** Shared behaviour of every LifeTrack widget: draws from the real database, re-draws on resize, forgets settings on removal. */
abstract class LifeTrackWidgetProvider(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = async { WidgetUpdater.update(context, kind, ids) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) =
        async { WidgetUpdater.update(context, kind, intArrayOf(id)) }

    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.delete(context, ids)

    private fun async(block: suspend () -> Unit) {
        val pending: PendingResult? = goAsync()
        WidgetUpdater.scope.launch { try { runCatching { block() } } finally { pending?.finish() } }
    }
}

class DashboardWidgetProvider : LifeTrackWidgetProvider(WidgetKind.DASHBOARD)
class HabitsWidgetProvider : LifeTrackWidgetProvider(WidgetKind.HABITS)
class StudyWidgetProvider : LifeTrackWidgetProvider(WidgetKind.STUDY)
class TasksWidgetProvider : LifeTrackWidgetProvider(WidgetKind.TASKS)
class StatsWidgetProvider : LifeTrackWidgetProvider(WidgetKind.STATS)

/** Buttons on the widgets. Every action goes through the same repositories the app uses, then all widgets re-draw. */
class WidgetActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_TOGGLE_HABIT = "com.lifetrack.app.widget.TOGGLE_HABIT"
        const val ACTION_TOGGLE_TASK = "com.lifetrack.app.widget.TOGGLE_TASK"
        const val ACTION_TIMER_START = "com.lifetrack.app.widget.TIMER_START"
        const val ACTION_TIMER_PAUSE = "com.lifetrack.app.widget.TIMER_PAUSE"
        const val ACTION_TIMER_STOP = "com.lifetrack.app.widget.TIMER_STOP"
        const val ACTION_REFRESH = "com.lifetrack.app.widget.REFRESH"
        const val EXTRA_ID = "id"
        const val EXTRA_WIDGET = "widget"

        private val lock = Mutex()
        private val lastTap = HashMap<String, Long>()

        /** True when the same button was already handled less than a second ago (a double tap). */
        private fun bounced(key: String, now: Long): Boolean {
            val last = lastTap[key]
            lastTap[key] = now
            return last != null && now - last in 0..900
        }

        suspend fun handle(context: Context, action: String?, id: Long, widgetId: Int) = lock.withLock {
            val c = (context.applicationContext as LifeTrackApp).container
            val today = c.time.today()
            val now = System.nanoTime() / 1_000_000 // monotonic, for double-tap detection
            runCatching {
                when (action) {
                    ACTION_TOGGLE_HABIT -> {
                        val h = c.habits.get(id) ?: return@runCatching
                        val log = c.database.habitLogDao().get(id, today)
                        when {
                            // Countable habit: each tap adds one (taps are never lost, the repository serialises them).
                            h.measurable && log?.status != LogStatus.COMPLETED -> c.habits.addCount(id, 1)
                            bounced("h$id", now) -> Unit
                            log?.status == LogStatus.COMPLETED -> c.habits.setStatus(id, today, null)
                            else -> ActionReceiver.handle(c, ActionReceiver.ACTION_COMPLETE_HABIT, id, null, 0, today)
                        }
                    }
                    ACTION_TOGGLE_TASK -> if (!bounced("t$id", now)) {
                        val t = c.tasks.get(id) ?: return@runCatching
                        if (t.completed) c.tasks.setCompleted(id, false)
                        else ActionReceiver.handle(c, ActionReceiver.ACTION_COMPLETE_TASK, id, null, 0, null)
                    }
                    ACTION_TIMER_START -> if (!bounced("timer", now)) {
                        val st = c.study.timerState()
                        when {
                            st == null -> c.study.startTimer(WidgetPrefs.load(context, widgetId).courseId?.takeIf { cid -> c.database.courseDao().get(cid) != null })
                            st.paused -> c.study.resumeTimer()
                        }
                    }
                    ACTION_TIMER_PAUSE -> if (!bounced("timer", now)) c.study.timerState()?.let { if (it.paused) c.study.resumeTimer() else c.study.pauseTimer() }
                    ACTION_TIMER_STOP -> if (!bounced("timer", now)) { if (c.study.timerState() != null) c.study.stopTimer() }
                    else -> Unit
                }
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending: PendingResult? = goAsync()
        WidgetUpdater.scope.launch {
            try {
                handle(context, intent.action, intent.getLongExtra(EXTRA_ID, -1), intent.getIntExtra(EXTRA_WIDGET, AppWidgetManager.INVALID_APPWIDGET_ID))
                WidgetUpdater.updateAll(context)
            } finally { pending?.finish() }
        }
    }
}

object WidgetUpdater {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    /** Re-draws every LifeTrack widget on the home screen (also the original "LifeTrack today" widget). */
    suspend fun updateAll(context: Context) {
        WidgetKind.entries.forEach { kind ->
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, kind.provider))
            if (ids.isNotEmpty()) update(context, kind, ids)
        }
        runCatching { TodayWidget.updateAll(context) }
        scheduleMidnight(context)
    }

    suspend fun update(context: Context, kind: WidgetKind, ids: IntArray) = lock.withLock {
        val manager = AppWidgetManager.getInstance(context)
        val c = (context.applicationContext as LifeTrackApp).container
        val cache = HashMap<Pair<Set<Long>, Long?>, WidgetData>()
        ids.forEach { id ->
            val cfg = WidgetPrefs.load(context, id)
            val data = cache.getOrPut(cfg.habitIds to cfg.courseId) { WidgetData.load(c, cfg.habitIds, cfg.courseId) }
            val o = manager.getAppWidgetOptions(id)
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: kind.defaultWidth
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: kind.defaultHeight
            manager.updateAppWidget(id, WidgetRenderer.render(context, kind, id, data, cfg, w, h))
        }
    }

    /** A cheap, non-waking refresh just after midnight so the widgets roll over to the new day. */
    private fun scheduleMidnight(context: Context) {
        val c = (context.applicationContext as LifeTrackApp).container
        val at = c.time.today().plusDays(1).atStartOfDay().plusMinutes(1).atZone(c.time.zone()).toInstant().toEpochMilli()
        val pi = PendingIntent.getBroadcast(context, 9_100_001, Intent(context, WidgetActionReceiver::class.java).setAction(WidgetActionReceiver.ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching { context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, at, pi) }
    }
}

private val WidgetKind.defaultWidth get() = if (this == WidgetKind.DASHBOARD) 250 else 250
private val WidgetKind.defaultHeight get() = when (this) { WidgetKind.DASHBOARD -> 110; WidgetKind.STATS, WidgetKind.STUDY -> 250; else -> 250 }

/** Builds the RemoteViews for one widget instance from the data, its settings and its current size. */
object WidgetRenderer {
    private val dateFormat = DateTimeFormatter.ofPattern("EEE, d MMM")

    fun render(context: Context, kind: WidgetKind, widgetId: Int, d: WidgetData, cfg: WidgetConfig, widthDp: Int, heightDp: Int): RemoteViews {
        val col = WidgetColors.of(context, cfg)
        val r = Ctx(context, widgetId, col, cfg)
        val v = when (kind) {
            WidgetKind.DASHBOARD -> when {
                widthDp < 200 || heightDp < 100 && widthDp < 240 -> r.dashSmall(d)
                heightDp < 220 -> r.dashMedium(d)
                else -> r.dashLarge(d, heightDp)
            }
            WidgetKind.HABITS -> r.habits(d, heightDp)
            WidgetKind.STUDY -> r.study(d, heightDp)
            WidgetKind.TASKS -> r.tasks(d, heightDp)
            WidgetKind.STATS -> r.stats(d, widthDp)
        }
        return v
    }

    private class Ctx(val context: Context, val widgetId: Int, val col: WidgetColors, val cfg: WidgetConfig) {
        val compact get() = cfg.layout == WidgetLayout.COMPACT
        fun views(layout: Int) = RemoteViews(context.packageName, layout).also { v ->
            v.setInt(R.id.w_bg, "setColorFilter", col.surface)
            v.setInt(R.id.w_bg, "setImageAlpha", col.surfaceAlpha)
        }

        fun RemoteViews.text(id: Int, s: CharSequence, color: Int = col.onSurface) { setTextViewText(id, s); setTextColor(id, color); setViewVisibility(id, View.VISIBLE) }
        fun RemoteViews.hide(id: Int) = setViewVisibility(id, View.GONE)
        fun RemoteViews.icon(id: Int, res: Int, color: Int) { setImageViewResource(id, res); setInt(id, "setColorFilter", color) }

        fun RemoteViews.ring(fraction: Float, label: String, sub: String?, dp: Float, color: Int = col.accent) {
            setImageViewBitmap(R.id.w_ring, WidgetArt.ring(context, dp, fraction, color, col.track))
            text(R.id.w_pct, label)
            if (sub != null) text(R.id.w_pct_label, sub, col.muted)
        }

        fun RemoteViews.tile(n: Int, value: String, label: String, valueColor: Int = col.onSurface) {
            val ids = listOf(
                Triple(R.id.w_tile1_bg, R.id.w_tile1_value, R.id.w_tile1_label), Triple(R.id.w_tile2_bg, R.id.w_tile2_value, R.id.w_tile2_label),
                Triple(R.id.w_tile3_bg, R.id.w_tile3_value, R.id.w_tile3_label), Triple(R.id.w_tile4_bg, R.id.w_tile4_value, R.id.w_tile4_label)
            )[n - 1]
            setInt(ids.first, "setColorFilter", col.soft)
            text(ids.second, value, valueColor); text(ids.third, label, col.muted)
        }

        fun RemoteViews.button(n: Int, label: String, iconRes: Int, pi: PendingIntent, primary: Boolean) {
            val (root, bg, ic, tx) = listOf(
                listOf(R.id.w_btn1, R.id.w_btn1_bg, R.id.w_btn1_icon, R.id.w_btn1_text),
                listOf(R.id.w_btn2, R.id.w_btn2_bg, R.id.w_btn2_icon, R.id.w_btn2_text),
                listOf(R.id.w_btn3, R.id.w_btn3_bg, R.id.w_btn3_icon, R.id.w_btn3_text)
            )[n - 1]
            setViewVisibility(root, View.VISIBLE)
            setInt(bg, "setColorFilter", if (primary) col.accent else col.soft)
            val fg = if (primary) 0xFFFFFFFF.toInt() else col.accent
            icon(ic, iconRes, fg)
            text(tx, label, fg)
            setContentDescription(root, label)
            setOnClickPendingIntent(root, pi)
        }

        fun open(destination: String): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .setData(Uri.parse("lifetrack://widget/open/$widgetId/$destination"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(NotificationHelper.EXTRA_DESTINATION, destination),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun action(action: String, id: Long = -1): PendingIntent = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, WidgetActionReceiver::class.java).setAction(action)
                .setData(Uri.parse("lifetrack://widget/$action/$id/$widgetId"))
                .putExtra(WidgetActionReceiver.EXTRA_ID, id).putExtra(WidgetActionReceiver.EXTRA_WIDGET, widgetId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun header(v: RemoteViews, d: WidgetData, title: String) {
            v.text(R.id.w_date, d.today.format(dateFormat).uppercase(), col.accent)
            v.text(R.id.w_title, title)
            v.icon(R.id.w_refresh, R.drawable.wg_ic_refresh, col.muted)
            v.setOnClickPendingIntent(R.id.w_refresh, action(WidgetActionReceiver.ACTION_REFRESH))
        }

        fun summary(d: WidgetData) = when {
            d.day.total == 0 && !d.hasAnyData -> "Tap to add your first habit"
            d.day.total == 0 -> "Nothing due today"
            d.day.done == d.day.total -> "All ${d.day.total} done today"
            else -> "${d.day.done} of ${d.day.total} done"
        }

        fun habitRow(h: WidgetHabit): RemoteViews {
            val row = RemoteViews(context.packageName, R.layout.widget_item)
            val color = habitColor(h.colorIndex).toArgb()
            when {
                h.done -> row.icon(R.id.i_check, R.drawable.wg_ic_check_done, color)
                h.skipped -> row.icon(R.id.i_check, R.drawable.wg_ic_skip, col.muted)
                else -> row.icon(R.id.i_check, R.drawable.wg_ic_circle, color)
            }
            row.setContentDescription(R.id.i_check, when {
                h.measurable && !h.done -> "Add 1 to ${h.name}"
                h.done -> "Mark ${h.name} not done"
                else -> "Mark ${h.name} done"
            })
            row.text(R.id.i_title, h.name, if (h.done || h.skipped) col.muted else col.onSurface)
            val meta = listOfNotNull(
                if (h.measurable) "${if (h.done) maxOf(h.count, h.target) else h.count} / ${h.target}${if (h.unit.isNotBlank()) " ${h.unit}" else ""}" else null,
                if (h.skipped) "Skipped" else null,
                h.reminderMinutes?.let(::formatMinutes)?.takeIf { !h.done }
            ).joinToString(" · ")
            if (meta.isNotEmpty() && !compact) row.text(R.id.i_meta, meta, col.muted) else row.hide(R.id.i_meta)
            if (cfg.showStreak && h.streak > 0) row.text(R.id.i_end, "🔥 ${h.streak}", col.muted)
            else if (h.measurable && !h.done) row.text(R.id.i_end, "+1", col.accent) else row.hide(R.id.i_end)
            if (!h.skipped) row.setOnClickPendingIntent(R.id.i_check, action(WidgetActionReceiver.ACTION_TOGGLE_HABIT, h.id))
            row.setOnClickPendingIntent(R.id.i_body, open("habit/${h.id}"))
            return row
        }

        fun taskRow(t: WidgetTask): RemoteViews {
            val row = RemoteViews(context.packageName, R.layout.widget_item)
            val pColor = when (t.priority) { Priority.HIGH -> col.danger; Priority.MEDIUM -> 0xFFF59E0B.toInt(); else -> col.muted }
            row.icon(R.id.i_check, if (t.completed) R.drawable.wg_ic_check_done else R.drawable.wg_ic_circle, if (t.completed) col.success else col.accent)
            row.setContentDescription(R.id.i_check, if (t.completed) "Mark ${t.title} not done" else "Complete ${t.title}")
            row.setViewVisibility(R.id.i_dot, View.VISIBLE)
            row.setInt(R.id.i_dot, "setColorFilter", pColor)
            row.text(R.id.i_title, t.title, if (t.completed) col.muted else col.onSurface)
            val meta = listOfNotNull(
                if (t.overdue) "Overdue · ${t.dueDate.format(DateTimeFormatter.ofPattern("d MMM"))}" else null,
                t.priority.name.lowercase().replaceFirstChar { it.uppercase() } + " priority",
                if (t.kind.academic) t.kind.label else null
            ).joinToString(" · ")
            if (!compact) row.text(R.id.i_meta, meta, if (t.overdue) col.danger else col.muted) else row.hide(R.id.i_meta)
            t.dueMinutes?.takeIf { !t.completed }?.let { row.text(R.id.i_end, formatMinutes(it), if (t.overdue) col.danger else col.muted) } ?: row.hide(R.id.i_end)
            row.setOnClickPendingIntent(R.id.i_check, action(WidgetActionReceiver.ACTION_TOGGLE_TASK, t.id))
            row.setOnClickPendingIntent(R.id.i_body, open("task/${t.id}"))
            return row
        }

        fun RemoteViews.rows(items: List<RemoteViews>, max: Int, @Suppress("UNUSED_PARAMETER") moreHint: Int, empty: String?) {
            removeAllViews(R.id.w_rows)
            // When everything doesn't fit, the last slot says how many more there are.
            val shown = if (items.size > max) (max - 1).coerceAtLeast(1) else max
            val more = items.size - minOf(items.size, shown)
            items.take(shown).forEach { addView(R.id.w_rows, it) }
            if (items.isEmpty() && empty != null) text(R.id.w_empty, empty, col.muted) else hide(R.id.w_empty)
            if (more > 0) {
                val r = RemoteViews(context.packageName, R.layout.widget_item)
                r.hide(R.id.i_check); r.hide(R.id.i_meta); r.hide(R.id.i_end)
                r.text(R.id.i_title, "+$more more", col.muted)
                addView(R.id.w_rows, r)
            }
        }

        fun rowsFor(heightDp: Int, used: Int) = ((heightDp - used) / 40).coerceIn(1, 8)

        // ------------------------------------------------------------ dashboard

        fun dashSmall(d: WidgetData) = views(R.layout.widget_dash_small).apply {
            text(R.id.w_date, d.today.format(DateTimeFormatter.ofPattern("EEE d")).uppercase(), col.accent)
            ring(d.percent / 100f, "${d.percent}%", "today", 92f)
            text(R.id.w_sub, summary(d), col.muted)
            setOnClickPendingIntent(R.id.w_root, open("home"))
        }

        fun dashMedium(d: WidgetData) = views(R.layout.widget_dash_medium).apply {
            text(R.id.w_date, d.today.format(dateFormat).uppercase(), col.accent)
            ring(d.percent / 100f, "${d.percent}%", if (d.day.total == 0) "free day" else "${d.day.done}/${d.day.total} done", 96f)
            tile(1, "${d.habitsDone}/${d.habitsDue}", "Habits")
            tile(2, "${d.tasksDoneToday}/${d.tasksDoneToday + d.tasksLeft}", if (d.overdue > 0) "Tasks · ${d.overdue} late" else "Tasks", if (d.overdue > 0) col.danger else col.onSurface)
            tile(3, formatDuration(d.studyToday).ifBlank { "0m" }, if (d.studyGoal > 0) "of ${formatDuration(d.studyGoal)} study" else "Study today")
            tile(4, "${d.bestStreak} 🔥", "Best streak")
            setOnClickPendingIntent(R.id.w_root, open("home"))
        }

        fun dashLarge(d: WidgetData, heightDp: Int) = views(R.layout.widget_dash_large).apply {
            header(this, d, when {
                d.day.total == 0 -> "Today"
                d.percent == 100 -> "Perfect day 🎉"
                d.percent >= 50 -> "Keep going"
                else -> "Let's get started"
            })
            ring(d.percent / 100f, "${d.percent}%", summary(d).take(18), 118f)
            tile(1, "${d.habitsDone}/${d.habitsDue}", "Habits done")
            tile(2, "${d.tasksLeft}", if (d.overdue > 0) "Left · ${d.overdue} late" else "Tasks left", if (d.overdue > 0) col.danger else col.onSurface)
            tile(3, formatDuration(d.studyToday).ifBlank { "0m" }, "Studied")
            tile(4, "${d.bestStreak} 🔥", "Best streak")
            if (cfg.showStudy && d.studyGoal > 0) {
                setViewVisibility(R.id.w_goal, View.VISIBLE)
                text(R.id.w_goal_label, "Daily study goal")
                text(R.id.w_goal_value, "${formatDuration(d.studyToday).ifBlank { "0m" }} / ${formatDuration(d.studyGoal)}", col.muted)
                setImageViewBitmap(R.id.w_goal_bar, progressBar(d.studyPercent))
            } else hide(R.id.w_goal)
            val next = d.habits.filter { !it.done && !it.skipped }.map { habitRow(it) } + d.tasks.filter { !it.completed }.map { taskRow(it) }
            val max = if (compact) 0 else rowsFor(heightDp, if (cfg.showStudy && d.studyGoal > 0) 330 else 300)
            if (max == 0 || next.isEmpty()) {
                hide(R.id.w_section)
                rows(emptyList(), 0, 0, if (d.hasAnyData) (if (d.day.total > 0) "Everything for today is done 🎉" else "Nothing due today") else "Tap Task or Open to add your first habit or task")
            } else {
                text(R.id.w_section, "UP NEXT", col.muted)
                rows(next, max, next.size - max, null)
            }
            button(1, "Task", R.drawable.wg_ic_add, open("task-new"), false)
            button(2, if (d.timer != null) "Studying" else "Study", R.drawable.wg_ic_play, open("study"), false)
            button(3, "Open", R.drawable.wg_ic_open, open("home"), true)
        }

        /** A rounded horizontal progress bar as a bitmap. */
        fun progressBar(percent: Int): android.graphics.Bitmap {
            val dm = context.resources.displayMetrics
            val w = (300 * dm.density).toInt().coerceAtMost(900); val h = (8 * dm.density).toInt().coerceAtLeast(2)
            val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(b)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.color = col.track; cv.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), h / 2f, h / 2f, p)
            if (percent > 0) { p.color = col.accent; cv.drawRoundRect(0f, 0f, maxOf(w * percent / 100f, h.toFloat()), h.toFloat(), h / 2f, h / 2f, p) }
            return b
        }

        // ------------------------------------------------------------ habits

        fun habits(d: WidgetData, heightDp: Int) = views(R.layout.widget_list).apply {
            text(R.id.w_title, "Habits")
            val pct = if (d.habitsDue == 0) 0 else d.habitsDone * 100 / d.habitsDue
            text(R.id.w_sub, when {
                d.habits.isEmpty() -> "None due today"
                d.habitsLeft == 0 -> "All ${d.habitsDue} done 🎉"
                else -> "${d.habitsDone} of ${d.habitsDue} done · ${d.habitsLeft} left"
            }, col.muted)
            ring(pct / 100f, "$pct%", null, 44f)
            if (cfg.showStreak && d.bestStreak > 0) {
                text(R.id.w_chip, "🔥 ${d.bestStreak}", col.accent)
            } else hide(R.id.w_chip)
            val max = rowsFor(heightDp, 130)
            rows(d.habits.map { habitRow(it) }, max, d.habits.size - max,
                if (cfg.habitIds.isNotEmpty()) "None of the chosen habits are due today" else "No habits due today. Tap Add to create one.")
            button(1, "Add", R.drawable.wg_ic_add, open("habit-new"), false)
            button(2, "Open", R.drawable.wg_ic_open, open("habits"), true)
            setOnClickPendingIntent(R.id.w_title, open("habits"))
        }

        // ------------------------------------------------------------ study

        fun study(d: WidgetData, heightDp: Int) = views(R.layout.widget_study).apply {
            val goal = d.studyGoal
            ring(if (goal > 0) d.studyToday / goal.toFloat() else (if (d.studyToday > 0) 1f else 0f),
                formatDuration(d.studyToday).ifBlank { "0m" }, if (goal > 0) "${d.studyPercent}%" else "today", 96f)
            text(R.id.w_title, "STUDY", col.accent)
            text(R.id.w_big, when {
                goal == 0 -> "No daily goal"
                d.studyRemaining == 0 -> "Goal reached 🎉"
                else -> "${formatDuration(d.studyRemaining)} to go"
            })
            text(R.id.w_sub, listOfNotNull(
                if (goal > 0) "Goal ${formatDuration(goal)}" else "Set a goal in Settings",
                if (cfg.showStreak) "🔥 ${d.studyStreak} day streak" else null
            ).joinToString(" · "), col.muted)
            val t = d.timer
            if (t != null) {
                setViewVisibility(R.id.w_timer_row, View.VISIBLE)
                text(R.id.w_timer_label, when { t.onBreak -> "Break · ${t.subject}"; t.paused -> "Paused · ${t.subject}"; else -> "● ${t.subject}" }, if (t.paused) col.muted else col.accent)
                setViewVisibility(R.id.w_chrono, View.VISIBLE)
                setChronometer(R.id.w_chrono, SystemClock.elapsedRealtime() - t.focusMs, null, !t.paused && !t.onBreak)
                setTextColor(R.id.w_chrono, col.onSurface)
            } else if (d.defaultSubject != null) {
                setViewVisibility(R.id.w_timer_row, View.VISIBLE)
                text(R.id.w_timer_label, "Next: ${d.defaultSubject}", col.muted)
                hide(R.id.w_chrono)
            } else hide(R.id.w_timer_row)
            val max = if (compact) 0 else rowsFor(heightDp, 220)
            if (max > 0 && d.studyTasks.isNotEmpty()) {
                text(R.id.w_section, "STUDY TASKS", col.muted)
                rows(d.studyTasks.map { taskRow(it) }, max, d.studyTasks.size - max, null)
            } else { hide(R.id.w_section); rows(emptyList(), 0, 0, null) }
            when {
                t == null -> button(1, "Start", R.drawable.wg_ic_play, action(WidgetActionReceiver.ACTION_TIMER_START), true)
                t.paused -> button(1, "Resume", R.drawable.wg_ic_play, action(WidgetActionReceiver.ACTION_TIMER_PAUSE), true)
                else -> button(1, "Pause", R.drawable.wg_ic_pause, action(WidgetActionReceiver.ACTION_TIMER_PAUSE), true)
            }
            if (t != null) button(2, "Stop", R.drawable.wg_ic_stop, action(WidgetActionReceiver.ACTION_TIMER_STOP), false) else hide(R.id.w_btn2)
            button(3, "Open", R.drawable.wg_ic_open, open("study"), false)
        }

        // ------------------------------------------------------------ tasks

        fun tasks(d: WidgetData, heightDp: Int) = views(R.layout.widget_list).apply {
            text(R.id.w_title, "Tasks")
            val total = d.tasksDoneToday + d.tasksLeft
            text(R.id.w_sub, when {
                total == 0 -> "Nothing due today"
                d.tasksLeft == 0 -> "All done 🎉"
                else -> "${d.tasksLeft} left · ${d.tasksDoneToday} done"
            }, col.muted)
            ring(if (total == 0) 0f else d.tasksDoneToday / total.toFloat(), "${d.tasksDoneToday}/$total", null, 44f)
            if (d.overdue > 0) text(R.id.w_chip, "${d.overdue} overdue", col.danger) else hide(R.id.w_chip)
            val list = if (compact) d.tasks.filter { !it.completed } else d.tasks
            val max = rowsFor(heightDp, 130)
            rows(list.map { taskRow(it) }, max, list.size - max, "No tasks for today. Tap Add to create one.")
            button(1, "Add", R.drawable.wg_ic_add, open("task-new"), false)
            button(2, "Open", R.drawable.wg_ic_open, open("tasks"), true)
            setOnClickPendingIntent(R.id.w_title, open("tasks"))
        }

        // ------------------------------------------------------------ statistics

        fun stats(d: WidgetData, widthDp: Int) = views(R.layout.widget_stats).apply {
            header(this, d, "Productivity")
            text(R.id.w_big, d.day.score?.let { "$it%" } ?: "–")
            text(R.id.w_big_label, "Today", col.muted)
            text(R.id.w_week, d.weekPercent?.let { "$it%" } ?: "–")
            val trendColor = when (d.trend) { "up" -> col.success; "down" -> col.danger; else -> col.muted }
            setImageViewBitmap(R.id.w_trend, WidgetArt.trendArrow(context, 20f, d.trend, trendColor))
            setViewVisibility(R.id.w_trend, if (d.trend == null) View.GONE else View.VISIBLE)
            text(R.id.w_week_label, when (d.trend) {
                "up" -> "This week · up from ${d.lastWeekPercent}%"
                "down" -> "This week · down from ${d.lastWeekPercent}%"
                "same" -> "This week · steady"
                else -> "This week"
            }, col.muted)
            setImageViewBitmap(R.id.w_chart, WidgetArt.bars(context, (widthDp - 28).toFloat().coerceAtLeast(120f), 56f, d.last7, col.accent, col.track))
            text(R.id.w_chart_label, "Daily score, last 7 days (today on the right)", col.muted)
            tile(1, "${d.bestStreak} 🔥", "Best streak")
            tile(2, formatDuration(d.studyWeek).ifBlank { "0m" }, "Study this week")
            tile(3, d.habitRateWeek?.let { "$it%" } ?: "–", "Habit rate (7 days)")
            tile(4, "${d.overdue}", "Overdue tasks", if (d.overdue > 0) col.danger else col.onSurface)
            setOnClickPendingIntent(R.id.w_root, open("analytics"))
        }
    }
}
