package com.phonelink.app.feature.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fires when an alarm goes off: shows the ring screen and reschedules repeats. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getIntExtra(AlarmScheduler.EXTRA_ID, -1) ?: -1
        if (id < 0) return
        val alarm = AlarmStore.get(context, id) ?: return

        val ring = Intent(context, AlarmRingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(AlarmScheduler.EXTRA_ID, id)
        context.startActivity(ring)

        if (alarm.days.isEmpty()) {
            // one-time: turn it off after firing
            alarm.enabled = false
            AlarmStore.upsert(context, alarm)
        } else {
            AlarmScheduler.schedule(context, alarm) // next occurrence
        }
    }
}
