package com.lifetrack.app.domain

import org.json.JSONObject

enum class TimerPhase { FOCUS, SHORT_BREAK, LONG_BREAK }

/** Pomodoro lengths in milliseconds. */
data class PomodoroConfig(val focusMs: Long, val shortMs: Long, val longMs: Long, val longEvery: Int) {
    companion object {
        fun minutes(focus: Int, short: Int, long: Int, every: Int) =
            PomodoroConfig(focus * 60_000L, short * 60_000L, long * 60_000L, every.coerceAtLeast(1))
    }
}

/**
 * State of the running study timer. It is a pure value saved to settings, so it survives the app
 * being closed. Counting rules:
 *  - Only time in the FOCUS phase while running counts as study time.
 *  - Paused time counts as nothing.
 *  - Break time is tracked separately and is never added to study time.
 *
 * Elapsed time is computed from timestamps, so nothing needs to tick in the background.
 */
data class StudyTimerState(
    val startedAt: Long,
    val courseId: Long? = null,
    val topicId: Long? = null,
    val taskId: Long? = null,
    val pomodoro: Boolean = false,
    val phase: TimerPhase = TimerPhase.FOCUS,
    /** Start of the current running segment, or null while paused. */
    val segmentStart: Long? = startedAt,
    /** Focus and break time already banked from earlier segments. */
    val focusMs: Long = 0,
    val breakMs: Long = 0,
    /** Focus time in the current Pomodoro block (resets after each break) / time in the current break. */
    val phaseMs: Long = 0,
    val pomodoros: Int = 0
) {
    val paused: Boolean get() = segmentStart == null
    val onBreak: Boolean get() = phase != TimerPhase.FOCUS

    private fun running(now: Long) = segmentStart?.let { (now - it).coerceAtLeast(0) } ?: 0

    fun focusAt(now: Long): Long = focusMs + if (phase == TimerPhase.FOCUS) running(now) else 0
    fun breakAt(now: Long): Long = breakMs + if (phase != TimerPhase.FOCUS) running(now) else 0
    fun phaseElapsed(now: Long): Long = phaseMs + running(now)

    private fun bank(now: Long): StudyTimerState {
        val r = running(now)
        return if (phase == TimerPhase.FOCUS) copy(focusMs = focusMs + r, phaseMs = phaseMs + r, segmentStart = segmentStart?.let { now })
        else copy(breakMs = breakMs + r, phaseMs = phaseMs + r, segmentStart = segmentStart?.let { now })
    }

    fun pause(now: Long): StudyTimerState = if (paused) this else bank(now).copy(segmentStart = null)
    fun resume(now: Long): StudyTimerState = if (!paused) this else copy(segmentStart = now)

    /** Starts a break by hand (also without Pomodoro). */
    fun startBreak(now: Long, long: Boolean = false): StudyTimerState =
        if (onBreak) this else bank(now).copy(phase = if (long) TimerPhase.LONG_BREAK else TimerPhase.SHORT_BREAK, phaseMs = 0, segmentStart = now)

    /** Ends a break early and goes back to focus. */
    fun endBreak(now: Long): StudyTimerState =
        if (!onBreak) this else bank(now).copy(phase = TimerPhase.FOCUS, phaseMs = 0, segmentStart = now)

    /** Length of the current phase, or null when it is open-ended (no Pomodoro). */
    fun phaseLength(cfg: PomodoroConfig): Long? = if (!pomodoro) null else when (phase) {
        TimerPhase.FOCUS -> cfg.focusMs
        TimerPhase.SHORT_BREAK -> cfg.shortMs
        TimerPhase.LONG_BREAK -> cfg.longMs
    }

    /** Time at which the current phase ends, or null when paused / open-ended. */
    fun phaseEndsAt(cfg: PomodoroConfig): Long? {
        val len = phaseLength(cfg) ?: return null
        val s = segmentStart ?: return null
        return s + (len - phaseMs).coerceAtLeast(0)
    }

    /**
     * Applies Pomodoro phase changes that happened up to [now], at the exact boundary times: focus →
     * break after the focus length (counting one pomodoro), break → focus after the break length.
     * Without Pomodoro, a manual break that has no length simply continues.
     */
    fun normalize(now: Long, cfg: PomodoroConfig): StudyTimerState {
        var s = this
        var guard = 0
        while (guard++ < 1000) {
            val end = s.phaseEndsAt(cfg) ?: return s
            if (end > now) return s
            s = s.bank(end)
            s = if (s.phase == TimerPhase.FOCUS) {
                val n = s.pomodoros + 1
                s.copy(pomodoros = n, phase = if (n % cfg.longEvery == 0) TimerPhase.LONG_BREAK else TimerPhase.SHORT_BREAK, phaseMs = 0, segmentStart = end)
            } else s.copy(phase = TimerPhase.FOCUS, phaseMs = 0, segmentStart = end)
        }
        return s
    }

    fun toJson(): String = JSONObject().apply {
        put("startedAt", startedAt)
        courseId?.let { put("courseId", it) }
        topicId?.let { put("topicId", it) }
        taskId?.let { put("taskId", it) }
        put("pomodoro", pomodoro)
        put("phase", phase.name)
        segmentStart?.let { put("segmentStart", it) }
        put("focusMs", focusMs)
        put("breakMs", breakMs)
        put("phaseMs", phaseMs)
        put("pomodoros", pomodoros)
    }.toString()

    companion object {
        fun fromJson(json: String): StudyTimerState? = runCatching {
            val o = JSONObject(json)
            StudyTimerState(
                startedAt = o.getLong("startedAt"),
                courseId = o.optLong("courseId", 0).takeIf { it > 0 },
                topicId = o.optLong("topicId", 0).takeIf { it > 0 },
                taskId = o.optLong("taskId", 0).takeIf { it > 0 },
                pomodoro = o.optBoolean("pomodoro"),
                phase = runCatching { TimerPhase.valueOf(o.optString("phase")) }.getOrDefault(TimerPhase.FOCUS),
                segmentStart = if (o.has("segmentStart")) o.getLong("segmentStart") else null,
                focusMs = o.optLong("focusMs"),
                breakMs = o.optLong("breakMs"),
                phaseMs = o.optLong("phaseMs"),
                pomodoros = o.optInt("pomodoros")
            )
        }.getOrNull()
    }
}
