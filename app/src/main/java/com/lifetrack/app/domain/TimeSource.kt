package com.lifetrack.app.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Single source of "now" so date logic follows the device's current timezone and is testable. */
interface TimeSource {
    fun zone(): ZoneId = ZoneId.systemDefault()
    fun now(): LocalDateTime = LocalDateTime.now(zone())
    fun today(): LocalDate = now().toLocalDate()
    fun currentMillis(): Long = System.currentTimeMillis()
}

object SystemTimeSource : TimeSource

/** Fixed clock for tests. */
class FixedTimeSource(var dateTime: LocalDateTime, private val zoneId: ZoneId = ZoneId.of("UTC")) : TimeSource {
    override fun zone(): ZoneId = zoneId
    override fun now(): LocalDateTime = dateTime
    override fun currentMillis(): Long = dateTime.atZone(zoneId).toInstant().toEpochMilli()
}
