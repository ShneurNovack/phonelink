package com.phonelink.app.feature.alarm

import android.content.Context
import org.json.JSONArray

/** Persists Phone Link's alarms. */
object AlarmStore {
    private const val FILE = "phonelink_alarms"
    private const val KEY = "alarms"
    private const val SEQ = "seq"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun all(ctx: Context): MutableList<Alarm> {
        val arr = JSONArray(sp(ctx).getString(KEY, "[]"))
        val out = ArrayList<Alarm>(arr.length())
        for (i in 0 until arr.length()) out.add(Alarm.fromJson(arr.getJSONObject(i)))
        out.sortWith(compareBy({ it.hour }, { it.minute }))
        return out
    }

    fun get(ctx: Context, id: Int): Alarm? = all(ctx).firstOrNull { it.id == id }

    fun save(ctx: Context, list: List<Alarm>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        sp(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    fun nextId(ctx: Context): Int {
        val next = sp(ctx).getInt(SEQ, 1)
        sp(ctx).edit().putInt(SEQ, next + 1).apply()
        return next
    }

    fun upsert(ctx: Context, alarm: Alarm) {
        val list = all(ctx)
        val idx = list.indexOfFirst { it.id == alarm.id }
        if (idx >= 0) list[idx] = alarm else list.add(alarm)
        save(ctx, list)
    }

    fun delete(ctx: Context, id: Int) {
        save(ctx, all(ctx).filter { it.id != id })
    }
}
