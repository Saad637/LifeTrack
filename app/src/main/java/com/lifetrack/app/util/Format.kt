package com.lifetrack.app.util

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    val ampm = if (h < 12) "AM" else "PM"
    val h12 = when (val x = h % 12) { 0 -> 12; else -> x }
    return "%d:%02d %s".format(h12, m, ampm)
}

private val fullDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy")
private val shortDate = DateTimeFormatter.ofPattern("EEE, d MMM")
private val shortDateYear = DateTimeFormatter.ofPattern("d MMM yyyy")

fun LocalDate.fullLabel(): String = format(fullDate)
fun LocalDate.shortLabel(): String = format(shortDate)
fun LocalDate.shortLabelYear(): String = format(shortDateYear)

fun LocalDate.relativeLabel(today: LocalDate): String = when (this) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    today.minusDays(1) -> "Yesterday"
    else -> if (year == today.year) shortLabel() else shortDateYear.format(this)
}

fun java.time.DayOfWeek.narrow(): String = getDisplayName(TextStyle.NARROW, Locale.getDefault())
fun java.time.Month.short(): String = getDisplayName(TextStyle.SHORT, Locale.getDefault())

/** 95 -> "1h 35m", 40 -> "40m", 0 -> "0m". */
fun formatDuration(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}m"
        m == 0 -> "${h}h"
        else -> "${h}h ${m}m"
    }
}

/** Seconds -> "1:05:09" or "5:09". */
fun formatClock(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** 82.5 -> "82.5", 80.0 -> "80". */
fun formatNumber(v: Double): String = com.lifetrack.app.domain.TrackerStats.format(v)
