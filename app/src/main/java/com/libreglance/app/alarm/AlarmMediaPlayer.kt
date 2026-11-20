package com.libreglance.app.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AlarmType

/**
 * Plays exact configurable vibration (e.g. 10s) and alarm sound (e.g. 5s for LOW, 0s for HIGH)
 * on the Android phone independently of Android's fixed notification channel chime.
 */
object AlarmMediaPlayer {
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var activeRingtone: Ringtone? = null
    private var activeVibrator: Vibrator? = null
    private var stopSoundRunnable: Runnable? = null
    private var stopVibrateRunnable: Runnable? = null

    fun durationsFor(alarmType: AlarmType, thresholds: AlarmThresholds): Pair<Int, Int> {
        return when (alarmType) {
            AlarmType.VERY_LOW, AlarmType.LOW, AlarmType.FALLING_FAST ->
                thresholds.lowVibrateSeconds.coerceIn(0, 30) to thresholds.lowSoundSeconds.coerceIn(0, 30)
            AlarmType.VERY_HIGH, AlarmType.HIGH, AlarmType.RISING_FAST ->
                thresholds.highVibrateSeconds.coerceIn(0, 30) to thresholds.highSoundSeconds.coerceIn(0, 30)
            AlarmType.STALE ->
                thresholds.lowVibrateSeconds.coerceIn(0, 30) to thresholds.lowSoundSeconds.coerceIn(0, 30)
            AlarmType.NONE -> 0 to 0
        }
    }

    @Synchronized
    fun playForAlarm(context: Context, alarmType: AlarmType, thresholds: AlarmThresholds) {
        stop()
        val (vibrateSec, soundSec) = durationsFor(alarmType, thresholds)
        val appCtx = context.applicationContext

        if (vibrateSec > 0) {
            startVibration(appCtx, vibrateSec)
        }
        if (soundSec > 0) {
            startSound(appCtx, soundSec)
        }
    }

    @Synchronized
    fun stop() {
        stopSoundRunnable?.let { mainHandler.removeCallbacks(it) }
        stopVibrateRunnable?.let { mainHandler.removeCallbacks(it) }
        stopSoundRunnable = null
        stopVibrateRunnable = null

        try {
            activeRingtone?.stop()
        } catch (_: Exception) {
        }
        activeRingtone = null

        try {
            activeVibrator?.cancel()
        } catch (_: Exception) {
        }
        activeVibrator = null
    }

    private fun startVibration(context: Context, seconds: Int) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vibrator.hasVibrator()) return
            activeVibrator = vibrator

            // Strong rhythmic pattern: 700ms vibrate + 300ms pause = 1s per cycle, repeated for exact `seconds`
            val pattern = LongArray(seconds * 2 + 1)
            pattern[0] = 0L
            for (i in 0 until seconds) {
                pattern[i * 2 + 1] = 700L
                pattern[i * 2 + 2] = 300L
            }

            val effect = VibrationEffect.createWaveform(pattern, -1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = android.os.VibrationAttributes.Builder()
                    .setUsage(android.os.VibrationAttributes.USAGE_ALARM)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttrs)
            }

            val stopTask = Runnable {
                synchronized(this@AlarmMediaPlayer) {
                    try {
                        activeVibrator?.cancel()
                    } catch (_: Exception) {
                    }
                    activeVibrator = null
                }
            }
            stopVibrateRunnable = stopTask
            mainHandler.postDelayed(stopTask, seconds * 1000L + 200L)
        } catch (_: Exception) {
        }
    }

    private fun startSound(context: Context, seconds: Int) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val ringtone = RingtoneManager.getRingtone(context, uri) ?: return
            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone.isLooping = true
            }
            activeRingtone = ringtone
            ringtone.play()

            val stopTask = Runnable {
                synchronized(this@AlarmMediaPlayer) {
                    try {
                        activeRingtone?.stop()
                    } catch (_: Exception) {
                    }
                    activeRingtone = null
                }
            }
            stopSoundRunnable = stopTask
            mainHandler.postDelayed(stopTask, seconds * 1000L)
        } catch (_: Exception) {
        }
    }
}
