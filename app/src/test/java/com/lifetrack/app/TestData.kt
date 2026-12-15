package com.lifetrack.app

import com.lifetrack.app.data.db.Frequency
import com.lifetrack.app.data.db.HabitEntity
import com.lifetrack.app.data.db.HabitLogEntity
import com.lifetrack.app.data.db.LogStatus
import java.time.LocalDate

fun habit(
    id: Long = 1,
    start: LocalDate = LocalDate.of(2026, 1, 1),
    frequency: Frequency = Frequency.DAILY,
    mask: Int = HabitEntity.ALL_DAYS_MASK,
    interval: Int = 1,
    anchor: LocalDate = start
) = HabitEntity(id = id, name = "H$id", frequency = frequency, daysOfWeekMask = mask, intervalDays = interval, startDate = start, scheduleAnchor = anchor)

fun log(date: LocalDate, status: LogStatus, habitId: Long = 1) = HabitLogEntity(habitId, date, status)

fun d(s: String): LocalDate = LocalDate.parse(s)
