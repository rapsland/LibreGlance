package com.libreglance.app.data

import android.content.Context
import android.content.SharedPreferences
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.AppConfig
import com.libreglance.app.model.AppState
import com.libreglance.app.model.ConnectionState
import com.libreglance.app.model.GlucosePoint
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.PatientInfo
import com.libreglance.app.model.TrendArrow
import com.libreglance.app.model.WatchDisplayStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt
import kotlin.math.sin

class GlucoseStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    @Synchronized
    fun currentState(): AppState = _state.value

    @Synchronized
    fun loadSession(): LibreLinkUpClient.SessionState {
        return LibreLinkUpClient.SessionState(
            token = SecureCrypto.decrypt(prefs.getString(KEY_TOKEN, "").orEmpty()),
            tokenExpireMs = prefs.getLong(KEY_TOKEN_EXPIRE, 0L),
            userId = prefs.getString(KEY_USER_ID, "").orEmpty(),
            region = prefs.getString(KEY_REGION, "").orEmpty(),
            topLevelDomain = prefs.getString(KEY_TLD, "io").orEmpty().ifBlank { "io" },
            apiVersion = prefs.getString(KEY_API_VERSION, LibreLinkUpClient.DEFAULT_VERSION)
                .orEmpty().ifBlank { LibreLinkUpClient.DEFAULT_VERSION }
        )
    }

    @Synchronized
    fun saveSession(session: LibreLinkUpClient.SessionState) {
        prefs.edit()
            .putString(KEY_TOKEN, SecureCrypto.encrypt(session.token))
            .putLong(KEY_TOKEN_EXPIRE, session.tokenExpireMs)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_REGION, session.region)
            .putString(KEY_TLD, session.topLevelDomain)
            .putString(KEY_API_VERSION, session.apiVersion)
            .apply()

        val cur = _state.value
        _state.value = cur.copy(
            config = cur.config.copy(
                region = session.region,
                topLevelDomain = session.topLevelDomain,
                apiVersion = session.apiVersion
            )
        )
    }

    @Synchronized
    fun clearSession() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_TOKEN_EXPIRE)
            .remove(KEY_USER_ID)
            .apply()
    }

    @Synchronized
    fun updateConfig(transform: (AppConfig) -> AppConfig): AppConfig {
        val old = _state.value.config
        val updated = transform(old)
        val credentialsChanged = old.email != updated.email ||
            old.password != updated.password ||
            old.topLevelDomain != updated.topLevelDomain

        prefs.edit().apply {
            putString(KEY_EMAIL, updated.email.trim())
            putString(KEY_PASSWORD, SecureCrypto.encrypt(updated.password))
            putString(KEY_REGION, updated.region.trim())
            putString(KEY_TLD, updated.topLevelDomain.trim().ifEmpty { "io" })
            putString(KEY_API_VERSION, updated.apiVersion.trim().ifEmpty { LibreLinkUpClient.DEFAULT_VERSION })
            putString(KEY_PATIENT_ID, updated.patientId)
            putString(KEY_PATIENT_NAME, updated.patientName)
            putString(KEY_UNIT, updated.unit.name)
            putInt(KEY_POLL_MIN, updated.pollIntervalMinutes.coerceIn(1, 15))
            putBoolean(KEY_SERVICE_ENABLED, updated.serviceEnabled)
            putBoolean(KEY_AUTO_TOU, updated.autoAcceptTou)
            putBoolean(KEY_DEMO_MODE, updated.demoMode)

            val a = updated.alarms
            putBoolean(KEY_ALARM_ENABLED, a.enabled)
            putInt(KEY_ALARM_VERY_LOW, a.veryLowMgDl)
            putInt(KEY_ALARM_LOW, a.lowMgDl)
            putInt(KEY_ALARM_HIGH, a.highMgDl)
            putInt(KEY_ALARM_VERY_HIGH, a.veryHighMgDl)
            putInt(KEY_ALARM_STALE_MIN, a.staleMinutes)
            putBoolean(KEY_ALARM_FAST_TREND, a.fastTrendAlert)
            putInt(KEY_ALARM_REPEAT_MIN, a.repeatMinutes)
            putBoolean(KEY_WATCH_FORWARD, a.watchForwardingEnabled)
            putInt(KEY_WATCH_PERIODIC_MIN, a.periodicWatchPushMinutes)
            putString(KEY_WATCH_STYLE, a.watchDisplayStyle.name)
            putInt(KEY_LOW_VIB_SEC, a.lowVibrateSeconds.coerceIn(0, 30))
            putInt(KEY_LOW_SND_SEC, a.lowSoundSeconds.coerceIn(0, 30))
            putInt(KEY_HIGH_VIB_SEC, a.highVibrateSeconds.coerceIn(0, 30))
            putInt(KEY_HIGH_SND_SEC, a.highSoundSeconds.coerceIn(0, 30))
            putBoolean(KEY_PHONE_ALARM_ENABLED, a.phoneAlarmEnabled)

            if (credentialsChanged) {
                remove(KEY_TOKEN)
                remove(KEY_TOKEN_EXPIRE)
                remove(KEY_USER_ID)
            }
        }.apply()

        _state.value = _state.value.copy(config = updated)
        return updated
    }

    @Synchronized
    fun updateConnectionStatus(state: ConnectionState, message: String) {
        _state.value = _state.value.copy(
            connectionState = state,
            statusMessage = message
        )
    }

    @Synchronized
    fun saveReadingAndHistory(
        reading: GlucoseReading,
        graphPoints: List<GlucosePoint>,
        patients: List<PatientInfo>,
        selectedPatient: PatientInfo?,
        connectionState: ConnectionState,
        statusMessage: String
    ) {
        val cutoff = System.currentTimeMillis() - HISTORY_RETENTION_MS
        val mergedMap = LinkedHashMap<Long, GlucosePoint>()
        for (p in _state.value.history) {
            if (p.timestampMs >= cutoff) mergedMap[p.timestampMs] = p
        }
        for (p in graphPoints) {
            if (p.timestampMs >= cutoff) mergedMap[p.timestampMs] = p
        }
        mergedMap[reading.timestampMs] = GlucosePoint(reading.timestampMs, reading.mgDl)
        val mergedHistory = mergedMap.values.sortedBy { it.timestampMs }.takeLast(360)

        prefs.edit().apply {
            putInt(KEY_LAST_MGDL, reading.mgDl)
            putLong(KEY_LAST_TS, reading.timestampMs)
            putInt(KEY_LAST_TREND, reading.trend.code)
            if (reading.deltaMgDl != null) putInt(KEY_LAST_DELTA, reading.deltaMgDl) else remove(KEY_LAST_DELTA)
            putString(KEY_LAST_SERIAL, reading.sensorSerial)
            putLong(KEY_LAST_SENSOR_START, reading.sensorStartEpochSec)
            putLong(KEY_LAST_SYNC, System.currentTimeMillis())
            putString(KEY_HISTORY_CSV, encodeHistory(mergedHistory))
            if (selectedPatient != null) {
                putString(KEY_PATIENT_ID, selectedPatient.id)
                putString(KEY_PATIENT_NAME, selectedPatient.displayName)
            }
        }.apply()

        val updatedConfig = if (selectedPatient != null) {
            _state.value.config.copy(
                patientId = selectedPatient.id,
                patientName = selectedPatient.displayName
            )
        } else {
            _state.value.config
        }

        _state.value = _state.value.copy(
            config = updatedConfig,
            latestReading = reading,
            history = mergedHistory,
            patients = if (patients.isNotEmpty()) patients else _state.value.patients,
            connectionState = connectionState,
            statusMessage = statusMessage,
            lastSyncMs = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun setSnoozeMinutes(minutes: Int) {
        val until = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        prefs.edit().putLong(KEY_SNOOZE_UNTIL, until).apply()
        _state.value = _state.value.copy(snoozeUntilMs = until)
    }

    @Synchronized
    fun getLastAlarmType(): AlarmType {
        val name = prefs.getString(KEY_LAST_ALARM_TYPE, AlarmType.NONE.name).orEmpty()
        return AlarmType.entries.firstOrNull { it.name == name } ?: AlarmType.NONE
    }

    @Synchronized
    fun getLastAlarmTimeMs(): Long = prefs.getLong(KEY_LAST_ALARM_TIME, 0L)

    @Synchronized
    fun recordAlarmFired(type: AlarmType, nowMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_LAST_ALARM_TYPE, type.name)
            .putLong(KEY_LAST_ALARM_TIME, nowMs)
            .apply()
    }

    @Synchronized
    fun getLastWatchPushMs(): Long = prefs.getLong(KEY_LAST_WATCH_PUSH, 0L)

    @Synchronized
    fun recordWatchPush(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_WATCH_PUSH, nowMs).apply()
    }

    /**
     * Generates realistic FreeStyle Libre 3 demo data so the user can test
     * home screen widgets, status bar icon, and Redmi Watch 5 notifications immediately.
     */
    @Synchronized
    fun loadDemoData(targetMgDl: Int = 116): GlucoseReading {
        val now = System.currentTimeMillis()
        val points = ArrayList<GlucosePoint>()
        for (i in 36 downTo 1) {
            val ts = now - i * 5 * 60_000L
            val wave = (sin(i / 4.5) * 26.0).roundToInt()
            val v = (targetMgDl - 8 + wave).coerceIn(52, 260)
            points.add(GlucosePoint(ts, v))
        }
        val prev = points.last().mgDl
        val delta = targetMgDl - prev
        val trend = when {
            delta <= -6 -> TrendArrow.FALLING_FAST
            delta <= -2 -> TrendArrow.FALLING
            delta >= 6 -> TrendArrow.RISING_FAST
            delta >= 2 -> TrendArrow.RISING
            else -> TrendArrow.STABLE
        }
        val reading = GlucoseReading(
            mgDl = targetMgDl,
            timestampMs = now - 25_000L,
            trend = trend,
            deltaMgDl = delta,
            sensorSerial = "LIBRE3-DEMO",
            sensorStartEpochSec = (now / 1000L) - (5L * 86_400L),
            receivedAtMs = now
        )
        points.add(GlucosePoint(reading.timestampMs, reading.mgDl))
        updateConfig { it.copy(demoMode = true) }
        saveReadingAndHistory(
            reading = reading,
            graphPoints = points,
            patients = listOf(PatientInfo("demo", "Demo-Sensor (Libre 3)")),
            selectedPatient = PatientInfo("demo", "Demo-Sensor (Libre 3)"),
            connectionState = ConnectionState.DEMO,
            statusMessage = "Demo-Modus aktiv (Testdaten)"
        )
        return reading
    }

    private fun loadInitialState(): AppState {
        val unitName = prefs.getString(KEY_UNIT, GlucoseUnit.MG_DL.name)
        val unit = GlucoseUnit.entries.firstOrNull { it.name == unitName } ?: GlucoseUnit.MG_DL
        val config = AppConfig(
            email = prefs.getString(KEY_EMAIL, "").orEmpty(),
            password = SecureCrypto.decrypt(prefs.getString(KEY_PASSWORD, "").orEmpty()),
            region = prefs.getString(KEY_REGION, "").orEmpty(),
            topLevelDomain = prefs.getString(KEY_TLD, "io").orEmpty().ifBlank { "io" },
            apiVersion = prefs.getString(KEY_API_VERSION, LibreLinkUpClient.DEFAULT_VERSION)
                .orEmpty().ifBlank { LibreLinkUpClient.DEFAULT_VERSION },
            patientId = prefs.getString(KEY_PATIENT_ID, "").orEmpty(),
            patientName = prefs.getString(KEY_PATIENT_NAME, "").orEmpty(),
            unit = unit,
            pollIntervalMinutes = prefs.getInt(KEY_POLL_MIN, 1).coerceIn(1, 15),
            serviceEnabled = prefs.getBoolean(KEY_SERVICE_ENABLED, false),
            autoAcceptTou = prefs.getBoolean(KEY_AUTO_TOU, true),
            demoMode = prefs.getBoolean(KEY_DEMO_MODE, false),
            alarms = AlarmThresholds(
                enabled = prefs.getBoolean(KEY_ALARM_ENABLED, true),
                veryLowMgDl = prefs.getInt(KEY_ALARM_VERY_LOW, 55),
                lowMgDl = prefs.getInt(KEY_ALARM_LOW, 70),
                highMgDl = prefs.getInt(KEY_ALARM_HIGH, 180),
                veryHighMgDl = prefs.getInt(KEY_ALARM_VERY_HIGH, 250),
                staleMinutes = prefs.getInt(KEY_ALARM_STALE_MIN, 15),
                fastTrendAlert = prefs.getBoolean(KEY_ALARM_FAST_TREND, false),
                repeatMinutes = prefs.getInt(KEY_ALARM_REPEAT_MIN, 15),
                watchForwardingEnabled = prefs.getBoolean(KEY_WATCH_FORWARD, true),
                periodicWatchPushMinutes = prefs.getInt(KEY_WATCH_PERIODIC_MIN, 0),
                watchDisplayStyle = WatchDisplayStyle.entries.firstOrNull {
                    it.name == prefs.getString(KEY_WATCH_STYLE, WatchDisplayStyle.EMOJI_TILES.name)
                } ?: WatchDisplayStyle.EMOJI_TILES,
                lowVibrateSeconds = prefs.getInt(KEY_LOW_VIB_SEC, 10).coerceIn(0, 30),
                lowSoundSeconds = prefs.getInt(KEY_LOW_SND_SEC, 5).coerceIn(0, 30),
                highVibrateSeconds = prefs.getInt(KEY_HIGH_VIB_SEC, 10).coerceIn(0, 30),
                highSoundSeconds = prefs.getInt(KEY_HIGH_SND_SEC, 0).coerceIn(0, 30),
                phoneAlarmEnabled = prefs.getBoolean(KEY_PHONE_ALARM_ENABLED, false)
            )
        )

        val lastMgDl = prefs.getInt(KEY_LAST_MGDL, -1)
        val lastTs = prefs.getLong(KEY_LAST_TS, 0L)
        val reading = if (lastMgDl > 0 && lastTs > 0L) {
            GlucoseReading(
                mgDl = lastMgDl,
                timestampMs = lastTs,
                trend = TrendArrow.fromCode(prefs.getInt(KEY_LAST_TREND, 0)),
                deltaMgDl = if (prefs.contains(KEY_LAST_DELTA)) prefs.getInt(KEY_LAST_DELTA, 0) else null,
                sensorSerial = prefs.getString(KEY_LAST_SERIAL, "").orEmpty(),
                sensorStartEpochSec = prefs.getLong(KEY_LAST_SENSOR_START, 0L)
            )
        } else null

        val history = decodeHistory(prefs.getString(KEY_HISTORY_CSV, "").orEmpty())
        val connState = when {
            config.demoMode && reading != null -> ConnectionState.DEMO
            reading != null && config.serviceEnabled -> ConnectionState.CONNECTED
            else -> ConnectionState.IDLE
        }
        val msg = when (connState) {
            ConnectionState.DEMO -> "Demo-Modus aktiv"
            ConnectionState.CONNECTED -> "Aktiv"
            else -> "Bitte LibreLinkUp verbinden oder Demo starten"
        }

        return AppState(
            config = config,
            latestReading = reading,
            history = history,
            connectionState = connState,
            statusMessage = msg,
            snoozeUntilMs = prefs.getLong(KEY_SNOOZE_UNTIL, 0L),
            lastSyncMs = prefs.getLong(KEY_LAST_SYNC, 0L)
        )
    }

    private fun encodeHistory(points: List<GlucosePoint>): String {
        return points.joinToString(";") { "${it.timestampMs}:${it.mgDl}" }
    }

    private fun decodeHistory(raw: String): List<GlucosePoint> {
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { entry ->
            val parts = entry.split(":")
            if (parts.size != 2) return@mapNotNull null
            val ts = parts[0].toLongOrNull() ?: return@mapNotNull null
            val v = parts[1].toIntOrNull() ?: return@mapNotNull null
            GlucosePoint(ts, v)
        }.sortedBy { it.timestampMs }
    }

    companion object {
        private const val PREFS_NAME = "libreglance_prefs_v1"
        private const val HISTORY_RETENTION_MS = 6L * 60L * 60L * 1000L

        private const val KEY_EMAIL = "llu_email"
        private const val KEY_PASSWORD = "llu_password_enc"
        private const val KEY_TOKEN = "llu_token_enc"
        private const val KEY_TOKEN_EXPIRE = "llu_token_expire"
        private const val KEY_USER_ID = "llu_user_id"
        private const val KEY_REGION = "llu_region"
        private const val KEY_TLD = "llu_tld"
        private const val KEY_API_VERSION = "llu_version"
        private const val KEY_PATIENT_ID = "llu_patient_id"
        private const val KEY_PATIENT_NAME = "llu_patient_name"
        private const val KEY_UNIT = "glucose_unit"
        private const val KEY_POLL_MIN = "poll_interval_min"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        private const val KEY_AUTO_TOU = "auto_accept_tou"
        private const val KEY_DEMO_MODE = "demo_mode"

        private const val KEY_ALARM_ENABLED = "alarm_enabled"
        private const val KEY_ALARM_VERY_LOW = "alarm_very_low"
        private const val KEY_ALARM_LOW = "alarm_low"
        private const val KEY_ALARM_HIGH = "alarm_high"
        private const val KEY_ALARM_VERY_HIGH = "alarm_very_high"
        private const val KEY_ALARM_STALE_MIN = "alarm_stale_min"
        private const val KEY_ALARM_FAST_TREND = "alarm_fast_trend"
        private const val KEY_ALARM_REPEAT_MIN = "alarm_repeat_min"
        private const val KEY_WATCH_FORWARD = "watch_forward"
        private const val KEY_WATCH_PERIODIC_MIN = "watch_periodic_min"
        private const val KEY_WATCH_STYLE = "watch_display_style"
        private const val KEY_LOW_VIB_SEC = "alarm_low_vib_sec"
        private const val KEY_LOW_SND_SEC = "alarm_low_snd_sec"
        private const val KEY_HIGH_VIB_SEC = "alarm_high_vib_sec"
        private const val KEY_HIGH_SND_SEC = "alarm_high_snd_sec"
        private const val KEY_PHONE_ALARM_ENABLED = "alarm_phone_enabled"

        private const val KEY_LAST_MGDL = "last_mgdl"
        private const val KEY_LAST_TS = "last_ts"
        private const val KEY_LAST_TREND = "last_trend"
        private const val KEY_LAST_DELTA = "last_delta"
        private const val KEY_LAST_SERIAL = "last_serial"
        private const val KEY_LAST_SENSOR_START = "last_sensor_start"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_HISTORY_CSV = "history_csv"
        private const val KEY_SNOOZE_UNTIL = "snooze_until"
        private const val KEY_LAST_ALARM_TYPE = "last_alarm_type"
        private const val KEY_LAST_ALARM_TIME = "last_alarm_time"
        private const val KEY_LAST_WATCH_PUSH = "last_watch_push"
    }
}
