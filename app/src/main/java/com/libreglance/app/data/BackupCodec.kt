package com.libreglance.app.data

import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AppConfig
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventTemplate
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.ProfilePreset
import com.libreglance.app.model.TrendArrow
import com.libreglance.app.model.WatchDisplayStyle

/**
 * Pure Kotlin portable Backup/Restore codec (JSON & CSV) so LibreGlance can safely
 * move profiles, alarm settings, diary events, and glucose logs between devices
 * without storing LibreLinkUp passwords inside plaintext backup files.
 */
data class BackupPayload(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val config: AppConfig? = null,
    val profiles: List<PersonProfile> = emptyList(),
    val events: List<CareEvent> = emptyList(),
    val entries: List<GlucoseLogEntry> = emptyList()
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
    }
}

object BackupCodec {

    fun encodeBackupJson(
        config: AppConfig,
        profiles: List<PersonProfile>,
        events: List<CareEvent>,
        entries: List<GlucoseLogEntry>,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val a = config.alarms
        val cfgMap = linkedMapOf<String, Any?>(
            "unit" to config.unit.name,
            "chartRangeHours" to ChartTimeScale.normalizeRangeHours(config.chartRangeHours),
            "widgetChartRangeHours" to ChartTimeScale.normalizeWidgetRangeHours(config.widgetChartRangeHours),
            "pollIntervalMinutes" to config.pollIntervalMinutes.coerceIn(1, 15),
            "alarms" to linkedMapOf<String, Any?>(
                "enabled" to a.enabled,
                "lowAlarmEnabled" to a.lowAlarmEnabled,
                "highAlarmEnabled" to a.highAlarmEnabled,
                "veryLowMgDl" to a.veryLowMgDl,
                "lowMgDl" to a.lowMgDl,
                "highMgDl" to a.highMgDl,
                "veryHighMgDl" to a.veryHighMgDl,
                "staleMinutes" to a.staleMinutes,
                "fastTrendAlert" to a.fastTrendAlert,
                "repeatMinutes" to a.repeatMinutes,
                "watchForwardingEnabled" to a.watchForwardingEnabled,
                "externalBroadcastEnabled" to a.externalBroadcastEnabled,
                "periodicWatchPushMinutes" to a.periodicWatchPushMinutes,
                "monitorAllPatients" to a.monitorAllPatients,
                "nightModeEnabled" to a.nightModeEnabled,
                "nightModeStartHour" to a.nightModeStartHour,
                "nightModeEndHour" to a.nightModeEndHour,
                "watchDisplayStyle" to a.watchDisplayStyle.name,
                "lowVibrateSeconds" to a.lowVibrateSeconds,
                "lowSoundSeconds" to a.lowSoundSeconds,
                "highVibrateSeconds" to a.highVibrateSeconds,
                "highSoundSeconds" to a.highSoundSeconds,
                "phoneAlarmEnabled" to a.phoneAlarmEnabled
            )
        )

        val profileMaps = profiles.map { p ->
            linkedMapOf<String, Any?>(
                "id" to p.id,
                "displayName" to p.displayName,
                "preset" to p.preset.name,
                "veryLowMgDl" to p.veryLowMgDl,
                "lowMgDl" to p.lowMgDl,
                "highMgDl" to p.highMgDl,
                "veryHighMgDl" to p.veryHighMgDl,
                "targetTirPercent" to p.targetTirPercent,
                "targetGmiPercent" to p.targetGmiPercent,
                "therapyNotes" to p.therapyNotes,
                "isCustomCreated" to p.isCustomCreated
            )
        }

        val eventMaps = events.sortedBy { it.timestampMs }.map { ev ->
            linkedMapOf<String, Any?>(
                "id" to ev.id,
                "timestampMs" to ev.timestampMs,
                "endTimestampMs" to ev.endTimestampMs,
                "patientId" to ev.patientId,
                "patientName" to ev.patientName,
                "template" to ev.template.name,
                "amountValue" to ev.amountValue,
                "note" to ev.note,
                "source" to ev.source
            )
        }

        val entryMaps = entries.sortedBy { it.timestampMs }.map { e ->
            linkedMapOf<String, Any?>(
                "t" to e.timestampMs,
                "pid" to e.patientId,
                "pn" to e.patientName,
                "v" to e.mgDl,
                "tr" to e.trendCode,
                "d" to e.deltaMgDl,
                "s" to e.sensorSerial
            )
        }

        val root = linkedMapOf<String, Any?>(
            "app" to "LibreGlance",
            "formatVersion" to BackupPayload.CURRENT_FORMAT_VERSION,
            "exportedAtMs" to exportedAtMs,
            "config" to cfgMap,
            "profiles" to profileMaps,
            "events" to eventMaps,
            "entries" to entryMaps
        )
        return MiniJson.encodeObject(root)
    }

