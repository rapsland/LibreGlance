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
 * Coordinates Watch vibration pulse repeats (re-posting fresh BLE notifications every 2.5s
 * so Redmi Watch 5 vibrates for ~10s instead of a single 1s buzz) and optional phone sound/vibration.
 */
object AlarmMediaPlayer {
    const val WATCH_PULSE_INTERVAL_MS = 2500L

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var activeRingtone: Ringtone? = null
    private var activeVibrator: Vibrator? = null
    private var stopSoundRunnable: Runnable? = null
    private var stopVibrateRunnable: Runnable? = null
    private val pendingPulseRunnables = mutableListOf<Runnable>()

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

    /**
     * Calculates how many total notification pulses to send to Redmi Watch 5
     * (1 pulse every 2.5s) to sustain vibration for approximately `vibrateSeconds`.
     */
    fun watchPulseCountFor(vibrateSeconds: Int): Int {
        if (vibrateSeconds <= 2) return 1
        return ((vibrateSeconds + 2) / 2.5).toInt().coerceIn(1, 10)
    }

    @Synchronized
    fun scheduleWatchPulses(
        vibrateSeconds: Int,
        emitPulse: () -> Unit
    ) {
        cancelWatchPulses()
        val totalPulses = watchPulseCountFor(vibrateSeconds)
        // Pulse #1 was already posted immediately; schedule remaining pulses every 2.5s
        for (i in 1 until totalPulses) {
            val task = Runnable {
                emitPulse()
            }
            pendingPulseRunnables.add(task)
            mainHandler.postDelayed(task, i * WATCH_PULSE_INTERVAL_MS)
        }
    }

    @Synchronized
    fun cancelWatchPulses() {
        pendingPulseRunnables.forEach { mainHandler.removeCallbacks(it) }
        pendingPulseRunnables.clear()
    }

    @Synchronized
    fun playForAlarm(context: Context, alarmType: AlarmType, thresholds: AlarmThresholds) {
        stopPhoneMedia()
        if (!thresholds.phoneAlarmEnabled) return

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
        cancelWatchPulses()
        stopPhoneMedia()
    }

    @Synchronized
    private fun stopPhoneMedia() {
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
