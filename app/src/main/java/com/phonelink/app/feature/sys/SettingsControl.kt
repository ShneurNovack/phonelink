package com.phonelink.app.feature.sys

import android.content.Context
import android.provider.Settings
import org.json.JSONObject

/**
 * Reads and writes any Android setting. Secure/Global writes need WRITE_SECURE_SETTINGS
 * (granted once via ADB). Things no setting covers (wifi/airplane/dark mode) go through
 * ShizukuShell when available.
 */
object SettingsControl {

    fun get(ctx: Context, namespace: String, key: String): JSONObject {
        val cr = ctx.contentResolver
        val v = try {
            when (namespace.lowercase()) {
                "global" -> Settings.Global.getString(cr, key)
                "system" -> Settings.System.getString(cr, key)
                else -> Settings.Secure.getString(cr, key)
            }
        } catch (e: Exception) { null }
        return JSONObject().put("namespace", namespace).put("key", key).put("value", v ?: JSONObject.NULL)
    }

    fun put(ctx: Context, namespace: String, key: String, value: String): JSONObject {
        val cr = ctx.contentResolver
        return try {
            val ok = when (namespace.lowercase()) {
                "global" -> Settings.Global.putString(cr, key, value)
                "system" -> Settings.System.putString(cr, key, value)
                else -> Settings.Secure.putString(cr, key, value)
            }
            if (ok) JSONObject().put("set", true).put("key", key).put("value", value)
            else JSONObject().put("error", "write refused (need WRITE_SECURE_SETTINGS grant via ADB)")
        } catch (e: Exception) {
            JSONObject().put("error", "write failed: ${e.message} (grant WRITE_SECURE_SETTINGS via ADB)")
        }
    }

    /** Convenience toggles that need shell; routed through Shizuku. */
    fun quickToggle(name: String, on: Boolean): JSONObject {
        val cmd = when (name.lowercase()) {
            "wifi" -> "svc wifi ${if (on) "enable" else "disable"}"
            "data", "mobiledata" -> "svc data ${if (on) "enable" else "disable"}"
            "bluetooth" -> "svc bluetooth ${if (on) "enable" else "disable"}"
            "airplane" -> "cmd connectivity airplane-mode ${if (on) "enable" else "disable"}"
            "darkmode", "dark" -> "cmd uimode night ${if (on) "yes" else "no"}"
            "nfc" -> "svc nfc ${if (on) "enable" else "disable"}"
            else -> return JSONObject().put("error", "unknown toggle: $name")
        }
        val r = ShizukuShell.exec(cmd)
        return if (r.has("error")) r else JSONObject().put("toggled", name).put("on", on)
    }
}
