package com.phonelink.app.feature.media

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** Access to the phone's photo/video library (MediaStore) and shared files. */
object MediaFiles {

    fun listMedia(ctx: Context, type: String, limit: Int, query: String?): JSONObject {
        val uri = when (type.lowercase()) {
            "video", "videos" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val proj = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED
        )
        var sel: String? = null; var args: Array<String>? = null
        if (!query.isNullOrBlank()) {
            sel = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            args = arrayOf("%$query%", "%$query%")
        }
        val sort = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
        val out = JSONArray()
        ctx.contentResolver.query(uri, proj, sel, args, sort)?.use { c ->
            var n = 0
            while (c.moveToNext() && n < limit.coerceIn(1, 200)) {
                out.put(JSONObject()
                    .put("id", c.getLong(0))
                    .put("name", c.getString(1) ?: "")
                    .put("path", (c.getString(2) ?: "") + (c.getString(1) ?: ""))
                    .put("sizeMb", String.format("%.1f", c.getLong(3) / 1_000_000.0).toDouble())
                    .put("date", c.getLong(4) * 1000))
                n++
            }
        }
        return JSONObject().put("type", type).put("items", out)
    }

    /** Returns a downscaled JPEG of a photo (by MediaStore id) so Rory can see it. */
    fun viewPhoto(ctx: Context, id: Long, maxWidth: Int): JSONObject {
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        return try {
            val input = ctx.contentResolver.openInputStream(uri) ?: return JSONObject().put("error", "cannot open")
            var bmp = BitmapFactory.decodeStream(input)
            input.close()
            if (bmp == null) return JSONObject().put("error", "decode failed")
            if (bmp.width > maxWidth) {
                val h = bmp.height * maxWidth / bmp.width
                bmp = Bitmap.createScaledBitmap(bmp, maxWidth, h, true)
            }
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 60, bos)
            JSONObject().put("image", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP))
                .put("mime", "image/jpeg").put("w", bmp.width).put("h", bmp.height)
        } catch (e: Exception) { JSONObject().put("error", e.message) }
    }

    /** Lists a directory in shared storage (needs All-files access). */
    fun listDir(path: String?): JSONObject {
        val dir = if (path.isNullOrBlank()) Environment.getExternalStorageDirectory() else File(path)
        if (!dir.exists()) return JSONObject().put("error", "no such path: ${dir.path}")
        if (!dir.isDirectory) return JSONObject().put("error", "not a directory")
        val entries = dir.listFiles() ?: return JSONObject().put("error", "cannot list (grant All files access)")
        val out = JSONArray()
        for (f in entries.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))) {
            out.put(JSONObject().put("name", f.name).put("dir", f.isDirectory)
                .put("sizeMb", if (f.isFile) String.format("%.2f", f.length() / 1_000_000.0).toDouble() else 0)
                .put("path", f.absolutePath))
        }
        return JSONObject().put("path", dir.absolutePath).put("entries", out)
    }
}
