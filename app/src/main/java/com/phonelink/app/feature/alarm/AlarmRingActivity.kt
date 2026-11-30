package com.phonelink.app.feature.alarm

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.phonelink.app.R
import java.util.Calendar

/** Full-screen screen that rings when a Phone Link alarm fires. */
class AlarmRingActivity : AppCompatActivity() {

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_ring)

        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)
        val alarm = if (id >= 0) AlarmStore.get(this, id) else null
        findViewById<TextView>(R.id.ringTime).text =
            alarm?.let { String.format("%02d:%02d", it.hour, it.minute) }
                ?: Calendar.getInstance().let { String.format("%02d:%02d", it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE)) }
        findViewById<TextView>(R.id.ringLabel).text =
            alarm?.label?.ifBlank { "Alarm" } ?: "Alarm"

        startRinging(alarm?.vibrate ?: true)

        findViewById<android.view.View>(R.id.dismissBtn).setOnClickListener { stopAndFinish() }
        findViewById<android.view.View>(R.id.snoozeBtn).setOnClickListener {
            alarm?.let { snooze(it) }
            stopAndFinish()
        }
    }

    private fun startRinging(vibrate: Boolean) {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            setDataSource(this@AlarmRingActivity, uri)
            isLooping = true
            prepare(); start()
        }
        if (vibrate) {
            vibrator = (getSystemService(VIBRATOR_SERVICE) as Vibrator).also {
                it.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0))
            }
        }
    }

    private fun snooze(alarm: Alarm) {
        // schedule a one-off 9 minutes out without disturbing the saved alarm
        val snoozeAlarm = alarm.copy(id = 900000 + alarm.id, days = emptySet())
        val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, 9) }
        snoozeAlarm.hour = cal.get(Calendar.HOUR_OF_DAY)
        snoozeAlarm.minute = cal.get(Calendar.MINUTE)
        AlarmStore.upsert(this, snoozeAlarm)
        AlarmScheduler.schedule(this, snoozeAlarm)
    }

    private fun stopAndFinish() {
        runCatching { player?.stop(); player?.release() }
        player = null
        vibrator?.cancel()
        finish()
    }

    override fun onDestroy() {
        stopAndFinish()
        super.onDestroy()
    }
}
