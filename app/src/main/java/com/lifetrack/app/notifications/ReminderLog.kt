package com.lifetrack.app.notifications

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * A short on-device history of the last reminders that fired: when each was due, when Android
 * actually delivered it, and what LifeTrack did with it. Shown in Settings so a late or missing
 * reminder can be traced to its cause (phone killed the app, notifications blocked, etc.).
 */
object ReminderLog {
    private const val PREFS = "reminder_log"
    private const val KEY = "events"
    private const val MAX = 40

    data class Event(val title: String, val dueAt: Long, val firedAt: Long, val outcome: String) {
        /** Minutes late (0 when on time or unknown). */
        val lateMinutes: Long get() = if (dueAt <= 0) 0 else ((firedAt - dueAt) / 60_000).coerceAtLeast(0)
    }

    @Synchronized
    fun record(context: Context, title: String, dueAt: Long, firedAt: Long, outcome: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
        val out = JSONArray()
        out.put(JSONObject().put("t", title).put("d", dueAt).put("f", firedAt).put("o", outcome))
        for (i in 0 until minOf(arr.length(), MAX - 1)) out.put(arr.get(i))
        prefs.edit().putString(KEY, out.toString()).apply()
    }

    fun events(context: Context): List<Event> {
        val arr = runCatching { JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            runCatching { arr.getJSONObject(i).let { Event(it.getString("t"), it.optLong("d"), it.getLong("f"), it.getString("o")) } }.getOrNull()
        }
    }

    fun clear(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
}
