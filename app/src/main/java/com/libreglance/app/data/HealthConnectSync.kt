package com.libreglance.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.ExerciseSessionRecord
import android.health.connect.datatypes.ExerciseSessionType
import android.health.connect.datatypes.Record
import android.health.connect.datatypes.SleepSessionRecord
import android.health.connect.datatypes.StepsRecord
import android.net.Uri
import android.os.Build
import android.os.OutcomeReceiver
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventTemplate
import com.libreglance.app.model.PatientInfo
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Reads motion profiles (workouts, daily steps) and sleep cycles (Deep, Light, REM, Awake)
 * from Huawei Smartwatches (via Huawei Health -> Android Health Connect) or any other
 * Health Connect wearable companion app using Android 14+ native HealthConnectManager.
 */
object HealthConnectSync {

    const val PERM_READ_STEPS = "android.permission.health.READ_STEPS"
    const val PERM_READ_EXERCISE = "android.permission.health.READ_EXERCISE"
    const val PERM_READ_SLEEP = "android.permission.health.READ_SLEEP"

    val REQUIRED_PERMISSIONS = arrayOf(
        PERM_READ_STEPS,
        PERM_READ_EXERCISE,
        PERM_READ_SLEEP
    )

    data class SyncResult(
        val success: Boolean,
        val importedCount: Int,
        val sleepCount: Int,
        val activityCount: Int,
        val message: String
    )

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    fun hasPermissions(context: Context): Boolean {
        if (!isSupported()) return false
        return REQUIRED_PERMISSIONS.all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun openHuaweiHealthApp(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage("com.huawei.health")
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return true
        }
        return false
    }

    fun openHealthConnectSettings(context: Context) {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS).apply {
                    putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }

