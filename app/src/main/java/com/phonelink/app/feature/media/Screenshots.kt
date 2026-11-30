package com.phonelink.app.feature.media

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import com.phonelink.app.feature.ocr.Ocr
import org.json.JSONArray
import org.json.JSONObject

/**
 * Watches for new screenshots, OCRs each one on-device, and keeps a searchable log
 * so Rory has a running memory of everything the owner screenshots.
 */
object Screenshots {
    private const val FILE = "phonelink_screenshots"
    private const val KEY = "shots"
    private const val MAX = 300
    private var observer: ContentObserver? = null
    private var thread: HandlerThread? = null
    @Volatile private var lastId: Long = -1

    fun start(ctx: Context) {
        if (observer != null) return
        val t = HandlerThread("shot-watch").also { it.start() }
        thread = t
        lastId = newestId(ctx)
        val obs = object : ContentObserver(Handler(t.looper)) {
            override fun onChange(selfChange: Boolean, uri: Uri?) { scan(ctx) }
        }
        ctx.contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs)
        observer = obs
    }

    private fun newestId(ctx: Context): Long {
        query(ctx, 1).firstOrNull()?.let { return it.id }
        return -1
    }

    /** Returns list of (id, uri, relativePath, displayName, dateMs). */
    private fun query(ctx: Context, limit: Int): List<Quad> {
        val out = ArrayList<Quad>()
        val proj = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_ADDED
        )
        val sel = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("%Screenshots%")
        val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, sel, args, sort)
            ?.use { c ->
                var n = 0
                while (c.moveToNext() && n < limit) {
                    val id = c.getLong(0)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    out.add(Quad(id, uri, c.getString(1) ?: "", c.getLong(3) * 1000))
                    n++
                }
            }
        return out
    }

    data class Quad(val id: Long, val uri: Uri, val name: String, val dateMs: Long)

    private fun scan(ctx: Context) {
        val newest = query(ctx, 5)
        for (q in newest.reversed()) {
            if (q.id <= lastId) continue
            val text = try { Ocr.fromUri(ctx, q.uri) } catch (e: Exception) { "" }
            record(ctx, q, text)
            if (q.id > lastId) lastId = q.id
        }
    }

    private fun record(ctx: Context, q: Quad, text: String) {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val arr = JSONArray(sp.getString(KEY, "[]"))
        val o = JSONObject()
            .put("id", q.id).put("name", q.name).put("date", q.dateMs)
            .put("uri", q.uri.toString()).put("text", text)
        val out = JSONArray().put(o)
        for (i in 0 until minOf(arr.length(), MAX - 1)) out.put(arr.get(i))
        sp.edit().putString(KEY, out.toString()).apply()
    }

    fun list(ctx: Context, limit: Int): JSONObject {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val arr = JSONArray(sp.getString(KEY, "[]"))
        val out = JSONArray()
        for (i in 0 until minOf(arr.length(), limit)) {
            val o = arr.getJSONObject(i)
            out.put(JSONObject().put("id", o.getLong("id")).put("name", o.optString("name"))
                .put("date", o.optLong("date"))
                .put("preview", o.optString("text").take(140)))
        }
        return JSONObject().put("screenshots", out)
    }

    fun read(ctx: Context, id: Long): JSONObject {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val arr = JSONArray(sp.getString(KEY, "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (id <= 0 || o.getLong("id") == id)
                return JSONObject().put("name", o.optString("name")).put("date", o.optLong("date"))
                    .put("text", o.optString("text"))
        }
        return JSONObject().put("error", "no screenshot found")
    }

    fun search(ctx: Context, q: String): JSONObject {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val arr = JSONArray(sp.getString(KEY, "[]"))
        val out = JSONArray()
        val ql = q.lowercase()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("text").lowercase().contains(ql) || o.optString("name").lowercase().contains(ql)) {
                out.put(JSONObject().put("id", o.getLong("id")).put("date", o.optLong("date"))
                    .put("snippet", snippet(o.optString("text"), ql)))
            }
        }
        return JSONObject().put("matches", out)
    }

    private fun snippet(text: String, q: String): String {
        val idx = text.lowercase().indexOf(q)
        if (idx < 0) return text.take(140)
        val start = (idx - 40).coerceAtLeast(0)
        val end = (idx + 100).coerceAtMost(text.length)
        return (if (start > 0) "..." else "") + text.substring(start, end) + (if (end < text.length) "..." else "")
    }
}
