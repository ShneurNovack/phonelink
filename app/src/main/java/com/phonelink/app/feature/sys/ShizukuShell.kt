package com.phonelink.app.feature.sys

import org.json.JSONObject
import rikka.shizuku.Shizuku

/** Runs shell commands as UID 2000 through Shizuku (no root). */
object ShizukuShell {

    fun available(): Boolean = try { Shizuku.pingBinder() } catch (e: Exception) { false }

    fun granted(): Boolean = try {
        available() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) { false }

    fun requestPermission() {
        try { if (available() && !granted()) Shizuku.requestPermission(4321) } catch (e: Exception) {}
    }

    /** Executes `sh -c <command>` as shell. Returns {out, err, code} or {error}. */
    fun exec(command: String): JSONObject {
        if (!available()) return JSONObject().put("error", "Shizuku not running")
        if (!granted()) { requestPermission(); return JSONObject().put("error", "Shizuku permission not granted yet") }
        return try {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            m.isAccessible = true
            val proc = m.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            val code = proc.waitFor()
            JSONObject().put("out", out.take(4000)).put("err", err.take(1000)).put("code", code)
        } catch (e: Exception) { JSONObject().put("error", "shizuku exec failed: ${e.message}") }
    }
}
