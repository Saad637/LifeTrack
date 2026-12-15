package com.lifetrack.app.domain

import com.lifetrack.app.data.db.StudySessionEntity
import com.lifetrack.app.data.db.TaskEntity
import com.lifetrack.app.data.db.TrackerEntity
import com.lifetrack.app.data.db.TrackerEntryEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt

fun LocalDate.weekStart(first: DayOfWeek = DayOfWeek.MONDAY): LocalDate = with(TemporalAdjusters.previousOrSame(first))

/** Parses the week-start setting. */
fun weekStartDay(setting: String): DayOfWeek = runCatching { DayOfWeek.valueOf(setting) }.getOrDefault(DayOfWeek.MONDAY)

object StudyStats {
    fun minutesBetween(sessions: List<StudySessionEntity>, from: LocalDate, to: LocalDate, courseId: Long? = null) =
        sessions.filter { !it.date.isBefore(from) && !it.date.isAfter(to) && (courseId == null || it.courseId == courseId) }.sumOf { it.minutes }

    /** Minutes studied in each of the last [weeks] weeks (Monday-Sunday), oldest first. */
    fun weekly(sessions: List<StudySessionEntity>, today: LocalDate, weeks: Int = 8, courseId: Long? = null): List<Pair<LocalDate, Int>> {
        val thisWeek = today.weekStart()
        return (weeks - 1 downTo 0).map { w ->
            val start = thisWeek.minusWeeks(w.toLong())
            start to minutesBetween(sessions, start, start.plusDays(6), courseId)
        }
    }

    /** Minutes per day of the current week, Monday first. */
    fun thisWeekByDay(sessions: List<StudySessionEntity>, today: LocalDate, courseId: Long? = null): List<Int> {
        val start = today.weekStart()
        return (0..6).map { d -> minutesBetween(sessions, start.plusDays(d.toLong()), start.plusDays(d.toLong()), courseId) }
    }

    /** Average percentage across graded items, or null when nothing is graded. */
    fun averageScore(items: List<TaskEntity>): Int? {
        val graded = items.filter { it.score != null && it.maxScore != null && it.maxScore > 0 }
        if (graded.isEmpty()) return null
        return (graded.sumOf { it.score!! / it.maxScore!! } / graded.size * 100).roundToInt()
    }

    /** Consecutive days (ending today or yesterday) with any study time. */
    fun streak(sessions: List<StudySessionEntity>, today: LocalDate): Int {
        val days = sessions.filter { it.minutes > 0 }.map { it.date }.toSet()
        var d = if (today in days) today else today.minusDays(1)
        var n = 0
        while (d in days) { n++; d = d.minusDays(1) }
        return n
    }
}




data class TrackerSummary(
    val current: Double?,
    val start: Double?,
    val change: Double?,
    /** 0..100 progress towards the target, or null when there is no target. */
    val progress: Int?,
    val entries: Int
)

object TrackerStats {
    fun summary(t: TrackerEntity, entries: List<TrackerEntryEntity>): TrackerSummary {
        val list = entries.filter { it.trackerId == t.id }.sortedWith(compareBy({ it.date }, { it.createdAt }))
        if (list.isEmpty()) return TrackerSummary(null, null, null, if (t.target != null) 0 else null, 0)
        if (t.cumulative) {
            val total = list.sumOf { it.value }
            val p = t.target?.takeIf { it > 0 }?.let { ((total / it) * 100).roundToInt().coerceIn(0, 100) }
            return TrackerSummary(total, 0.0, total, p, list.size)
        }
        val start = list.first().value
        val cur = list.last().value
        val target = t.target
        val p = when {
            target == null -> null
            cur == target -> 100
            t.higherIsBetter && cur >= target -> 100
            !t.higherIsBetter && cur <= target -> 100
            start == target -> 0
            else -> (((cur - start) / (target - start)) * 100).roundToInt().coerceIn(0, 100)
        }
        return TrackerSummary(cur, start, cur - start, p, list.size)
    }

    /** Value series for a chart: running total for cumulative trackers, last value per day otherwise. */
    fun series(t: TrackerEntity, entries: List<TrackerEntryEntity>): List<Pair<LocalDate, Double>> {
        val list = entries.filter { it.trackerId == t.id }.sortedWith(compareBy({ it.date }, { it.createdAt }))
        return if (t.cumulative) {
            var run = 0.0
            list.groupBy { it.date }.map { (d, l) -> run += l.sumOf { it.value }; d to run }
        } else list.groupBy { it.date }.map { (d, l) -> d to l.last().value }
    }

    fun format(v: Double): String = if (abs(v - v.roundToInt()) < 0.005) v.roundToInt().toString() else "%.1f".format(v)
}
