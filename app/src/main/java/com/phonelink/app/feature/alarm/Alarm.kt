package com.phonelink.app.feature.alarm

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** One alarm owned by Phone Link (not the Google Clock app). */
data class Alarm(
    val id: Int,
    var hour: Int,
    var minute: Int,
    var label: String = "",
    var enabled: Boolean = true,
    var days: Set<Int> = emptySet(),   // Calendar.SUNDAY..SATURDAY (1..7); empty = one-time
    var vibrate: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("hour", hour).put("minute", minute)
        .put("label", label).put("enabled", enabled).put("vibrate", vibrate)
        .put("days", JSONArray(days.toList()))
        .put("time", String.format("%02d:%02d", hour, minute))
        .put("repeat", dayNames())

    fun dayNames(): String {
        if (days.isEmpty()) return "once"
        val names = mapOf(1 to "Sun", 2 to "Mon", 3 to "Tue", 4 to "Wed", 5 to "Thu", 6 to "Fri", 7 to "Sat")
        if (days.size == 7) return "every day"
        if (days == setOf(2, 3, 4, 5, 6)) return "weekdays"
        if (days == setOf(1, 7)) return "weekends"
        return (1..7).filter { it in days }.joinToString(", ") { names[it]!! }
    }

    /** Next fire time in epoch millis from [now], honoring repeat days. */
    fun nextTrigger(now: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (days.isEmpty()) {
            if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }
        for (i in 0..7) {
            val c = cal.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, i)
            if (c.get(Calendar.DAY_OF_WEEK) in days && c.timeInMillis > now) return c.timeInMillis
        }
        return cal.timeInMillis
    }

    companion object {
        fun fromJson(o: JSONObject): Alarm {
            val days = HashSet<Int>()
            o.optJSONArray("days")?.let { for (i in 0 until it.length()) days.add(it.getInt(i)) }
            return Alarm(
                id = o.getInt("id"),
                hour = o.getInt("hour"),
                minute = o.getInt("minute"),
                label = o.optString("label"),
                enabled = o.optBoolean("enabled", true),
                days = days,
                vibrate = o.optBoolean("vibrate", true)
            )
        }
    }
}
