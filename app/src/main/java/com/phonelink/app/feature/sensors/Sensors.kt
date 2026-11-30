package com.phonelink.app.feature.sensors

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.os.Process
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object Sensors {

    @SuppressLint("MissingPermission")
    fun bluetooth(ctx: Context): JSONObject {
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter ?: return JSONObject().put("error", "no bluetooth")
        if (!adapter.isEnabled) return JSONObject().put("enabled", false)
        val arr = JSONArray()
        try {
            for (d in adapter.bondedDevices) {
                val connected = try {
                    val m = d.javaClass.getMethod("isConnected")
                    m.invoke(d) as Boolean
                } catch (e: Exception) { false }
                arr.put(JSONObject().put("name", d.name ?: "").put("address", d.address).put("connected", connected))
            }
        } catch (e: Exception) { return JSONObject().put("error", e.message) }
        return JSONObject().put("enabled", true).put("devices", arr)
    }

    fun screenTime(ctx: Context): JSONObject {
        if (!usageAllowed(ctx)) return JSONObject().put("error", "usage access not granted")
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now)
            ?: return JSONObject().put("error", "no usage data")
        val byPkg = HashMap<String, Long>()
        for (s in stats) if (s.totalTimeInForeground > 0)
            byPkg[s.packageName] = (byPkg[s.packageName] ?: 0) + s.totalTimeInForeground
        val pm = ctx.packageManager
        val top = byPkg.entries.sortedByDescending { it.value }.take(15)
        val arr = JSONArray()
        var total = 0L
        for ((pkg, ms) in top) {
            total += ms
            val label = try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
            arr.put(JSONObject().put("app", label).put("package", pkg).put("minutes", ms / 60000))
        }
        return JSONObject().put("totalMinutes", byPkg.values.sum() / 60000).put("apps", arr)
    }

    private fun usageAllowed(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    @SuppressLint("MissingPermission")
    fun location(ctx: Context): JSONObject {
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        val latch = CountDownLatch(1)
        var loc: Location? = null
        try {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc = it; latch.countDown() }
                .addOnFailureListener { latch.countDown() }
        } catch (e: Exception) { return JSONObject().put("error", e.message) }
        latch.await(12, TimeUnit.SECONDS)
        if (loc == null) {
            // fall back to last known
            val l2 = CountDownLatch(1)
            try {
                client.lastLocation.addOnSuccessListener { loc = it; l2.countDown() }
                    .addOnFailureListener { l2.countDown() }
                l2.await(4, TimeUnit.SECONDS)
            } catch (e: Exception) {}
        }
        val l = loc ?: return JSONObject().put("error", "no location fix")
        val o = JSONObject()
            .put("lat", l.latitude).put("lng", l.longitude)
            .put("accuracyM", l.accuracy.toInt())
            .put("time", l.time)
            .put("mapUrl", "https://maps.google.com/?q=${l.latitude},${l.longitude}")
        try {
            val addr = Geocoder(ctx, Locale.US).getFromLocation(l.latitude, l.longitude, 1)
            if (!addr.isNullOrEmpty()) o.put("address", addr[0].getAddressLine(0))
        } catch (e: Exception) {}
        return o
    }
}