    fun syncRecentWearableData(
        context: Context,
        patient: PatientInfo,
        daysBack: Int = 14
    ): SyncResult {
        if (!isSupported()) {
            return SyncResult(
                success = false,
                importedCount = 0,
                sleepCount = 0,
                activityCount = 0,
                message = "Health Connect Direkt-Import benötigt Android 14+."
            )
        }
        if (!hasPermissions(context)) {
            return SyncResult(
                success = false,
                importedCount = 0,
                sleepCount = 0,
                activityCount = 0,
                message = "Bitte zuerst Health-Connect-Berechtigungen für Schritte, Training & Schlaf freigeben."
            )
        }
        return syncApi34(context, patient, daysBack)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun syncApi34(
        context: Context,
        patient: PatientInfo,
        daysBack: Int
    ): SyncResult {
        val manager = context.getSystemService(HealthConnectManager::class.java)
            ?: return SyncResult(false, 0, 0, 0, "Health Connect Dienst auf diesem Gerät nicht verfügbar.")

        val nowMs = System.currentTimeMillis()
        val startMs = nowMs - daysBack.coerceIn(1, 30) * 24L * 3_600_000L
        val timeFilter = TimeInstantRangeFilter.Builder()
            .setStartTime(Instant.ofEpochMilli(startMs))
            .setEndTime(Instant.ofEpochMilli(nowMs))
            .build()

        val executor = Executors.newSingleThreadExecutor()
        try {
            val sleepRecords = readAllRecords(manager, SleepSessionRecord::class.java, timeFilter, executor)
            val exerciseRecords = readAllRecords(manager, ExerciseSessionRecord::class.java, timeFilter, executor)
            val stepRecords = readAllRecords(manager, StepsRecord::class.java, timeFilter, executor)

            val events = ArrayList<CareEvent>()
            val patId = patient.id.ifBlank { "default" }
            val patName = patient.displayName.ifBlank { "Sensor" }

            var sleepImported = 0
            for (sleep in sleepRecords) {
                val sMs = sleep.startTime.toEpochMilli()
                val eMs = sleep.endTime.toEpochMilli().coerceAtLeast(sMs)
                val totalMin = ((eMs - sMs) / 60_000L).toInt().coerceAtLeast(1)
                val originPkg = sleep.metadata.dataOrigin.packageName
                val srcLabel = formatOriginLabel(originPkg)

                val stageBreakdown = formatSleepStagesDe(sleep.stages)
                val titleNote = sleep.title?.toString()?.trim().orEmpty()
                val note = listOf(titleNote, stageBreakdown).filter { it.isNotBlank() }.joinToString(" · ")
                val recId = sleep.metadata.id.ifBlank { "$sMs" }

                events.add(
                    CareEvent(
                        id = "hc_sleep_${patId}_$recId",
                        timestampMs = sMs,
                        endTimestampMs = eMs,
                        patientId = patId,
                        patientName = patName,
                        template = CareEventTemplate.SLEEP,
                        amountValue = totalMin,
                        note = note,
                        source = srcLabel
                    )
                )
                sleepImported++
            }

            var activityImported = 0
            for (ex in exerciseRecords) {
                val sMs = ex.startTime.toEpochMilli()
                val eMs = ex.endTime.toEpochMilli().coerceAtLeast(sMs)
                val durMin = ((eMs - sMs) / 60_000L).toInt().coerceAtLeast(1)
                val originPkg = ex.metadata.dataOrigin.packageName
                val srcLabel = formatOriginLabel(originPkg)
                val (tpl, typeLabel) = mapExerciseType(ex.exerciseType)
                val customTitle = ex.title?.toString()?.trim().orEmpty()
                val note = if (customTitle.isNotBlank() && !customTitle.equals(typeLabel, ignoreCase = true)) {
                    "$typeLabel ($customTitle)"
                } else {
                    typeLabel
                }
                val recId = ex.metadata.id.ifBlank { "$sMs" }

                events.add(
                    CareEvent(
                        id = "hc_ex_${patId}_$recId",
                        timestampMs = sMs,
                        endTimestampMs = eMs,
                        patientId = patId,
                        patientName = patName,
                        template = tpl,
                        amountValue = durMin,
                        note = note,
                        source = srcLabel
                    )
                )
                activityImported++
            }

            // Aggregate daily step totals per calendar day so Huawei Health step counts appear cleanly
            val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val stepsByDay = LinkedHashMap<String, Pair<Long, Long>>() // dayKey -> (totalSteps, latestEndMs)
            var stepSourcePkg = ""
            for (sr in stepRecords) {
                val endEpoch = sr.endTime.toEpochMilli()
                val dayKey = dayFmt.format(Date(endEpoch))
                val prev = stepsByDay[dayKey]
                val newTotal = (prev?.first ?: 0L) + sr.count
                val maxTs = maxOf(prev?.second ?: 0L, endEpoch)
                stepsByDay[dayKey] = newTotal to maxTs
                if (stepSourcePkg.isBlank()) {
                    stepSourcePkg = sr.metadata.dataOrigin.packageName
                }
            }
            for ((dayKey, pair) in stepsByDay) {
                val totalSteps = pair.first.toInt()
                if (totalSteps < 200) continue
                val ts = pair.second.takeIf { it > 0L } ?: dayMiddayMs(dayKey)
                events.add(
                    CareEvent(
                        id = "hc_steps_${patId}_$dayKey",
                        timestampMs = ts,
                        endTimestampMs = ts,
                        patientId = patId,
                        patientName = patName,
                        template = CareEventTemplate.DAILY_STEPS,
                        amountValue = totalSteps,
                        note = "Tagesschritte ($dayKey)",
                        source = formatOriginLabel(stepSourcePkg)
                    )
                )
                activityImported++
            }

            val store = com.libreglance.app.LibreGlanceApp.instance.store
            store.upsertCareEvents(events)

            val msg = if (events.isEmpty()) {
                "Keine Bewegungs-/Schlafdaten in Health Connect gefunden. Tipp: In Huawei Health → Mein → Datenschutzverwaltung → Datenfreigabe → Health Connect aktivieren."
            } else {
                "Synchronisiert: $sleepImported Schlafzyklen & $activityImported Bewegungs-Einträge"
            }
            return SyncResult(
                success = true,
                importedCount = events.size,
                sleepCount = sleepImported,
                activityCount = activityImported,
                message = msg
            )
        } catch (ex: Exception) {
            return SyncResult(
                success = false,
                importedCount = 0,
                sleepCount = 0,
                activityCount = 0,
                message = "Health Connect Fehler: ${ex.message ?: "Unbekannt"}"
            )
        } finally {
            executor.shutdown()
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun <T : Record> readAllRecords(
        manager: HealthConnectManager,
        clazz: Class<T>,
        filter: TimeInstantRangeFilter,
        executor: java.util.concurrent.Executor
    ): List<T> {
        val latch = CountDownLatch(1)
        var out: List<T> = emptyList()
        val req = ReadRecordsRequestUsingFilters.Builder(clazz)
            .setTimeRangeFilter(filter)
            .setPageSize(500)
            .build()
        manager.readRecords(
            req,
            executor,
            object : OutcomeReceiver<ReadRecordsResponse<T>, HealthConnectException> {
                override fun onResult(result: ReadRecordsResponse<T>) {
                    out = result.records
                    latch.countDown()
                }

                override fun onError(error: HealthConnectException) {
                    latch.countDown()
                }
            }
        )
        latch.await(8, TimeUnit.SECONDS)
        return out
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun formatSleepStagesDe(stages: List<SleepSessionRecord.Stage>): String {
        if (stages.isEmpty()) return ""
        var deepMin = 0L
        var lightMin = 0L
        var remMin = 0L
        var awakeMin = 0L
        for (st in stages) {
            val mins = ((st.endTime.toEpochMilli() - st.startTime.toEpochMilli()) / 60_000L).coerceAtLeast(0L)
            when (st.type) {
                SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_DEEP -> deepMin += mins
                SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_LIGHT -> lightMin += mins
                SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_REM -> remMin += mins
                SleepSessionRecord.StageType.STAGE_TYPE_AWAKE,
                SleepSessionRecord.StageType.STAGE_TYPE_AWAKE_IN_BED,
                SleepSessionRecord.StageType.STAGE_TYPE_AWAKE_OUT_OF_BED -> awakeMin += mins
            }
        }
        val parts = ArrayList<String>(4)
        if (deepMin > 0) parts.add("Tief ${formatMinutesShort(deepMin)}")
        if (lightMin > 0) parts.add("Leicht ${formatMinutesShort(lightMin)}")
        if (remMin > 0) parts.add("REM ${formatMinutesShort(remMin)}")
        if (awakeMin > 0) parts.add("Wach ${formatMinutesShort(awakeMin)}")
        return parts.joinToString(" · ")
    }

    private fun formatMinutesShort(mins: Long): String {
        val h = mins / 60L
        val m = mins % 60L
        return if (h > 0L) "${h}h ${m}m" else "${m}m"
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun mapExerciseType(type: Int): Pair<CareEventTemplate, String> {
        return when (type) {
            ExerciseSessionType.EXERCISE_SESSION_TYPE_BIKING,
            ExerciseSessionType.EXERCISE_SESSION_TYPE_BIKING_STATIONARY ->
                CareEventTemplate.CYCLING to "Radfahren"
            ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING,
            ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING_TREADMILL ->
                CareEventTemplate.WORKOUT to "Laufen"
            ExerciseSessionType.EXERCISE_SESSION_TYPE_HIKING ->
                CareEventTemplate.WALK to "Wandern"
            ExerciseSessionType.EXERCISE_SESSION_TYPE_STRENGTH_TRAINING,
            ExerciseSessionType.EXERCISE_SESSION_TYPE_CALISTHENICS,
            ExerciseSessionType.EXERCISE_SESSION_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING ->
                CareEventTemplate.WORKOUT to "Kraft / Intervall"
            else -> {
                // 79 is EXERCISE_SESSION_TYPE_WALKING in Android HealthConnect
                if (type == 79) CareEventTemplate.WALK to "Spaziergang"
                else CareEventTemplate.WORKOUT to "Training"
            }
        }
    }

    private fun formatOriginLabel(pkg: String): String {
        return when {
            pkg.contains("huawei", ignoreCase = true) -> "Huawei Health"
            pkg.contains("mi.health", ignoreCase = true) || pkg.contains("xiaomi", ignoreCase = true) -> "Mi Fitness"
            pkg.contains("samsung", ignoreCase = true) || pkg.contains("shealth", ignoreCase = true) -> "Samsung Health"
            pkg.contains("garmin", ignoreCase = true) -> "Garmin"
            pkg.contains("huami", ignoreCase = true) || pkg.contains("zepp", ignoreCase = true) -> "Zepp"
            pkg.contains("fitbit", ignoreCase = true) -> "Fitbit"
            pkg.isNotBlank() -> "Health Connect"
            else -> "Smartwatch"
        }
    }

    private fun dayMiddayMs(dayKey: String): Long {
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val d = fmt.parse(dayKey) ?: return System.currentTimeMillis()
            Calendar.getInstance().apply {
                time = d
                set(Calendar.HOUR_OF_DAY, 20)
                set(Calendar.MINUTE, 0)
            }.timeInMillis
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }
}
