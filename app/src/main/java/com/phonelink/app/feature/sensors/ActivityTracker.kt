package com.phonelink.app.feature.sensors

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityRecognitionResult
import com.google.android.gms.location.DetectedActivity
import org.json.JSONObject

/** Caches the phone's current motion activity (still / walking / in-vehicle / ...). */
object ActivityTracker {
    const val ACTION = "com.phonelink.app.ACTIVITY_UPDATE"
    @Volatile private var label: String = "unknown"
    @Volatile private var confidence: Int = 0
    @Volatile private var at: Long = 0

    private fun pi(ctx: Context): PendingIntent {
        val i = Intent(ctx, ActivityReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(ctx, 77, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    }

    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        try { ActivityRecognition.getClient(ctx).requestActivityUpdates(30_000L, pi(ctx)) } catch (e: Exception) {}
    }

    fun current(): JSONObject =
        JSONObject().put("activity", label).put("confidence", confidence).put("since", at)

    fun update(a: DetectedActivity) {
        label = when (a.type) {
            DetectedActivity.STILL -> "still"
            DetectedActivity.WALKING -> "walking"
            DetectedActivity.RUNNING -> "running"
            DetectedActivity.ON_BICYCLE -> "cycling"
            DetectedActivity.IN_VEHICLE -> "driving"
            DetectedActivity.ON_FOOT -> "on_foot"
            DetectedActivity.TILTING -> "tilting"
            else -> "unknown"
        }
        confidence = a.confidence
        at = System.currentTimeMillis()
    }
}

class ActivityReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || !ActivityRecognitionResult.hasResult(intent)) return
        ActivityRecognitionResult.extractResult(intent)?.mostProbableActivity?.let {
            ActivityTracker.update(it)
        }
    }
}
