package com.libreglance.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventTemplate
import com.libreglance.app.model.TrendArrow
import java.io.File

/**
 * Zero-dependency Android SQLiteOpenHelper (WAL mode) backing LibreGlance's
 * long-term glucose log and care diary without loading or rewriting full CSV files.
 */
class GlucoseLogDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val dbFile: File = context.applicationContext.getDatabasePath(DB_NAME)

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_GLUCOSE (
                patient_id TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                patient_name TEXT NOT NULL,
                mg_dl INTEGER NOT NULL,
                trend_code INTEGER NOT NULL DEFAULT 0,
                delta_mg_dl INTEGER,
                sensor_serial TEXT NOT NULL DEFAULT '',
                PRIMARY KEY (patient_id, timestamp_ms)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_glucose_pat_ts ON $TABLE_GLUCOSE (patient_id, timestamp_ms ASC)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_glucose_ts ON $TABLE_GLUCOSE (timestamp_ms ASC)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_EVENTS (
                id TEXT PRIMARY KEY,
                timestamp_ms INTEGER NOT NULL,
                end_timestamp_ms INTEGER NOT NULL,
                patient_id TEXT NOT NULL,
                patient_name TEXT NOT NULL,
                template TEXT NOT NULL,
                amount_value INTEGER NOT NULL DEFAULT 0,
                note TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT 'Manuell'
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_events_pat_ts ON $TABLE_EVENTS (patient_id, timestamp_ms ASC)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun upsertEntries(entries: List<GlucoseLogEntry>): Int {
        if (entries.isEmpty()) return 0
        val db = writableDatabase
        var changed = 0
        db.beginTransactionNonExclusive()
        try {
            for (e in entries) {
                val existingInfo = queryExistingEntryMeta(db, e.patientId, e.timestampMs)
                if (existingInfo == null) {
                    val cv = ContentValues(7).apply {
                        put("patient_id", e.patientId)
                        put("timestamp_ms", e.timestampMs)
                        put("patient_name", e.patientName)
                        put("mg_dl", e.mgDl)
                        put("trend_code", e.trendCode)
                        if (e.deltaMgDl != null) put("delta_mg_dl", e.deltaMgDl) else putNull("delta_mg_dl")
                        put("sensor_serial", e.sensorSerial)
                    }
                    if (db.insertWithOnConflict(TABLE_GLUCOSE, null, cv, SQLiteDatabase.CONFLICT_REPLACE) != -1L) {
                        changed++
                    }
                } else {
                    val needsNameUpdate = e.patientName.isNotBlank() && existingInfo.patientName != e.patientName
                    val needsTrendUpgrade = existingInfo.trendCode == TrendArrow.UNKNOWN.code && e.trendCode != TrendArrow.UNKNOWN.code
                    val needsDeltaUpgrade = existingInfo.deltaMgDl == null && e.deltaMgDl != null
                    val needsSerialUpgrade = existingInfo.sensorSerial.isBlank() && e.sensorSerial.isNotBlank()
                    if (needsNameUpdate || needsTrendUpgrade || needsDeltaUpgrade || needsSerialUpgrade) {
                        val cv = ContentValues(4).apply {
                            if (needsNameUpdate) put("patient_name", e.patientName)
                            if (needsTrendUpgrade) put("trend_code", e.trendCode)
                            if (needsDeltaUpgrade) put("delta_mg_dl", e.deltaMgDl)
                            if (needsSerialUpgrade) put("sensor_serial", e.sensorSerial)
                        }
                        val rows = db.update(
                            TABLE_GLUCOSE,
                            cv,
                            "patient_id = ? AND timestamp_ms = ?",
                            arrayOf(e.patientId, e.timestampMs.toString())
                        )
                        if (rows > 0) changed++
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return changed
    }

    private data class EntryMeta(
        val patientName: String,
        val trendCode: Int,
        val deltaMgDl: Int?,
        val sensorSerial: String
    )

    private fun queryExistingEntryMeta(db: SQLiteDatabase, patientId: String, ts: Long): EntryMeta? {
        db.rawQuery(
            "SELECT patient_name, trend_code, delta_mg_dl, sensor_serial FROM $TABLE_GLUCOSE WHERE patient_id = ? AND timestamp_ms = ? LIMIT 1",
            arrayOf(patientId, ts.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val delta = if (cursor.isNull(2)) null else cursor.getInt(2)
            return EntryMeta(
                patientName = cursor.getString(0).orEmpty(),
                trendCode = cursor.getInt(1),
                deltaMgDl = delta,
                sensorSerial = cursor.getString(3).orEmpty()
            )
        }
    }

    fun getEntries(
        patientId: String? = null,
        sinceMs: Long? = null,
        untilMs: Long? = null
    ): List<GlucoseLogEntry> {
        val clauses = ArrayList<String>(3)
        val args = ArrayList<String>(3)
        if (!patientId.isNullOrBlank()) {
            clauses.add("patient_id = ?")
            args.add(patientId)
        }
        if (sinceMs != null) {
            clauses.add("timestamp_ms >= ?")
            args.add(sinceMs.toString())
        }
        if (untilMs != null) {
            clauses.add("timestamp_ms <= ?")
            args.add(untilMs.toString())
        }
        val whereSql = if (clauses.isEmpty()) "" else "WHERE ${clauses.joinToString(" AND ")}"
        val sql = "SELECT timestamp_ms, patient_id, patient_name, mg_dl, trend_code, delta_mg_dl, sensor_serial " +
            "FROM $TABLE_GLUCOSE $whereSql ORDER BY timestamp_ms ASC"

        val out = ArrayList<GlucoseLogEntry>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) {
                out.add(
                    GlucoseLogEntry(
                        timestampMs = cursor.getLong(0),
                        patientId = cursor.getString(1).orEmpty(),
                        patientName = cursor.getString(2).orEmpty(),
                        mgDl = cursor.getInt(3),
                        trendCode = cursor.getInt(4),
                        deltaMgDl = if (cursor.isNull(5)) null else cursor.getInt(5),
                        sensorSerial = cursor.getString(6).orEmpty()
                    )
                )
            }
        }
        return out
    }

    fun upsertEvents(events: List<CareEvent>) {
        if (events.isEmpty()) return
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            for (ev in events) {
                val cv = ContentValues(9).apply {
                    put("id", ev.id)
                    put("timestamp_ms", ev.timestampMs)
                    put("end_timestamp_ms", ev.endTimestampMs)
                    put("patient_id", ev.patientId)
                    put("patient_name", ev.patientName)
                    put("template", ev.template.name)
                    put("amount_value", ev.amountValue)
                    put("note", ev.note)
                    put("source", ev.source)
                }
                db.insertWithOnConflict(TABLE_EVENTS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteEvent(eventId: String) {
        writableDatabase.delete(TABLE_EVENTS, "id = ?", arrayOf(eventId))
    }

    fun getEvents(
        patientId: String? = null,
        sinceMs: Long? = null,
        untilMs: Long? = null
    ): List<CareEvent> {
        val clauses = ArrayList<String>(3)
        val args = ArrayList<String>(3)
        if (!patientId.isNullOrBlank()) {
            clauses.add("patient_id = ?")
            args.add(patientId)
        }
        if (sinceMs != null) {
            clauses.add("end_timestamp_ms >= ?")
            args.add(sinceMs.toString())
        }
        if (untilMs != null) {
            clauses.add("timestamp_ms <= ?")
            args.add(untilMs.toString())
        }
        val whereSql = if (clauses.isEmpty()) "" else "WHERE ${clauses.joinToString(" AND ")}"
        val sql = "SELECT id, timestamp_ms, end_timestamp_ms, patient_id, patient_name, template, amount_value, note, source " +
            "FROM $TABLE_EVENTS $whereSql ORDER BY timestamp_ms ASC"

        val out = ArrayList<CareEvent>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) {
                val tpl = CareEventTemplate.entries.firstOrNull { it.name == cursor.getString(5) } ?: continue
                out.add(
                    CareEvent(
                        id = cursor.getString(0),
                        timestampMs = cursor.getLong(1),
                        endTimestampMs = cursor.getLong(2),
                        patientId = cursor.getString(3).orEmpty(),
                        patientName = cursor.getString(4).orEmpty(),
                        template = tpl,
                        amountValue = cursor.getInt(6),
                        note = cursor.getString(7).orEmpty(),
                        source = cursor.getString(8).ifBlank { "Manuell" }
                    )
                )
            }
        }
        return out
    }

    fun countEntries(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_GLUCOSE", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun countEvents(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_EVENTS", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun dbFileSizeBytes(): Long {
        val wal = File("${dbFile.path}-wal")
        val baseSize = if (dbFile.exists()) dbFile.length() else 0L
        val walSize = if (wal.exists()) wal.length() else 0L
        return baseSize + walSize
    }

    companion object {
        private const val DB_NAME = "libreglance_log.db"
        private const val DB_VERSION = 1
        private const val TABLE_GLUCOSE = "glucose_entries"
        private const val TABLE_EVENTS = "care_events"
    }
}
