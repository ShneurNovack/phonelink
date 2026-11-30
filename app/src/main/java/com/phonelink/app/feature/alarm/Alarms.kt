package com.phonelink.app.feature.alarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Dispatcher-facing alarm operations. */
object Alarms {

    fun list(ctx: Context): JSONObject {
        val arr = JSONArray()
        AlarmStore.all(ctx).forEach { arr.put(it.toJson()) }
        return JSONObject().put("alarms", arr)
    }

    fun add(ctx: Context, p: JSONObject): JSONObject {
        val a = Alarm(
            id = AlarmStore.nextId(ctx),
            hour = p.getInt("hour"),
            minute = p.getInt("minute"),
            label = p.optString("label"),
            enabled = p.optBoolean("enabled", true),
            days = parseDays(p.opt("days")),
            vibrate = p.optBoolean("vibrate", true)
        )
        AlarmStore.upsert(ctx, a)
        AlarmScheduler.schedule(ctx, a)
        return JSONObject().put("added", a.toJson())
    }

    fun update(ctx: Context, p: JSONObject): JSONObject {
        val id = p.getInt("id")
        val a = AlarmStore.get(ctx, id) ?: return JSONObject().put("error", "no alarm $id")
        if (p.has("hour")) a.hour = p.getInt("hour")
        if (p.has("minute")) a.minute = p.getInt("minute")
        if (p.has("label")) a.label = p.getString("label")
        if (p.has("enabled")) a.enabled = p.getBoolean("enabled")
        if (p.has("vibrate")) a.vibrate = p.getBoolean("vibrate")
        if (p.has("days")) a.days = parseDays(p.get("days"))
        AlarmStore.upsert(ctx, a)
        AlarmScheduler.schedule(ctx, a)
        return JSONObject().put("updated", a.toJson())
    }

    fun delete(ctx: Context, id: Int): JSONObject {
        AlarmScheduler.cancel(ctx, id)
        AlarmStore.delete(ctx, id)
        return JSONObject().put("deleted", id)
    }

    fun toggle(ctx: Context, id: Int, enabled: Boolean): JSONObject {
        val a = AlarmStore.get(ctx, id) ?: return JSONObject().put("error", "no alarm $id")
        a.enabled = enabled
        AlarmStore.upsert(ctx, a)
        AlarmScheduler.schedule(ctx, a)
        return JSONObject().put("alarm", a.toJson())
    }

    /** Accepts [1,2,3] (Calendar day numbers) or ["mon","tue"] or "weekdays"/"daily". */
    private fun parseDays(raw: Any?): Set<Int> {
        if (raw == null) return emptySet()
        val map = mapOf(
            "sun" to 1, "mon" to 2, "tue" to 3, "wed" to 4, "thu" to 5, "fri" to 6, "sat" to 7
        )
        if (raw is String) {
            return when (raw.lowercase()) {
                "daily", "everyday", "every day" -> (1..7).toSet()
                "weekdays" -> setOf(2, 3, 4, 5, 6)
                "weekends" -> setOf(1, 7)
                "once", "" -> emptySet()
                else -> raw.split(",").mapNotNull { map[it.trim().lowercase().take(3)] }.toSet()
            }
        }
        if (raw is JSONArray) {
            val out = HashSet<Int>()
            for (i in 0 until raw.length()) {
                val v = raw.get(i)
                if (v is Int) out.add(v)
                else if (v is String) map[v.trim().lowercase().take(3)]?.let { out.add(it) }
            }
            return out
        }
        return emptySet()
    }
}
