package com.libreglance.app.data

import android.content.Context
import android.content.SharedPreferences
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.AppConfig
import com.libreglance.app.model.AppState
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventTemplate
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.ConnectionState
import com.libreglance.app.model.GlucosePoint
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.LibreAccount
import com.libreglance.app.model.PatientInfo
import com.libreglance.app.model.PatientSnapshot
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.ProfilePreset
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
    val logManager: GlucoseLogManager = GlucoseLogManager(context.applicationContext)

    private val _state = MutableStateFlow(loadInitialState().also { initial ->
        backfillLogIfNeeded(initial)
    })
    val state: StateFlow<AppState> = _state.asStateFlow()

    private fun backfillLogIfNeeded(initial: AppState) {
        if (logManager.totalEntryCount() == 0) {
            for ((_, snap) in initial.patientSnapshots) {
                if (snap.latestReading != null || snap.history.isNotEmpty()) {
                    logManager.recordPatientData(snap.patient, snap.latestReading, snap.history)
                }
            }
            if (initial.patientSnapshots.isEmpty() && (initial.latestReading != null || initial.history.isNotEmpty())) {
                val p = PatientInfo(
                    id = initial.config.patientId.ifBlank { "default" },
                    displayName = initial.config.patientName.ifBlank { "Sensor" }
                )
                logManager.recordPatientData(p, initial.latestReading, initial.history)
            }
        }
    }

    @Synchronized
    fun currentState(): AppState = _state.value

    @Synchronized
    fun loadSession(accountId: String = AppConfig.PRIMARY_ACCOUNT_ID): LibreLinkUpClient.SessionState {
        val acc = _state.value.config.effectiveAccounts().firstOrNull { it.id == accountId }
        val prefix = accountKeyPrefix(accountId)
        val hasScoped = prefs.contains("${prefix}tok_enc") || prefs.contains("${prefix}uid") || prefs.contains("${prefix}region")
        if (!hasScoped && accountId == AppConfig.PRIMARY_ACCOUNT_ID) {
            return LibreLinkUpClient.SessionState(
                token = SecureCrypto.decrypt(prefs.getString(KEY_TOKEN, "").orEmpty()),
                tokenExpireMs = prefs.getLong(KEY_TOKEN_EXPIRE, 0L),
                userId = prefs.getString(KEY_USER_ID, "").orEmpty(),
                region = prefs.getString(KEY_REGION, acc?.region.orEmpty()).orEmpty(),
                topLevelDomain = prefs.getString(KEY_TLD, acc?.topLevelDomain ?: "io").orEmpty().ifBlank { "io" },
                apiVersion = prefs.getString(KEY_API_VERSION, acc?.apiVersion ?: LibreLinkUpClient.DEFAULT_VERSION)
                    .orEmpty().ifBlank { LibreLinkUpClient.DEFAULT_VERSION }
            )
        }
        return LibreLinkUpClient.SessionState(
            token = SecureCrypto.decrypt(prefs.getString("${prefix}tok_enc", "").orEmpty()),
            tokenExpireMs = prefs.getLong("${prefix}tok_exp", 0L),
            userId = prefs.getString("${prefix}uid", "").orEmpty(),
            region = prefs.getString("${prefix}region", acc?.region.orEmpty()).orEmpty(),
            topLevelDomain = prefs.getString("${prefix}tld", acc?.topLevelDomain ?: "io").orEmpty().ifBlank { "io" },
            apiVersion = prefs.getString("${prefix}ver", acc?.apiVersion ?: LibreLinkUpClient.DEFAULT_VERSION)
                .orEmpty().ifBlank { LibreLinkUpClient.DEFAULT_VERSION }
        )
    }

    @Synchronized
    fun saveSession(session: LibreLinkUpClient.SessionState, accountId: String = AppConfig.PRIMARY_ACCOUNT_ID) {
        val prefix = accountKeyPrefix(accountId)
        prefs.edit().apply {
            putString("${prefix}tok_enc", SecureCrypto.encrypt(session.token))
            putLong("${prefix}tok_exp", session.tokenExpireMs)
            putString("${prefix}uid", session.userId)
            putString("${prefix}region", session.region)
            putString("${prefix}tld", session.topLevelDomain)
            putString("${prefix}ver", session.apiVersion)
            if (accountId == AppConfig.PRIMARY_ACCOUNT_ID) {
                putString(KEY_TOKEN, SecureCrypto.encrypt(session.token))
                putLong(KEY_TOKEN_EXPIRE, session.tokenExpireMs)
                putString(KEY_USER_ID, session.userId)
                putString(KEY_REGION, session.region)
                putString(KEY_TLD, session.topLevelDomain)
                putString(KEY_API_VERSION, session.apiVersion)
            }
        }.apply()

        val cur = _state.value
        val updatedAccounts = cur.config.accounts.map { acc ->
            if (acc.id == accountId) {
                acc.copy(
                    region = session.region,
                    topLevelDomain = session.topLevelDomain,
                    apiVersion = session.apiVersion
                )
            } else acc
        }
        val firstAcc = updatedAccounts.firstOrNull()
        _state.value = cur.copy(
            config = cur.config.copy(
                accounts = updatedAccounts,
                region = if (firstAcc != null) firstAcc.region else session.region,
                topLevelDomain = if (firstAcc != null) firstAcc.topLevelDomain else session.topLevelDomain,
                apiVersion = if (firstAcc != null) firstAcc.apiVersion else session.apiVersion
            )
        )
    }

    @Synchronized
    fun clearSession(accountId: String? = null) {
        val targets = if (accountId != null) {
            listOf(accountId)
        } else {
            val ids = _state.value.config.effectiveAccounts().map { it.id }.toMutableSet()
            ids.add(AppConfig.PRIMARY_ACCOUNT_ID)
            ids.toList()
        }
        prefs.edit().apply {
            for (id in targets) {
                val prefix = accountKeyPrefix(id)
                remove("${prefix}tok_enc")
                remove("${prefix}tok_exp")
                remove("${prefix}uid")
                if (id == AppConfig.PRIMARY_ACCOUNT_ID) {
                    remove(KEY_TOKEN)
                    remove(KEY_TOKEN_EXPIRE)
                    remove(KEY_USER_ID)
                }
            }
        }.apply()
    }

    @Synchronized
    fun upsertAccount(account: LibreAccount): LibreAccount {
        val cleanId = account.id.trim().ifEmpty { "acc_${System.currentTimeMillis()}" }
        val normalized = account.copy(
            id = cleanId,
            label = account.label.trim(),
            email = account.email.trim(),
            region = account.region.trim().lowercase(),
            topLevelDomain = account.topLevelDomain.trim().lowercase().ifEmpty { "io" },
            apiVersion = account.apiVersion.trim().ifEmpty { LibreLinkUpClient.DEFAULT_VERSION }
        )

        val currentAccounts = _state.value.config.effectiveAccounts().toMutableList()
        val existingIdx = currentAccounts.indexOfFirst { it.id == cleanId }
        val existing = if (existingIdx >= 0) currentAccounts[existingIdx] else null
        val credsChanged = existing == null ||
            existing.email != normalized.email ||
            existing.password != normalized.password ||
            existing.topLevelDomain != normalized.topLevelDomain ||
            existing.region != normalized.region

        if (existingIdx >= 0) {
            currentAccounts[existingIdx] = normalized
        } else {
            currentAccounts.add(normalized)
        }

        if (credsChanged) {
            clearSession(cleanId)
        }

        persistAccounts(currentAccounts)
        val primary = currentAccounts.first()
        updateConfig {
            it.copy(
                accounts = currentAccounts,
                email = primary.email,
                password = primary.password,
                region = primary.region,
                topLevelDomain = primary.topLevelDomain,
                apiVersion = primary.apiVersion,
                autoAcceptTou = primary.autoAcceptTou,
                demoMode = false,
                serviceEnabled = true
            )
        }
        return normalized
    }

    @Synchronized
    fun removeAccount(accountId: String) {
        val currentAccounts = _state.value.config.effectiveAccounts().filterNot { it.id == accountId }
        clearSession(accountId)
        val prefix = accountKeyPrefix(accountId)
        prefs.edit().apply {
            remove("${prefix}label")
            remove("${prefix}email")
            remove("${prefix}pw_enc")
            remove("${prefix}region")
            remove("${prefix}tld")
            remove("${prefix}ver")
            remove("${prefix}tou")
        }.apply()
        persistAccounts(currentAccounts)

        val cur = _state.value
        val remainingPatients = cur.patients.filterNot { it.accountId == accountId }
        val remainingSnapshots = cur.patientSnapshots.filterKeys { pid ->
            remainingPatients.any { it.id == pid }
        }
        val primary = currentAccounts.firstOrNull()
        val nextActivePatient = remainingPatients.firstOrNull { it.id == cur.config.patientId }
            ?: remainingPatients.firstOrNull()
        val nextSnap = nextActivePatient?.let { remainingSnapshots[it.id] }

        prefs.edit().apply {
            putString(KEY_PATIENTS_META, encodePatients(remainingPatients))
            putString(KEY_PATIENT_ID, nextActivePatient?.id.orEmpty())
            putString(KEY_PATIENT_NAME, nextActivePatient?.displayName.orEmpty())
            if (primary == null) {
                putString(KEY_EMAIL, "")
                putString(KEY_PASSWORD, "")
            }
        }.apply()

        val updatedCfg = cur.config.copy(
            accounts = currentAccounts,
            email = primary?.email.orEmpty(),
            password = primary?.password.orEmpty(),
            region = primary?.region.orEmpty(),
            topLevelDomain = primary?.topLevelDomain ?: "io",
            apiVersion = primary?.apiVersion ?: LibreLinkUpClient.DEFAULT_VERSION,
            autoAcceptTou = primary?.autoAcceptTou ?: true,
            patientId = nextActivePatient?.id.orEmpty(),
            patientName = nextActivePatient?.displayName.orEmpty(),
            serviceEnabled = if (currentAccounts.isEmpty()) false else cur.config.serviceEnabled
        )
        _state.value = cur.copy(
            config = updatedCfg,
            patients = remainingPatients,
            patientSnapshots = remainingSnapshots,
            latestReading = nextSnap?.latestReading,
            history = nextSnap?.history.orEmpty(),
            connectionState = if (currentAccounts.isEmpty()) ConnectionState.IDLE else cur.connectionState,
            statusMessage = if (currentAccounts.isEmpty()) "Kein LibreLinkUp-Konto verbunden" else cur.statusMessage
        )
    }

    private fun persistAccounts(accounts: List<LibreAccount>) {
        prefs.edit().apply {
            putString(KEY_ACCOUNT_IDS, accounts.joinToString("\n") { it.id })
            for (acc in accounts) {
                val p = accountKeyPrefix(acc.id)
                putString("${p}label", acc.label)
                putString("${p}email", acc.email)
                putString("${p}pw_enc", SecureCrypto.encrypt(acc.password))
                putString("${p}region", acc.region)
                putString("${p}tld", acc.topLevelDomain)
                putString("${p}ver", acc.apiVersion)
                putBoolean("${p}tou", acc.autoAcceptTou)
            }
        }.apply()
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
            putInt(KEY_CHART_RANGE_HOURS, ChartTimeScale.normalizeRangeHours(updated.chartRangeHours))
            putInt(KEY_WIDGET_CHART_RANGE_HOURS, ChartTimeScale.normalizeWidgetRangeHours(updated.widgetChartRangeHours))
            putInt(KEY_POLL_MIN, updated.pollIntervalMinutes.coerceIn(1, 15))
            putBoolean(KEY_SERVICE_ENABLED, updated.serviceEnabled)
            putBoolean(KEY_AUTO_TOU, updated.autoAcceptTou)
            putBoolean(KEY_DEMO_MODE, updated.demoMode)

            val a = updated.alarms
            putBoolean(KEY_ALARM_ENABLED, a.enabled)
            putBoolean(KEY_ALARM_LOW_ENABLED, a.lowAlarmEnabled)
            putBoolean(KEY_ALARM_HIGH_ENABLED, a.highAlarmEnabled)
            putInt(KEY_ALARM_VERY_LOW, a.veryLowMgDl)
            putInt(KEY_ALARM_LOW, a.lowMgDl)
            putInt(KEY_ALARM_HIGH, a.highMgDl)
            putInt(KEY_ALARM_VERY_HIGH, a.veryHighMgDl)
            putInt(KEY_ALARM_STALE_MIN, a.staleMinutes)
            putBoolean(KEY_ALARM_FAST_TREND, a.fastTrendAlert)
            putInt(KEY_ALARM_REPEAT_MIN, a.repeatMinutes)
            putBoolean(KEY_WATCH_FORWARD, a.watchForwardingEnabled)
            putBoolean(KEY_EXTERNAL_BROADCAST, a.externalBroadcastEnabled)
            putInt(KEY_WATCH_PERIODIC_MIN, a.periodicWatchPushMinutes)
            putBoolean(KEY_MONITOR_ALL_PATIENTS, a.monitorAllPatients)
            putBoolean(KEY_NIGHT_MODE_ENABLED, a.nightModeEnabled)
            putInt(KEY_NIGHT_MODE_START, a.nightModeStartHour.coerceIn(0, 23))
            putInt(KEY_NIGHT_MODE_END, a.nightModeEndHour.coerceIn(0, 23))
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
        statusMessage: String,
        allPatientData: Map<String, Pair<GlucoseReading, List<GlucosePoint>>> = emptyMap()
    ) {
        val now = System.currentTimeMillis()
        val cutoff = now - HISTORY_RETENTION_MS
        val effectivePatients = if (patients.isNotEmpty()) patients else _state.value.patients

        val updatedSnapshots = LinkedHashMap<String, PatientSnapshot>(_state.value.patientSnapshots)

        fun mergeAndSavePatient(
            editor: SharedPreferences.Editor,
            patient: PatientInfo,
            patReading: GlucoseReading,
            patGraphPoints: List<GlucosePoint>
        ): Pair<GlucoseReading, List<GlucosePoint>> {
            val prevHist = updatedSnapshots[patient.id]?.history.orEmpty()
            val mergedMap = LinkedHashMap<Long, GlucosePoint>()
            for (p in prevHist) {
                if (p.timestampMs >= cutoff) mergedMap[p.timestampMs] = p
            }
            for (p in patGraphPoints) {
                if (p.timestampMs >= cutoff) mergedMap[p.timestampMs] = p
            }
            mergedMap[patReading.timestampMs] = GlucosePoint(patReading.timestampMs, patReading.mgDl)
            val merged = mergedMap.values.sortedBy { it.timestampMs }.takeLast(1500)

            val prefix = patientKeyPrefix(patient.id)
            editor.putInt("${prefix}mgdl", patReading.mgDl)
            editor.putLong("${prefix}ts", patReading.timestampMs)
            editor.putInt("${prefix}trend", patReading.trend.code)
            if (patReading.deltaMgDl != null) editor.putInt("${prefix}delta", patReading.deltaMgDl) else editor.remove("${prefix}delta")
            editor.putString("${prefix}serial", patReading.sensorSerial)
            editor.putLong("${prefix}start", patReading.sensorStartEpochSec)
            editor.putLong("${prefix}sync", now)
            editor.putString("${prefix}hist", encodeHistory(merged))

            updatedSnapshots[patient.id] = PatientSnapshot(
                patient = patient,
                latestReading = patReading,
                history = merged,
                lastSyncMs = now
            )
            logManager.recordPatientData(patient, patReading, patGraphPoints)
            return patReading to merged
        }

        val editor = prefs.edit()

        val selectedMergedHistory: List<GlucosePoint>
        if (selectedPatient != null) {
            selectedMergedHistory = mergeAndSavePatient(editor, selectedPatient, reading, graphPoints).second
        } else {
            val mergedMap = LinkedHashMap<Long, GlucosePoint>()
            for (p in _state.value.history) {
                if (p.timestampMs >= cutoff) mergedMap[p.timestampMs] = p
            }
            for (p in graphPoints) {
                if (p.timestampMs >= cutoff) mergedMap[p.timestampMs] = p
            }
            mergedMap[reading.timestampMs] = GlucosePoint(reading.timestampMs, reading.mgDl)
            selectedMergedHistory = mergedMap.values.sortedBy { it.timestampMs }.takeLast(1500)
            val fallbackPatient = PatientInfo(
                id = _state.value.config.patientId.ifBlank { "default" },
                displayName = _state.value.config.patientName.ifBlank { "Sensor" }
            )
            logManager.recordPatientData(fallbackPatient, reading, graphPoints)
        }

        // Save all additional patients fetched in the same sync cycle
        for ((patId, pair) in allPatientData) {
            if (patId == selectedPatient?.id) continue
            val patInfo = effectivePatients.firstOrNull { it.id == patId } ?: continue
            mergeAndSavePatient(editor, patInfo, pair.first, pair.second)
        }

        // Ensure every known patient has at least a metadata entry in snapshots
        for (p in effectivePatients) {
            val existing = updatedSnapshots[p.id]
            if (existing != null) {
                updatedSnapshots[p.id] = existing.copy(patient = p)
            } else {
                updatedSnapshots[p.id] = PatientSnapshot(patient = p)
            }
        }

        editor.apply {
            putInt(KEY_LAST_MGDL, reading.mgDl)
            putLong(KEY_LAST_TS, reading.timestampMs)
            putInt(KEY_LAST_TREND, reading.trend.code)
            if (reading.deltaMgDl != null) putInt(KEY_LAST_DELTA, reading.deltaMgDl) else remove(KEY_LAST_DELTA)
            putString(KEY_LAST_SERIAL, reading.sensorSerial)
            putLong(KEY_LAST_SENSOR_START, reading.sensorStartEpochSec)
            putLong(KEY_LAST_SYNC, now)
            putString(KEY_HISTORY_CSV, encodeHistory(selectedMergedHistory))
            if (effectivePatients.isNotEmpty()) {
                putString(KEY_PATIENTS_META, encodePatients(effectivePatients))
            }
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

        val updatedProfiles = LinkedHashMap<String, PersonProfile>(_state.value.profiles)
        for (p in effectivePatients) {
            val existingProf = updatedProfiles[p.id]
            if (existingProf == null) {
                updatedProfiles[p.id] = PersonProfile(id = p.id, displayName = p.displayName)
            } else if (!existingProf.isCustomCreated && p.displayName.isNotBlank()) {
                updatedProfiles[p.id] = existingProf.copy(displayName = p.displayName)
            }
        }
        persistProfiles(updatedProfiles.values.toList())

        _state.value = _state.value.copy(
            config = updatedConfig,
            latestReading = reading,
            history = selectedMergedHistory,
            patients = effectivePatients,
            patientSnapshots = updatedSnapshots,
            profiles = updatedProfiles,
            connectionState = connectionState,
            statusMessage = statusMessage,
            lastSyncMs = now
        )
    }

    @Synchronized
    fun upsertProfile(profile: PersonProfile) {
        val cur = _state.value
        val updatedProfiles = LinkedHashMap<String, PersonProfile>(cur.profiles)
        updatedProfiles[profile.id] = profile
        persistProfiles(updatedProfiles.values.toList())

        val updatedPatients = cur.patients.toMutableList()
        val patIdx = updatedPatients.indexOfFirst { it.id == profile.id }
        if (patIdx >= 0) {
            updatedPatients[patIdx] = updatedPatients[patIdx].copy(displayName = profile.displayName)
        } else if (profile.isCustomCreated) {
            updatedPatients.add(PatientInfo(id = profile.id, displayName = profile.displayName, accountId = "custom"))
        }

        val updatedSnapshots = LinkedHashMap<String, PatientSnapshot>(cur.patientSnapshots)
        val existingSnap = updatedSnapshots[profile.id]
        if (existingSnap != null) {
            updatedSnapshots[profile.id] = existingSnap.copy(
                patient = existingSnap.patient.copy(displayName = profile.displayName)
            )
        } else if (profile.isCustomCreated) {
            updatedSnapshots[profile.id] = PatientSnapshot(
                patient = PatientInfo(id = profile.id, displayName = profile.displayName, accountId = "custom")
            )
        }

        prefs.edit().putString(KEY_PATIENTS_META, encodePatients(updatedPatients)).apply()
        val updatedCfg = if (cur.config.patientId == profile.id) {
            cur.config.copy(patientName = profile.displayName)
        } else {
            cur.config
        }
        _state.value = cur.copy(
            config = updatedCfg,
            patients = updatedPatients,
            patientSnapshots = updatedSnapshots,
            profiles = updatedProfiles
        )
    }

    @Synchronized
    fun deleteCustomProfile(profileId: String) {
        val cur = _state.value
        val target = cur.profiles[profileId] ?: return
        if (!target.isCustomCreated) return

        val updatedProfiles = LinkedHashMap<String, PersonProfile>(cur.profiles).apply { remove(profileId) }
        val p = profileKeyPrefix(profileId)
        prefs.edit().apply {
            remove("${p}name")
            remove("${p}preset")
            remove("${p}vlow")
            remove("${p}low")
            remove("${p}high")
            remove("${p}vhigh")
            remove("${p}tir")
            remove("${p}gmi")
            remove("${p}notes")
            remove("${p}custom")
        }.apply()
        persistProfiles(updatedProfiles.values.toList())

        val updatedPatients = cur.patients.filterNot { it.id == profileId && it.accountId == "custom" }
        val updatedSnapshots = LinkedHashMap<String, PatientSnapshot>(cur.patientSnapshots).apply {
            if (updatedPatients.none { it.id == profileId }) remove(profileId)
        }
        prefs.edit().putString(KEY_PATIENTS_META, encodePatients(updatedPatients)).apply()
        _state.value = cur.copy(
            patients = updatedPatients,
            patientSnapshots = updatedSnapshots,
            profiles = updatedProfiles
        )
    }

    @Synchronized
    fun upsertCareEvent(event: CareEvent) {
        logManager.upsertCareEvent(event)
        _state.value = _state.value.copy(eventRevision = _state.value.eventRevision + 1)
    }

    @Synchronized
    fun upsertCareEvents(events: List<CareEvent>) {
        if (events.isEmpty()) return
        logManager.upsertCareEvents(events)
        _state.value = _state.value.copy(eventRevision = _state.value.eventRevision + 1)
    }

    @Synchronized
    fun deleteCareEvent(eventId: String) {
        logManager.deleteCareEvent(eventId)
        _state.value = _state.value.copy(eventRevision = _state.value.eventRevision + 1)
    }

    @Synchronized
    fun exportBackupJson(): String {
        val cur = _state.value
        return BackupCodec.encodeBackupJson(
            config = cur.config,
            profiles = cur.profiles.values.toList(),
            events = logManager.getCareEvents(),
            entries = logManager.getAllEntries()
        )
    }

    data class RestoreSummary(
        val success: Boolean,
        val profilesRestored: Int,
        val eventsRestored: Int,
        val entriesRestored: Int,
        val configRestored: Boolean
    )

    @Synchronized
    fun restoreBackupOrCsv(rawText: String): RestoreSummary {
        val cur = _state.value
        val payload = BackupCodec.decodeBackupOrCsv(rawText, cur.config)
            ?: return RestoreSummary(false, 0, 0, 0, false)

        if (payload.config != null) {
            updateConfig { payload.config }
        }
        for (prof in payload.profiles) {
            upsertProfile(prof)
        }
        val (importedEntries, importedEvents) = logManager.importEntriesAndEvents(
            entries = payload.entries,
            events = payload.events
        )
        if (importedEvents > 0 || importedEntries > 0) {
            _state.value = _state.value.copy(eventRevision = _state.value.eventRevision + 1)
        }
        return RestoreSummary(
            success = true,
            profilesRestored = payload.profiles.size,
            eventsRestored = importedEvents,
            entriesRestored = importedEntries,
            configRestored = payload.config != null
        )
    }

    @Synchronized
    fun selectActivePatient(patientId: String) {
        val cur = _state.value
        val target = cur.patients.firstOrNull { it.id == patientId } ?: return
        val snap = cur.patientSnapshots[patientId]
        val updatedConfig = cur.config.copy(
            patientId = target.id,
            patientName = target.displayName
        )
        prefs.edit().apply {
            putString(KEY_PATIENT_ID, target.id)
            putString(KEY_PATIENT_NAME, target.displayName)
            val r = snap?.latestReading
            if (r != null) {
                putInt(KEY_LAST_MGDL, r.mgDl)
                putLong(KEY_LAST_TS, r.timestampMs)
                putInt(KEY_LAST_TREND, r.trend.code)
                if (r.deltaMgDl != null) putInt(KEY_LAST_DELTA, r.deltaMgDl) else remove(KEY_LAST_DELTA)
                putString(KEY_LAST_SERIAL, r.sensorSerial)
                putLong(KEY_LAST_SENSOR_START, r.sensorStartEpochSec)
                putString(KEY_HISTORY_CSV, encodeHistory(snap.history))
            }
        }.apply()

        _state.value = cur.copy(
            config = updatedConfig,
            latestReading = snap?.latestReading ?: cur.latestReading,
            history = snap?.history ?: cur.history
        )
    }

    @Synchronized
    fun setWidgetPatientId(widgetId: Int, patientId: String) {
        val clean = patientId.trim()
        prefs.edit().apply {
            if (clean.isEmpty()) remove("$KEY_WIDGET_PATIENT_PREFIX$widgetId")
            else putString("$KEY_WIDGET_PATIENT_PREFIX$widgetId", clean)
        }.apply()
    }

    @Synchronized
    fun getWidgetPatientId(widgetId: Int): String {
        return prefs.getString("$KEY_WIDGET_PATIENT_PREFIX$widgetId", "").orEmpty()
    }

    @Synchronized
    fun hasWidgetBinding(widgetId: Int): Boolean {
        return prefs.contains("$KEY_WIDGET_PATIENT_PREFIX$widgetId")
    }

    @Synchronized
    fun clearWidgetConfig(widgetId: Int) {
        prefs.edit()
            .remove("$KEY_WIDGET_PATIENT_PREFIX$widgetId")
            .remove("$KEY_WIDGET_RANGE_PREFIX$widgetId")
            .apply()
    }

    @Synchronized
    fun setWidgetChartRangeHours(widgetId: Int, hours: Int) {
        val safe = ChartTimeScale.normalizeWidgetRangeHours(hours)
        prefs.edit().putInt("$KEY_WIDGET_RANGE_PREFIX$widgetId", safe).apply()
    }

    @Synchronized
    fun getWidgetChartRangeHours(widgetId: Int, defaultHours: Int = _state.value.config.widgetChartRangeHours): Int {
        val key = "$KEY_WIDGET_RANGE_PREFIX$widgetId"
        return if (prefs.contains(key)) {
            ChartTimeScale.normalizeWidgetRangeHours(prefs.getInt(key, defaultHours))
        } else {
            ChartTimeScale.normalizeWidgetRangeHours(defaultHours)
        }
    }

    @Synchronized
    fun hasWidgetRangeBinding(widgetId: Int): Boolean {
        return prefs.contains("$KEY_WIDGET_RANGE_PREFIX$widgetId")
    }

    @Synchronized
    fun setPendingPinChartRangeHours(hours: Int?) {
        if (hours == null) {
            prefs.edit().remove(KEY_PENDING_PIN_RANGE).apply()
        } else {
            prefs.edit().putInt(KEY_PENDING_PIN_RANGE, ChartTimeScale.normalizeWidgetRangeHours(hours)).apply()
        }
    }

    @Synchronized
    fun consumePendingPinChartRangeHours(): Int? {
        if (!prefs.contains(KEY_PENDING_PIN_RANGE)) return null
        val value = ChartTimeScale.normalizeWidgetRangeHours(prefs.getInt(KEY_PENDING_PIN_RANGE, 24))
        prefs.edit().remove(KEY_PENDING_PIN_RANGE).apply()
        return value
    }

    @Synchronized
    fun getAllBoundWidgetPatientIds(): Set<String> {
        val result = LinkedHashSet<String>()
        for ((k, v) in prefs.all) {
            if (k.startsWith(KEY_WIDGET_PATIENT_PREFIX)) {
                val id = (v as? String)?.trim().orEmpty()
                if (id.isNotEmpty()) result.add(id)
            }
        }
        return result
    }

    @Synchronized
    fun setPendingPinPatientId(patientId: String?) {
        val clean = patientId?.trim().orEmpty()
        prefs.edit().putString(KEY_PENDING_PIN_PATIENT, clean).apply()
    }

    @Synchronized
    fun consumePendingPinPatientId(): String? {
        if (!prefs.contains(KEY_PENDING_PIN_PATIENT)) return null
        val value = prefs.getString(KEY_PENDING_PIN_PATIENT, "").orEmpty()
        prefs.edit().remove(KEY_PENDING_PIN_PATIENT).apply()
        return value
    }

    @Synchronized
    fun setSnoozeMinutes(minutes: Int) {
        val until = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        prefs.edit().putLong(KEY_SNOOZE_UNTIL, until).apply()
        _state.value = _state.value.copy(snoozeUntilMs = until)
    }

    @Synchronized
    fun getLastAlarmType(patientId: String = ""): AlarmType {
        val key = if (patientId.isBlank()) KEY_LAST_ALARM_TYPE else "${patientKeyPrefix(patientId)}last_alarm_type"
        val fallback = if (patientId.isBlank()) AlarmType.NONE.name else prefs.getString(KEY_LAST_ALARM_TYPE, AlarmType.NONE.name)
        val name = prefs.getString(key, if (prefs.contains(key)) AlarmType.NONE.name else fallback).orEmpty()
        return AlarmType.entries.firstOrNull { it.name == name } ?: AlarmType.NONE
    }

    @Synchronized
    fun getLastAlarmTimeMs(patientId: String = ""): Long {
        if (patientId.isBlank()) return prefs.getLong(KEY_LAST_ALARM_TIME, 0L)
        val key = "${patientKeyPrefix(patientId)}last_alarm_time"
        return if (prefs.contains(key)) prefs.getLong(key, 0L) else 0L
    }

    @Synchronized
    fun recordAlarmFired(type: AlarmType, nowMs: Long = System.currentTimeMillis(), patientId: String = "") {
        prefs.edit().apply {
            if (patientId.isNotBlank()) {
                val prefix = patientKeyPrefix(patientId)
                putString("${prefix}last_alarm_type", type.name)
                putLong("${prefix}last_alarm_time", nowMs)
            }
            putString(KEY_LAST_ALARM_TYPE, type.name)
            putLong(KEY_LAST_ALARM_TIME, nowMs)
        }.apply()
    }

    @Synchronized
    fun getLastWatchPushMs(patientId: String = ""): Long {
        if (patientId.isBlank()) return prefs.getLong(KEY_LAST_WATCH_PUSH, 0L)
        val key = "${patientKeyPrefix(patientId)}last_watch_push"
        return if (prefs.contains(key)) prefs.getLong(key, 0L) else 0L
    }

    @Synchronized
    fun recordWatchPush(nowMs: Long = System.currentTimeMillis(), patientId: String = "") {
        prefs.edit().apply {
            if (patientId.isNotBlank()) {
                putLong("${patientKeyPrefix(patientId)}last_watch_push", nowMs)
            }
            putLong(KEY_LAST_WATCH_PUSH, nowMs)
        }.apply()
    }

    /**
     * Generates realistic FreeStyle Libre 3 demo data (2 demo persons) so the user can test
     * multi-person home screen widgets, status bar icon, and Smartwatch notifications immediately.
     */
    @Synchronized
    fun loadDemoData(targetMgDl: Int = 116): GlucoseReading {
        val now = System.currentTimeMillis()
        fun buildDemoPair(baseMgDl: Int, phaseOffset: Double, serial: String): Pair<GlucoseReading, List<GlucosePoint>> {
            val pts = ArrayList<GlucosePoint>()
            for (i in 288 downTo 1) {
                val ts = now - i * 5 * 60_000L
                val wave = (sin(i / 14.0 + phaseOffset) * 32.0 + sin(i / 5.0) * 10.0).roundToInt()
                val v = (baseMgDl - 8 + wave).coerceIn(52, 260)
                pts.add(GlucosePoint(ts, v))
            }
            val prev = pts.last().mgDl
            val delta = baseMgDl - prev
            val trend = when {
                delta <= -6 -> TrendArrow.FALLING_FAST
                delta <= -2 -> TrendArrow.FALLING
                delta >= 6 -> TrendArrow.RISING_FAST
                delta >= 2 -> TrendArrow.RISING
                else -> TrendArrow.STABLE
            }
            val reading = GlucoseReading(
                mgDl = baseMgDl,
                timestampMs = now - 25_000L,
                trend = trend,
                deltaMgDl = delta,
                sensorSerial = serial,
                sensorStartEpochSec = (now / 1000L) - (5L * 86_400L),
                receivedAtMs = now
            )
            pts.add(GlucosePoint(reading.timestampMs, reading.mgDl))
            return reading to pts
        }

        val p1 = PatientInfo("demo", "Max (Demo)")
        val p2 = PatientInfo("demo_2", "Anna (Demo)")
        val activeId = _state.value.config.patientId.takeIf { it == p2.id } ?: p1.id

        val pair1 = buildDemoPair(if (activeId == p1.id) targetMgDl else 116, 0.0, "LIBRE3-DEMO-1")
        val pair2 = buildDemoPair(if (activeId == p2.id) targetMgDl else 164, 1.8, "LIBRE3-DEMO-2")
        val activePatient = if (activeId == p2.id) p2 else p1
        val activePair = if (activeId == p2.id) pair2 else pair1

        // Seed 5 days of historical demo points + sample meals/drinks/activities/sleep cycles for Day-Rewind
        val multiDayPoints1 = ArrayList<GlucosePoint>(pair1.second)
        val multiDayPoints2 = ArrayList<GlucosePoint>(pair2.second)
        for (h in 1440 downTo 290 step 3) {
            val ts = now - h * 5 * 60_000L
            val v1 = (118 + (sin(h / 11.0) * 30.0).roundToInt()).coerceIn(60, 225)
            val v2 = (148 + (sin(h / 13.0 + 1.4) * 34.0).roundToInt()).coerceIn(72, 240)
            multiDayPoints1.add(GlucosePoint(ts, v1))
            multiDayPoints2.add(GlucosePoint(ts, v2))
        }
        logManager.recordPatientData(p1, pair1.first, multiDayPoints1)
        logManager.recordPatientData(p2, pair2.first, multiDayPoints2)

        if (logManager.totalEventCount() == 0) {
            val demoEvents = ArrayList<CareEvent>()
            for (dayOffset in 0..3) {
                val cal = java.util.Calendar.getInstance().apply {
                    timeInMillis = now - dayOffset * 24L * 3_600_000L
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }
                fun atHour(h: Int, m: Int): Long {
                    cal.set(java.util.Calendar.HOUR_OF_DAY, h)
                    cal.set(java.util.Calendar.MINUTE, m)
                    return cal.timeInMillis
                }
                val sleepEnd = atHour(6, 45)
                val sleepStart = sleepEnd - (7 * 60 + 25) * 60_000L
                if (sleepEnd <= now) {
                    demoEvents.add(
                        CareEvent(
                            id = "demo_sleep_$dayOffset",
                            timestampMs = sleepStart,
                            endTimestampMs = sleepEnd,
                            patientId = p1.id,
                            patientName = p1.displayName,
                            template = CareEventTemplate.SLEEP,
                            amountValue = 445,
                            note = "Tief 1h 50m · Leicht 4h 10m · REM 1h 25m",
                            source = "Huawei Health"
                        )
                    )
                }
                val bf = atHour(7, 45)
                if (bf <= now) {
                    demoEvents.add(CareEvent("demo_bf_$dayOffset", bf, bf, p1.id, p1.displayName, CareEventTemplate.BREAKFAST, 42, "Haferflocken & Obst"))
                }
                val coffee = atHour(9, 30)
                if (coffee <= now) {
                    demoEvents.add(CareEvent("demo_cf_$dayOffset", coffee, coffee, p1.id, p1.displayName, CareEventTemplate.COFFEE, 250, "ungesüßt"))
                }
                val lunch = atHour(12, 45)
                if (lunch <= now) {
                    demoEvents.add(CareEvent("demo_lu_$dayOffset", lunch, lunch, p1.id, p1.displayName, CareEventTemplate.LUNCH, 55, "Vollkornreis & Gemüse"))
                }
                val walkStart = atHour(15, 30)
                if (walkStart <= now) {
                    demoEvents.add(
                        CareEvent(
                            id = "demo_wk_$dayOffset",
                            timestampMs = walkStart,
                            endTimestampMs = walkStart + 38 * 60_000L,
                            patientId = p1.id,
                            patientName = p1.displayName,
                            template = CareEventTemplate.WALK,
                            amountValue = 38,
                            note = "Zügiger Spaziergang",
                            source = "Huawei Health"
                        )
                    )
                }
            }
            logManager.upsertCareEvents(demoEvents)
        }

        if (!_state.value.profiles.containsKey(p1.id)) {
            upsertProfile(PersonProfile.fromPreset(p1.id, p1.displayName, ProfilePreset.STANDARD, "Standard-Ziel 70–180"))
        }
        if (!_state.value.profiles.containsKey(p2.id)) {
            upsertProfile(PersonProfile.fromPreset(p2.id, p2.displayName, ProfilePreset.SENIOR, "Senioren-Ziel 80–200"))
        }

        updateConfig { it.copy(demoMode = true) }
        saveReadingAndHistory(
            reading = activePair.first,
            graphPoints = activePair.second,
            patients = listOf(p1, p2),
            selectedPatient = activePatient,
            connectionState = ConnectionState.DEMO,
            statusMessage = "Demo-Modus aktiv (Testdaten)",
            allPatientData = mapOf(p1.id to pair1, p2.id to pair2)
        )
        return activePair.first
    }

    private fun loadInitialState(): AppState {
        val unitName = prefs.getString(KEY_UNIT, GlucoseUnit.MG_DL.name)
        val unit = GlucoseUnit.entries.firstOrNull { it.name == unitName } ?: GlucoseUnit.MG_DL
        val legacyEmail = prefs.getString(KEY_EMAIL, "").orEmpty()
        val legacyPassword = SecureCrypto.decrypt(prefs.getString(KEY_PASSWORD, "").orEmpty())
        val legacyRegion = prefs.getString(KEY_REGION, "").orEmpty()
        val legacyTld = prefs.getString(KEY_TLD, "io").orEmpty().ifBlank { "io" }
        val legacyApiVer = prefs.getString(KEY_API_VERSION, LibreLinkUpClient.DEFAULT_VERSION)
            .orEmpty().ifBlank { LibreLinkUpClient.DEFAULT_VERSION }
        val legacyAutoTou = prefs.getBoolean(KEY_AUTO_TOU, true)

        val loadedAccounts = loadSavedAccounts().ifEmpty {
            if (legacyEmail.isNotBlank() && legacyPassword.isNotBlank()) {
                listOf(
                    LibreAccount(
                        id = AppConfig.PRIMARY_ACCOUNT_ID,
                        email = legacyEmail,
                        password = legacyPassword,
                        region = legacyRegion,
                        topLevelDomain = legacyTld,
                        apiVersion = legacyApiVer,
                        autoAcceptTou = legacyAutoTou
                    )
                )
            } else emptyList()
        }
        val firstAcc = loadedAccounts.firstOrNull()

        val config = AppConfig(
            email = firstAcc?.email ?: legacyEmail,
            password = firstAcc?.password ?: legacyPassword,
            region = firstAcc?.region ?: legacyRegion,
            topLevelDomain = firstAcc?.topLevelDomain ?: legacyTld,
            apiVersion = firstAcc?.apiVersion ?: legacyApiVer,
            accounts = loadedAccounts,
            patientId = prefs.getString(KEY_PATIENT_ID, "").orEmpty(),
            patientName = prefs.getString(KEY_PATIENT_NAME, "").orEmpty(),
            unit = unit,
            chartRangeHours = ChartTimeScale.normalizeRangeHours(prefs.getInt(KEY_CHART_RANGE_HOURS, 24)),
            widgetChartRangeHours = ChartTimeScale.normalizeWidgetRangeHours(prefs.getInt(KEY_WIDGET_CHART_RANGE_HOURS, 24)),
            pollIntervalMinutes = prefs.getInt(KEY_POLL_MIN, 1).coerceIn(1, 15),
            serviceEnabled = prefs.getBoolean(KEY_SERVICE_ENABLED, false),
            autoAcceptTou = firstAcc?.autoAcceptTou ?: legacyAutoTou,
            demoMode = prefs.getBoolean(KEY_DEMO_MODE, false),
            alarms = AlarmThresholds(
                enabled = prefs.getBoolean(KEY_ALARM_ENABLED, true),
                lowAlarmEnabled = prefs.getBoolean(KEY_ALARM_LOW_ENABLED, true),
                highAlarmEnabled = prefs.getBoolean(KEY_ALARM_HIGH_ENABLED, true),
                veryLowMgDl = prefs.getInt(KEY_ALARM_VERY_LOW, 55),
                lowMgDl = prefs.getInt(KEY_ALARM_LOW, 70),
                highMgDl = prefs.getInt(KEY_ALARM_HIGH, 180),
                veryHighMgDl = prefs.getInt(KEY_ALARM_VERY_HIGH, 250),
                staleMinutes = prefs.getInt(KEY_ALARM_STALE_MIN, 15),
                fastTrendAlert = prefs.getBoolean(KEY_ALARM_FAST_TREND, false),
                repeatMinutes = prefs.getInt(KEY_ALARM_REPEAT_MIN, 15),
                watchForwardingEnabled = prefs.getBoolean(KEY_WATCH_FORWARD, true),
                externalBroadcastEnabled = prefs.getBoolean(KEY_EXTERNAL_BROADCAST, false),
                periodicWatchPushMinutes = prefs.getInt(KEY_WATCH_PERIODIC_MIN, 0),
                monitorAllPatients = prefs.getBoolean(KEY_MONITOR_ALL_PATIENTS, true),
                nightModeEnabled = prefs.getBoolean(KEY_NIGHT_MODE_ENABLED, false),
                nightModeStartHour = prefs.getInt(KEY_NIGHT_MODE_START, 22).coerceIn(0, 23),
                nightModeEndHour = prefs.getInt(KEY_NIGHT_MODE_END, 6).coerceIn(0, 23),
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
        val savedPatients = decodePatients(prefs.getString(KEY_PATIENTS_META, "").orEmpty())
            .ifEmpty {
                if (config.patientId.isNotBlank()) {
                    listOf(PatientInfo(config.patientId, config.patientName.ifBlank { config.patientId.take(8) }))
                } else emptyList()
            }
        val snapshots = LinkedHashMap<String, PatientSnapshot>()
        for (p in savedPatients) {
            val prefix = patientKeyPrefix(p.id)
            val pMgDl = prefs.getInt("${prefix}mgdl", -1)
            val pTs = prefs.getLong("${prefix}ts", 0L)
            val pReading = if (pMgDl > 0 && pTs > 0L) {
                GlucoseReading(
                    mgDl = pMgDl,
                    timestampMs = pTs,
                    trend = TrendArrow.fromCode(prefs.getInt("${prefix}trend", 0)),
                    deltaMgDl = if (prefs.contains("${prefix}delta")) prefs.getInt("${prefix}delta", 0) else null,
                    sensorSerial = prefs.getString("${prefix}serial", "").orEmpty(),
                    sensorStartEpochSec = prefs.getLong("${prefix}start", 0L)
                )
            } else if (p.id == config.patientId) {
                reading
            } else null
            val pHist = decodeHistory(prefs.getString("${prefix}hist", "").orEmpty())
                .ifEmpty { if (p.id == config.patientId) history else emptyList() }
            snapshots[p.id] = PatientSnapshot(
                patient = p,
                latestReading = pReading,
                history = pHist,
                lastSyncMs = prefs.getLong("${prefix}sync", prefs.getLong(KEY_LAST_SYNC, 0L))
            )
        }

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

        val loadedProfiles = LinkedHashMap<String, PersonProfile>()
        for (prof in loadSavedProfiles()) {
            loadedProfiles[prof.id] = prof
        }
        for (p in savedPatients) {
            if (!loadedProfiles.containsKey(p.id)) {
                loadedProfiles[p.id] = PersonProfile(
                    id = p.id,
                    displayName = p.displayName,
                    veryLowMgDl = config.alarms.veryLowMgDl,
                    lowMgDl = config.alarms.lowMgDl,
                    highMgDl = config.alarms.highMgDl,
                    veryHighMgDl = config.alarms.veryHighMgDl
                )
            }
        }

        return AppState(
            config = config,
            latestReading = reading,
            history = history,
            patients = savedPatients,
            patientSnapshots = snapshots,
            profiles = loadedProfiles,
            connectionState = connState,
            statusMessage = msg,
            snoozeUntilMs = prefs.getLong(KEY_SNOOZE_UNTIL, 0L),
            lastSyncMs = prefs.getLong(KEY_LAST_SYNC, 0L)
        )
    }

    private fun persistProfiles(profiles: List<PersonProfile>) {
        prefs.edit().apply {
            putString(KEY_PROFILE_IDS, profiles.joinToString("\n") { it.id })
            for (prof in profiles) {
                val p = profileKeyPrefix(prof.id)
                putString("${p}name", prof.displayName)
                putString("${p}preset", prof.preset.name)
                putInt("${p}vlow", prof.veryLowMgDl)
                putInt("${p}low", prof.lowMgDl)
                putInt("${p}high", prof.highMgDl)
                putInt("${p}vhigh", prof.veryHighMgDl)
                putInt("${p}tir", prof.targetTirPercent)
                putFloat("${p}gmi", prof.targetGmiPercent.toFloat())
                putString("${p}notes", prof.therapyNotes)
                putBoolean("${p}custom", prof.isCustomCreated)
            }
        }.apply()
    }

    private fun loadSavedProfiles(): List<PersonProfile> {
        val rawIds = prefs.getString(KEY_PROFILE_IDS, "").orEmpty()
        if (rawIds.isBlank()) return emptyList()
        return rawIds.split("\n").mapNotNull { raw ->
            val id = raw.trim()
            if (id.isEmpty()) return@mapNotNull null
            val p = profileKeyPrefix(id)
            val name = prefs.getString("${p}name", "").orEmpty()
            if (name.isBlank()) return@mapNotNull null
            val presetName = prefs.getString("${p}preset", ProfilePreset.STANDARD.name)
            val preset = ProfilePreset.entries.firstOrNull { it.name == presetName } ?: ProfilePreset.STANDARD
            PersonProfile(
                id = id,
                displayName = name,
                preset = preset,
                veryLowMgDl = prefs.getInt("${p}vlow", preset.veryLowMgDl),
                lowMgDl = prefs.getInt("${p}low", preset.lowMgDl),
                highMgDl = prefs.getInt("${p}high", preset.highMgDl),
                veryHighMgDl = prefs.getInt("${p}vhigh", preset.veryHighMgDl),
                targetTirPercent = prefs.getInt("${p}tir", preset.targetTirPercent),
                targetGmiPercent = prefs.getFloat("${p}gmi", preset.targetGmiPercent.toFloat()).toDouble(),
                therapyNotes = prefs.getString("${p}notes", "").orEmpty(),
                isCustomCreated = prefs.getBoolean("${p}custom", false)
            )
        }
    }

    private fun profileKeyPrefix(profileId: String): String {
        val safe = profileId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return "prof_${safe}_"
    }

    private fun loadSavedAccounts(): List<LibreAccount> {
        val rawIds = prefs.getString(KEY_ACCOUNT_IDS, "").orEmpty()
        if (rawIds.isBlank()) return emptyList()
        return rawIds.split("\n").mapNotNull { rawId ->
            val id = rawId.trim()
            if (id.isEmpty()) return@mapNotNull null
            val p = accountKeyPrefix(id)
            val email = prefs.getString("${p}email", "").orEmpty()
            val password = SecureCrypto.decrypt(prefs.getString("${p}pw_enc", "").orEmpty())
            if (email.isBlank()) return@mapNotNull null
            LibreAccount(
                id = id,
                label = prefs.getString("${p}label", "").orEmpty(),
                email = email,
                password = password,
                region = prefs.getString("${p}region", "").orEmpty(),
                topLevelDomain = prefs.getString("${p}tld", "io").orEmpty().ifBlank { "io" },
                apiVersion = prefs.getString("${p}ver", LibreLinkUpClient.DEFAULT_VERSION)
                    .orEmpty().ifBlank { LibreLinkUpClient.DEFAULT_VERSION },
                autoAcceptTou = prefs.getBoolean("${p}tou", true)
            )
        }
    }

    private fun accountKeyPrefix(accountId: String): String {
        val safe = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return "acc_${safe}_"
    }

    private fun patientKeyPrefix(patientId: String): String {
        val safe = patientId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return "pat_${safe}_"
    }

    private fun encodePatients(patients: List<PatientInfo>): String {
        return patients.joinToString("\n") { p ->
            val id = p.id.replace("\t", " ").replace("\n", " ")
            val name = p.displayName.replace("\t", " ").replace("\n", " ")
            val accId = p.accountId.replace("\t", " ").replace("\n", " ")
            "$id\t$name\t$accId"
        }
    }

    private fun decodePatients(raw: String): List<PatientInfo> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val parts = line.split("\t")
            if (parts.size < 2) return@mapNotNull null
            val id = parts[0].trim()
            val name = parts[1].trim()
            val accId = if (parts.size >= 3) parts[2].trim() else ""
            if (id.isEmpty()) null else PatientInfo(id, name.ifEmpty { id.take(8) }, accId)
        }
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
        private const val HISTORY_RETENTION_MS = 24L * 60L * 60L * 1000L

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
        private const val KEY_CHART_RANGE_HOURS = "chart_range_hours"
        private const val KEY_WIDGET_CHART_RANGE_HOURS = "widget_chart_range_hours"
        private const val KEY_POLL_MIN = "poll_interval_min"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        private const val KEY_AUTO_TOU = "auto_accept_tou"
        private const val KEY_DEMO_MODE = "demo_mode"

        private const val KEY_ALARM_ENABLED = "alarm_enabled"
        private const val KEY_ALARM_LOW_ENABLED = "alarm_low_enabled"
        private const val KEY_ALARM_HIGH_ENABLED = "alarm_high_enabled"
        private const val KEY_ALARM_VERY_LOW = "alarm_very_low"
        private const val KEY_ALARM_LOW = "alarm_low"
        private const val KEY_ALARM_HIGH = "alarm_high"
        private const val KEY_ALARM_VERY_HIGH = "alarm_very_high"
        private const val KEY_ALARM_STALE_MIN = "alarm_stale_min"
        private const val KEY_ALARM_FAST_TREND = "alarm_fast_trend"
        private const val KEY_ALARM_REPEAT_MIN = "alarm_repeat_min"
        private const val KEY_WATCH_FORWARD = "watch_forward"
        private const val KEY_EXTERNAL_BROADCAST = "alarm_external_broadcast"
        private const val KEY_WATCH_PERIODIC_MIN = "watch_periodic_min"
        private const val KEY_MONITOR_ALL_PATIENTS = "monitor_all_patients"
        private const val KEY_NIGHT_MODE_ENABLED = "alarm_night_mode_enabled"
        private const val KEY_NIGHT_MODE_START = "alarm_night_mode_start"
        private const val KEY_NIGHT_MODE_END = "alarm_night_mode_end"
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
        private const val KEY_PATIENTS_META = "patients_meta_v1"
        private const val KEY_PROFILE_IDS = "profile_ids_v1"
        private const val KEY_ACCOUNT_IDS = "llu_account_ids_v1"
        private const val KEY_WIDGET_PATIENT_PREFIX = "widget_patient_"
        private const val KEY_WIDGET_RANGE_PREFIX = "widget_range_"
        private const val KEY_PENDING_PIN_PATIENT = "pending_pin_patient"
        private const val KEY_PENDING_PIN_RANGE = "pending_pin_range"
    }
}
