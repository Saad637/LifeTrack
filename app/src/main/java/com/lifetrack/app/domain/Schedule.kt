package com.lifetrack.app.domain

import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

object Schedule {

    fun maskHas(mask: Int, day: DayOfWeek): Boolean = mask and (1 shl (day.value - 1)) != 0

    fun maskOf(days: Collection<DayOfWeek>): Int = days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }

    fun daysOf(mask: Int): List<DayOfWeek> = DayOfWeek.entries.filter { maskHas(mask, it) }

    /**
     * True if the habit's schedule puts an occurrence on [date]. Ignores the habit's state
     * (paused/archived); callers decide whether inactive habits count.
     */
    fun isScheduled(habit: HabitEntity, date: LocalDate): Boolean {
        if (date.isBefore(habit.startDate)) return false
        return when (habit.frequency) {
            Frequency.DAILY -> true
            Frequency.WEEKDAYS -> maskHas(habit.daysOfWeekMask, date.dayOfWeek)
            Frequency.INTERVAL -> {
                val interval = habit.intervalDays.coerceAtLeast(1)
                val diff = ChronoUnit.DAYS.between(habit.scheduleAnchor, date)
                Math.floorMod(diff, interval.toLong()) == 0L
            }
        }
    }

    /** Next date on or after [from] when the habit is scheduled, or null if none within a year. */
    fun nextScheduledDate(habit: HabitEntity, from: LocalDate): LocalDate? {
        var d = if (from.isBefore(habit.startDate)) habit.startDate else from
        repeat(370) {
            if (isScheduled(habit, d)) return d
            d = d.plusDays(1)
        }
        return null
    }

    fun describe(habit: HabitEntity): String = when (habit.frequency) {
        Frequency.DAILY -> "Every day"
        Frequency.WEEKDAYS -> {
            val days = daysOf(habit.daysOfWeekMask)
            when {
                days.size == 7 -> "Every day"
                days == listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY) -> "Weekdays"
                days == listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> "Weekends"
                else -> days.joinToString(", ") { it.shortName() }
            }
        }
        Frequency.INTERVAL -> if (habit.intervalDays <= 1) "Every day" else "Every ${habit.intervalDays} days"
    }
}

fun DayOfWeek.shortName(): String = name.take(3).lowercase().replaceFirstChar { it.uppercase() }