    fun decodeBackupOrCsv(rawText: String, baseConfig: AppConfig = AppConfig()): BackupPayload? {
        val trimmed = rawText.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("{")) {
            return decodeBackupJson(trimmed, baseConfig)
        }

        // Fallback: LibreGlance CSV import (glucose rows + optional "# Tagebuch" section)
        val entries = ArrayList<GlucoseLogEntry>()
        val events = ArrayList<CareEvent>()
        var inDiarySection = false
        for (line in trimmed.lineSequence()) {
            val clean = line.trim()
            if (clean.isEmpty()) continue
            if (clean.startsWith("# Tagebuch")) {
                inDiarySection = true
                continue
            }
            if (!inDiarySection) {
                GlucoseLogAnalytics.parseCsvLine(clean)?.let { entries.add(it) }
            } else {
                GlucoseLogAnalytics.parseEventCsvLine(clean)?.let { events.add(it) }
            }
        }
        if (entries.isEmpty() && events.isEmpty()) return null
        return BackupPayload(entries = entries, events = events)
    }

    private fun decodeBackupJson(rawJson: String, baseConfig: AppConfig): BackupPayload? {
        val root = try {
            MiniJson.parseObject(rawJson)
        } catch (_: Exception) {
            null
        } ?: return null

        val version = root.intVal("formatVersion") ?: return null
        val exportedAtMs = root.longVal("exportedAtMs") ?: 0L

        val parsedConfig = root.obj("config")?.let { cfgObj ->
            val unit = cfgObj.str("unit")?.let { u ->
                GlucoseUnit.entries.firstOrNull { it.name == u }
            } ?: baseConfig.unit
            val chartHours = cfgObj.intVal("chartRangeHours")
                ?.let { ChartTimeScale.normalizeRangeHours(it) } ?: baseConfig.chartRangeHours
            val widgetHours = cfgObj.intVal("widgetChartRangeHours")
                ?.let { ChartTimeScale.normalizeWidgetRangeHours(it) } ?: baseConfig.widgetChartRangeHours
            val pollMin = cfgObj.intVal("pollIntervalMinutes")?.coerceIn(1, 15) ?: baseConfig.pollIntervalMinutes

            val alarms = cfgObj.obj("alarms")?.let { ao ->
                val b = baseConfig.alarms
                AlarmThresholds(
                    enabled = ao.boolVal("enabled") ?: b.enabled,
                    lowAlarmEnabled = ao.boolVal("lowAlarmEnabled") ?: b.lowAlarmEnabled,
                    highAlarmEnabled = ao.boolVal("highAlarmEnabled") ?: b.highAlarmEnabled,
                    veryLowMgDl = ao.intVal("veryLowMgDl")?.coerceIn(40, 80) ?: b.veryLowMgDl,
                    lowMgDl = ao.intVal("lowMgDl")?.coerceIn(50, 120) ?: b.lowMgDl,
                    highMgDl = ao.intVal("highMgDl")?.coerceIn(120, 280) ?: b.highMgDl,
                    veryHighMgDl = ao.intVal("veryHighMgDl")?.coerceIn(160, 400) ?: b.veryHighMgDl,
                    staleMinutes = ao.intVal("staleMinutes")?.coerceIn(5, 60) ?: b.staleMinutes,
                    fastTrendAlert = ao.boolVal("fastTrendAlert") ?: b.fastTrendAlert,
                    repeatMinutes = ao.intVal("repeatMinutes")?.coerceIn(5, 60) ?: b.repeatMinutes,
                    watchForwardingEnabled = ao.boolVal("watchForwardingEnabled") ?: b.watchForwardingEnabled,
                    externalBroadcastEnabled = ao.boolVal("externalBroadcastEnabled") ?: b.externalBroadcastEnabled,
                    periodicWatchPushMinutes = ao.intVal("periodicWatchPushMinutes") ?: b.periodicWatchPushMinutes,
                    monitorAllPatients = ao.boolVal("monitorAllPatients") ?: b.monitorAllPatients,
                    nightModeEnabled = ao.boolVal("nightModeEnabled") ?: b.nightModeEnabled,
                    nightModeStartHour = ao.intVal("nightModeStartHour")?.coerceIn(0, 23) ?: b.nightModeStartHour,
                    nightModeEndHour = ao.intVal("nightModeEndHour")?.coerceIn(0, 23) ?: b.nightModeEndHour,
                    watchDisplayStyle = ao.str("watchDisplayStyle")?.let { s ->
                        WatchDisplayStyle.entries.firstOrNull { it.name == s }
                    } ?: b.watchDisplayStyle,
                    lowVibrateSeconds = ao.intVal("lowVibrateSeconds")?.coerceIn(0, 30) ?: b.lowVibrateSeconds,
                    lowSoundSeconds = ao.intVal("lowSoundSeconds")?.coerceIn(0, 30) ?: b.lowSoundSeconds,
                    highVibrateSeconds = ao.intVal("highVibrateSeconds")?.coerceIn(0, 30) ?: b.highVibrateSeconds,
                    highSoundSeconds = ao.intVal("highSoundSeconds")?.coerceIn(0, 30) ?: b.highSoundSeconds,
                    phoneAlarmEnabled = ao.boolVal("phoneAlarmEnabled") ?: b.phoneAlarmEnabled
                )
            } ?: baseConfig.alarms

            baseConfig.copy(
                unit = unit,
                chartRangeHours = chartHours,
                widgetChartRangeHours = widgetHours,
                pollIntervalMinutes = pollMin,
                alarms = alarms
            )
        }

        val profiles = root.arr("profiles").orEmpty().mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val po = m as Map<String, Any?>
            val id = po.str("id")?.trim().orEmpty()
            val name = po.str("displayName")?.trim().orEmpty()
            if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
            val preset = po.str("preset")?.let { pn ->
                ProfilePreset.entries.firstOrNull { it.name == pn }
            } ?: ProfilePreset.STANDARD
            PersonProfile(
                id = id,
                displayName = name,
                preset = preset,
                veryLowMgDl = po.intVal("veryLowMgDl") ?: preset.veryLowMgDl,
                lowMgDl = po.intVal("lowMgDl") ?: preset.lowMgDl,
                highMgDl = po.intVal("highMgDl") ?: preset.highMgDl,
                veryHighMgDl = po.intVal("veryHighMgDl") ?: preset.veryHighMgDl,
                targetTirPercent = po.intVal("targetTirPercent") ?: preset.targetTirPercent,
                targetGmiPercent = po.doubleVal("targetGmiPercent") ?: preset.targetGmiPercent,
                therapyNotes = po.str("therapyNotes").orEmpty(),
                isCustomCreated = po.boolVal("isCustomCreated") ?: false
            )
        }

        val events = root.arr("events").orEmpty().mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val eo = m as Map<String, Any?>
            val id = eo.str("id")?.trim().orEmpty()
            val ts = eo.longVal("timestampMs") ?: return@mapNotNull null
            val tpl = eo.str("template")?.let { tn ->
                CareEventTemplate.entries.firstOrNull { it.name == tn }
            } ?: return@mapNotNull null
            if (id.isEmpty()) return@mapNotNull null
            CareEvent(
                id = id,
                timestampMs = ts,
                endTimestampMs = eo.longVal("endTimestampMs") ?: ts,
                patientId = eo.str("patientId").orEmpty(),
                patientName = eo.str("patientName").orEmpty(),
                template = tpl,
                amountValue = eo.intVal("amountValue") ?: 0,
                note = eo.str("note").orEmpty(),
                source = eo.str("source")?.ifBlank { "Manuell" } ?: "Manuell"
            )
        }

        val entries = root.arr("entries").orEmpty().mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val go = m as Map<String, Any?>
            val ts = go.longVal("t") ?: return@mapNotNull null
            val mgDl = go.intVal("v") ?: return@mapNotNull null
            GlucoseLogEntry(
                timestampMs = ts,
                patientId = go.str("pid").orEmpty(),
                patientName = go.str("pn").orEmpty(),
                mgDl = mgDl,
                trendCode = go.intVal("tr") ?: TrendArrow.UNKNOWN.code,
                deltaMgDl = go.intVal("d"),
                sensorSerial = go.str("s").orEmpty()
            )
        }

        return BackupPayload(
            formatVersion = version,
            exportedAtMs = exportedAtMs,
            config = parsedConfig,
            profiles = profiles,
            events = events,
            entries = entries
        )
    }
}
