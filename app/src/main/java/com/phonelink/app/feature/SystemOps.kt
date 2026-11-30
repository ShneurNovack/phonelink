package com.phonelink.app.feature

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import org.json.JSONArray
import org.json.JSONObject

/** Misc system reads and controls. */
object SystemOps {

    fun listApps(ctx: Context, onlyLaunchable: Boolean): JSONObject {
        val pm = ctx.packageManager
        val arr = JSONArray()
        if (onlyLaunchable) {
            val main = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            for (ri in pm.queryIntentActivities(main, 0)) {
                arr.put(JSONObject()
                    .put("label", ri.loadLabel(pm).toString())
                    .put("package", ri.activityInfo.packageName))
            }
        } else {
            for (ai in pm.getInstalledApplications(0)) {
                arr.put(JSONObject()
                    .put("label", pm.getApplicationLabel(ai).toString())
                    .put("package", ai.packageName))
            }
        }
        return JSONObject().put("count", arr.length()).put("apps", arr)
    }

    fun setClipboard(ctx: Context, text: String): JSONObject {
        val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("Phone Link", text))
        return JSONObject().put("clipboardSet", true)
    }

    fun getClipboard(ctx: Context): JSONObject {
        val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cb.primaryClip
        if (clip == null || clip.itemCount == 0)
            return JSONObject().put("text", "").put("note", "clipboard empty or not readable in background")
        return JSONObject().put("text", clip.getItemAt(0).coerceToText(ctx).toString())
    }

    fun setDnd(ctx: Context, mode: String): JSONObject {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted)
            return JSONObject().put("error", "Do Not Disturb access not granted")
        val filter = when (mode.lowercase()) {
            "off", "all" -> NotificationManager.INTERRUPTION_FILTER_ALL
            "priority", "priority_only" -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            "alarms", "alarms_only" -> NotificationManager.INTERRUPTION_FILTER_ALARMS
            "none", "total_silence" -> NotificationManager.INTERRUPTION_FILTER_NONE
            else -> return JSONObject().put("error", "mode must be off/priority/alarms/none")
        }
        nm.setInterruptionFilter(filter)
        return JSONObject().put("dnd", mode)
    }

    fun setRinger(ctx: Context, mode: String): JSONObject {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val m = when (mode.lowercase()) {
            "normal" -> AudioManager.RINGER_MODE_NORMAL
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "silent" -> AudioManager.RINGER_MODE_SILENT
            else -> return JSONObject().put("error", "mode must be normal/vibrate/silent")
        }
        return try { am.ringerMode = m; JSONObject().put("ringer", mode) }
        catch (e: Exception) { JSONObject().put("error", "needs Do Not Disturb access: ${e.message}") }
    }
}
