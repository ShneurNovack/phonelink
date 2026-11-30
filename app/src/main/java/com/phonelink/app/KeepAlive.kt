package com.phonelink.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.phonelink.app.util.Prefs

/**
 * Watchdog: a self-rescheduling alarm that restarts the link service if it ever dies
 * (process killed, swiped from recents, Doze). Belt-and-suspenders on top of START_STICKY.
 */
object KeepAlive {
    private const val INTERVAL_MS = 15 * 60 * 1000L
    const val ACTION = "com.phonelink.app.KEEPALIVE"

    private fun pi(ctx: Context): PendingIntent {
        val i = Intent(ctx, KeepAliveReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(ctx, 55, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val next = System.currentTimeMillis() + INTERVAL_MS
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi(ctx))
        } catch (e: Exception) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi(ctx))
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pi(ctx))
    }
}

class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (Prefs.enabled(context) && Prefs.isConfigured(context)) {
            PhoneLinkService.start(context)   // no-op if already running; revives it if not
        }
        KeepAlive.schedule(context)           // reschedule the next check
    }
}
