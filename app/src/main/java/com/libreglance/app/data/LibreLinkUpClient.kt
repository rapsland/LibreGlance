package com.libreglance.app.data

import com.libreglance.app.model.GlucoseMath
import com.libreglance.app.model.GlucosePoint
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.PatientInfo
import com.libreglance.app.model.TrendArrow
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

/**
 * Pure Kotlin LibreLinkUp API client modeled directly on the verified LibreLinkUp
 * protocol (v4.17.0+, SHA-256 Account-Id header, automatic region redirect,
 * HTTP 403 minimumVersion self-healing, and status=4 TOU/PP step handling).
 */
class LibreLinkUpClient(
    private val transport: HttpTransport = UrlConnectionTransport()
) {
    interface HttpTransport {
        fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String? = null
        ): HttpResult
    }

    data class HttpResult(
        val code: Int,
        val body: String?,
        val message: String? = null
    )

    data class SessionState(
        val token: String = "",
        val tokenExpireMs: Long = 0L,
        val userId: String = "",
        val region: String = "",
        val topLevelDomain: String = "io",
        val apiVersion: String = DEFAULT_VERSION
    )

    sealed class FetchOutcome {
        data class Success(
            val session: SessionState,
            val patients: List<PatientInfo>,
            val selectedPatient: PatientInfo,
            val latestReading: GlucoseReading,
            val graphPoints: List<GlucosePoint>,
            val patientData: Map<String, Pair<GlucoseReading, List<GlucosePoint>>> = emptyMap()
        ) : FetchOutcome()

        data class Error(
            val session: SessionState,
            val message: String,
            val httpCode: Int = -1,
            val isRateLimited: Boolean = false
        ) : FetchOutcome()
    }

    fun fetchLatest(
        email: String,
        password: String,
        initialSession: SessionState,
        preferredPatientId: String,
        autoAcceptTou: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
        additionalPatientIds: Set<String> = emptySet()
    ): FetchOutcome {
        if (email.isBlank() || password.isBlank()) {
            return FetchOutcome.Error(initialSession, "Bitte LibreLinkUp E-Mail und Passwort eingeben.")
        }

        var session = initialSession
        val needsLogin = session.token.isBlank() ||
            session.userId.isBlank() ||
            session.tokenExpireMs <= nowMs + 60_000L

        if (needsLogin) {
            when (val auth = login(email.trim(), password, session, autoAcceptTou)) {
                is AuthOutcome.Ok -> session = auth.session
                is AuthOutcome.Fail -> return FetchOutcome.Error(
                    session = auth.session,
                    message = auth.message,
                    httpCode = auth.code,
                    isRateLimited = auth.code == 429
                )
            }
        }

        // 1. Fetch patient connections
        var connResp = requestWithVersionRetry(
            method = "GET",
            endpoint = CONNECTIONS_ENDPOINT,
            session = session,
            body = null
        )
        session = connResp.session

        // If token became invalid (401/403), re-authenticate once
        if (connResp.http.code == 401 || connResp.http.code == 403) {
            val freshSession = session.copy(token = "", tokenExpireMs = 0L)
            when (val auth = login(email.trim(), password, freshSession, autoAcceptTou)) {
                is AuthOutcome.Ok -> {
                    session = auth.session
                    connResp = requestWithVersionRetry("GET", CONNECTIONS_ENDPOINT, session, null)
                    session = connResp.session
                }
                is AuthOutcome.Fail -> return FetchOutcome.Error(
                    auth.session, auth.message, auth.code, auth.code == 429
                )
            }
        }

        if (connResp.http.code != HttpURLConnection.HTTP_OK) {
            return FetchOutcome.Error(
                session = session,
                message = formatHttpError("Verbindungen", connResp.http),
                httpCode = connResp.http.code,
                isRateLimited = connResp.http.code == 429
            )
        }

        val connJson = parseJsonSafe(connResp.http.body)
            ?: return FetchOutcome.Error(session, "Ungültige Antwort von LibreLinkUp (Verbindungen).")

        val connStatus = connJson.intVal("status") ?: 0
        if (connStatus != 0) {
            return FetchOutcome.Error(session, extractApiError(connJson, connStatus))
        }

        val patients = parsePatients(connJson)
        if (patients.isEmpty()) {
            return FetchOutcome.Error(
                session,
                "Keine Libre 3 Verbindung gefunden. Bitte in der Libre 3 App unter 'Verbundene Apps' LibreLinkUp aktivieren und die Einladung annehmen."
            )
        }

        val selectedPatient = patients.firstOrNull { it.id == preferredPatientId } ?: patients.first()

        // 2. Fetch patient graph & latest measurement
        val graphEndpoint = String.format(Locale.US, GRAPH_ENDPOINT_TEMPLATE, selectedPatient.id)
        val graphResp = requestWithVersionRetry("GET", graphEndpoint, session, null)
        session = graphResp.session

        if (graphResp.http.code != HttpURLConnection.HTTP_OK) {
            return FetchOutcome.Error(
                session = session,
                message = formatHttpError("Messwerte", graphResp.http),
                httpCode = graphResp.http.code,
                isRateLimited = graphResp.http.code == 429
            )
        }

        val graphJson = parseJsonSafe(graphResp.http.body)
            ?: return FetchOutcome.Error(session, "Ungültige Antwort von LibreLinkUp (Verlauf).")

        val graphStatus = graphJson.intVal("status") ?: 0
        if (graphStatus != 0) {
            return FetchOutcome.Error(session, extractApiError(graphJson, graphStatus))
        }

        val parsed = parseGraphResponse(graphJson, nowMs)
            ?: return FetchOutcome.Error(
                session,
                "Kein aktueller Glukosewert vorhanden. Bitte prüfen, ob die Libre 3 App aktiv Daten sendet."
            )

        val allPatientData = LinkedHashMap<String, Pair<GlucoseReading, List<GlucosePoint>>>()
        allPatientData[selectedPatient.id] = parsed

        // 3. Also fetch secondary patients for multi-person widgets (all if <= 4 patients, or explicitly bound to widgets)
        val secondaryPatients = patients.filter { p ->
            p.id != selectedPatient.id && (patients.size <= 4 || p.id in additionalPatientIds)
        }
        for (extraPatient in secondaryPatients) {
            val extraEndpoint = String.format(Locale.US, GRAPH_ENDPOINT_TEMPLATE, extraPatient.id)
            val extraResp = requestWithVersionRetry("GET", extraEndpoint, session, null)
            session = extraResp.session
            if (extraResp.http.code == 429) break
            if (extraResp.http.code != HttpURLConnection.HTTP_OK) continue
            val extraJson = parseJsonSafe(extraResp.http.body) ?: continue
            if ((extraJson.intVal("status") ?: 0) != 0) continue
            val extraParsed = parseGraphResponse(extraJson, nowMs) ?: continue
            allPatientData[extraPatient.id] = extraParsed
        }

        return FetchOutcome.Success(
            session = session,
            patients = patients,
            selectedPatient = selectedPatient,
            latestReading = parsed.first,
            graphPoints = parsed.second,
            patientData = allPatientData
        )
    }

    private sealed class AuthOutcome {
        data class Ok(val session: SessionState) : AuthOutcome()
        data class Fail(val session: SessionState, val message: String, val code: Int = -1) : AuthOutcome()
    }

    private fun login(
        email: String,
        password: String,
        initialSession: SessionState,
        autoAcceptTou: Boolean,
        depth: Int = 0
    ): AuthOutcome {
        if (depth > 3) {
            return AuthOutcome.Fail(initialSession, "Zu viele Weiterleitungen beim LibreLinkUp-Login.")
        }

        val payload = MiniJson.encodeObject(mapOf("email" to email, "password" to password))
        val resp = requestWithVersionRetry(
            method = "POST",
            endpoint = LOGIN_ENDPOINT,
            session = initialSession.copy(token = ""),
            body = payload
        )
        var session = resp.session

        if (resp.http.code != HttpURLConnection.HTTP_OK) {
            return AuthOutcome.Fail(session, formatHttpError("Login", resp.http), resp.http.code)
        }

        val root = parseJsonSafe(resp.http.body)
            ?: return AuthOutcome.Fail(session, "Ungültige Login-Antwort von LibreLinkUp.")

        val status = root.intVal("status") ?: -1
        val data = root.obj("data")

        // Handle region redirect even on status 0 or status 4
        if (data != null && data.boolVal("redirect") == true) {
            val newRegion = data.str("region").orEmpty().trim()
            if (newRegion.isNotEmpty() && newRegion != session.region) {
                return login(email, password, session.copy(region = newRegion), autoAcceptTou, depth + 1)
            }
        }

        if (status == 4 && data != null) {
            return handleStatus4Step(data, session, autoAcceptTou, lastType = "")
        }

        if (status != 0 || data == null) {
            val msg = when (status) {
                2 -> "E-Mail oder Passwort falsch (Status 2). Bitte LibreLinkUp-Follower-Konto prüfen."
                else -> extractApiError(root, status)
            }
            return AuthOutcome.Fail(session, msg, status)
        }

        session = extractSessionFromData(data, session)
        if (session.token.isBlank()) {
            return AuthOutcome.Fail(session, "Kein Zugriffstoken von LibreLinkUp erhalten.")
        }
        return AuthOutcome.Ok(session)
    }

    private fun handleStatus4Step(
        data: Map<String, Any?>,
        initialSession: SessionState,
        autoAcceptTou: Boolean,
        lastType: String
    ): AuthOutcome {
        var session = extractSessionFromData(data, initialSession)
        val step = data.obj("step")
        val stepType = step?.str("type").orEmpty()

        if (session.token.isBlank() || stepType.isBlank()) {
            return AuthOutcome.Fail(
                session,
                "Nutzungsbedingungen müssen in der LibreLinkUp-App bestätigt werden (Status 4).",
                4
            )
        }

        val canAccept = (stepType == "pp" && lastType != "pp") ||
            (stepType == "tou" && autoAcceptTou && lastType != "tou")
        if (!canAccept) {
            return AuthOutcome.Fail(
                session,
                "Bitte Nutzungsbedingungen ($stepType) in LibreLinkUp akzeptieren.",
                4
            )
        }

        val resp = requestWithVersionRetry(
            method = "POST",
            endpoint = ACCEPT_ENDPOINT_PREFIX + stepType,
            session = session,
            body = null
        )
        session = resp.session
        if (resp.http.code != HttpURLConnection.HTTP_OK) {
            return AuthOutcome.Fail(session, formatHttpError("Bestätigung ($stepType)", resp.http), resp.http.code)
        }

        val nextRoot = parseJsonSafe(resp.http.body)
            ?: return AuthOutcome.Fail(session, "Ungültige Antwort bei Bestätigung ($stepType).")
        val nextStatus = nextRoot.intVal("status") ?: -1
        val nextData = nextRoot.obj("data")

        if (nextStatus == 4 && nextData != null) {
            return handleStatus4Step(nextData, session, autoAcceptTou, lastType = stepType)
        }
        if (nextStatus == 0 && nextData != null) {
            session = extractSessionFromData(nextData, session)
            if (session.token.isNotBlank()) return AuthOutcome.Ok(session)
        }
        return AuthOutcome.Fail(session, extractApiError(nextRoot, nextStatus), nextStatus)
    }

    private data class RequestWithSession(
        val session: SessionState,
        val http: HttpResult
    )

    private fun requestWithVersionRetry(
        method: String,
        endpoint: String,
        session: SessionState,
        body: String?
    ): RequestWithSession {
        val url = buildUrl(session.region, session.topLevelDomain, endpoint)
        val first = transport.request(method, url, buildHeaders(session), body)

        // Self-heal HTTP 403 minimumVersion bump: {"data":{"minimumVersion":"4.18.0"},"status":920}
        if (first.code == HttpURLConnection.HTTP_FORBIDDEN && !first.body.isNullOrBlank()) {
            val minVersion = extractMinimumVersion(first.body)
            if (minVersion != null && minVersion != session.apiVersion) {
                val upgraded = session.copy(apiVersion = minVersion)
                val second = transport.request(method, url, buildHeaders(upgraded), body)
                return RequestWithSession(upgraded, second)
            }
        }
        return RequestWithSession(session, first)
    }

    private fun extractSessionFromData(data: Map<String, Any?>, current: SessionState): SessionState {
        val userId = data.obj("user")?.str("id").takeUnless { it.isNullOrBlank() } ?: current.userId
        val ticket = data.obj("authTicket")
        val token = ticket?.str("token").takeUnless { it.isNullOrBlank() } ?: current.token
        val expiresSec = ticket?.longVal("expires") ?: 0L
        val expireMs = if (expiresSec > 0L) expiresSec * 1000L else current.tokenExpireMs
        return current.copy(
            token = token,
            tokenExpireMs = expireMs,
            userId = userId
        )
    }

    private fun formatHttpError(stage: String, http: HttpResult): String {
        return when (http.code) {
            429 -> "Zu viele Anfragen (HTTP 429) – Abruf wird kurz pausiert."
            401, 403 -> "$stage fehlgeschlagen (HTTP ${http.code}). Bitte Zugangsdaten prüfen."
            -1 -> http.message ?: "Netzwerkfehler bei $stage."
            else -> "$stage fehlgeschlagen (HTTP ${http.code})."
        }
    }

    private fun extractApiError(root: Map<String, Any?>, status: Int): String {
        val errMsg = root.obj("error")?.str("message")
            ?: root.obj("data")?.str("message")
            ?: "LibreLinkUp Fehler (Status $status)"
        return errMsg
    }

    companion object {
        const val DEFAULT_VERSION = "4.17.0"
        const val LOGIN_ENDPOINT = "/llu/auth/login"
        const val CONNECTIONS_ENDPOINT = "/llu/connections"
        const val GRAPH_ENDPOINT_TEMPLATE = "/llu/connections/%s/graph"
        const val ACCEPT_ENDPOINT_PREFIX = "/auth/continue/"

        fun buildUrl(region: String, tld: String, endpoint: String): String {
            val safeTld = tld.trim().ifEmpty { "io" }
            val host = if (region.trim().isEmpty()) {
                "https://api.libreview.$safeTld"
            } else {
                "https://api-${region.trim().lowercase(Locale.US)}.libreview.$safeTld"
            }
            return host + endpoint
        }

        fun buildHeaders(session: SessionState): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            map["product"] = "llu.android"
            map["version"] = session.apiVersion.ifBlank { DEFAULT_VERSION }
            map["Accept"] = "application/json"
            map["Content-Type"] = "application/json"
            map["cache-control"] = "no-cache"
            map["Account-Id"] = sha256Hex(session.userId)
            if (session.token.isNotBlank()) {
                map["Authorization"] = "Bearer ${session.token}"
            }
            return map
        }

        fun sha256Hex(value: String): String {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return ""
            val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format(Locale.US, "%02x", b))
            }
            return sb.toString()
        }

        fun extractMinimumVersion(errorBody: String): String? {
            val obj = parseJsonSafe(errorBody) ?: return null
            val minVer = obj.obj("data")?.str("minimumVersion")?.trim()
            return minVer?.takeIf { it.isNotEmpty() }
        }

        fun parseTimestampMs(factoryUtc: String?, localTimestamp: String?): Long {
            val utcMs = parseLibreDate(factoryUtc, TimeZone.getTimeZone("UTC"))
            if (utcMs > 0L) return utcMs
            val localMs = parseLibreDate(localTimestamp, TimeZone.getDefault())
            return if (localMs > 0L) localMs else System.currentTimeMillis()
        }

        private fun parseLibreDate(raw: String?, tz: TimeZone): Long {
            if (raw.isNullOrBlank()) return 0L
            return try {
                val fmt = SimpleDateFormat("M/d/y h:m:s a", Locale.ENGLISH)
                fmt.timeZone = tz
                fmt.parse(raw.trim())?.time ?: 0L
            } catch (_: Exception) {
                0L
            }
        }

        fun parsePatients(connRoot: Map<String, Any?>): List<PatientInfo> {
            val arr = connRoot.arr("data") ?: return emptyList()
            val list = ArrayList<PatientInfo>(arr.size)
            for (item in arr) {
                val obj = item as? Map<*, *> ?: continue
                @Suppress("UNCHECKED_CAST")
                val typed = obj as Map<String, Any?>
                val id = typed.str("patientId")?.trim().orEmpty()
                if (id.isEmpty()) continue
                val first = typed.str("firstName").orEmpty().trim()
                val last = typed.str("lastName").orEmpty().trim()
                val name = "$first $last".trim().ifEmpty { id.take(8) }
                list.add(PatientInfo(id = id, displayName = name))
            }
            return list
        }

        fun parseGraphResponse(
            graphRoot: Map<String, Any?>,
            nowMs: Long = System.currentTimeMillis()
        ): Pair<GlucoseReading, List<GlucosePoint>>? {
            val data = graphRoot.obj("data") ?: return null
            val connection = data.obj("connection") ?: return null
            val measurement = connection.obj("glucoseMeasurement") ?: return null

            val mgDl = measurement.intVal("ValueInMgPerDl") ?: return null
            if (!GlucoseMath.isValidMgDl(mgDl)) return null

            val tsMs = parseTimestampMs(
                measurement.str("FactoryTimestamp"),
                measurement.str("Timestamp")
            )
            val trend = TrendArrow.fromCode(measurement.intVal("TrendArrow"))
            val sensor = connection.obj("sensor")
            val serial = sensor?.str("sn").orEmpty()
            val sensorStart = sensor?.longVal("a") ?: 0L

            val points = ArrayList<GlucosePoint>()
            val graphArr = data.arr("graphData")
            if (graphArr != null) {
                for (entry in graphArr) {
                    @Suppress("UNCHECKED_CAST")
                    val obj = entry as? Map<String, Any?> ?: continue
                    val ptVal = obj.intVal("ValueInMgPerDl") ?: continue
                    if (!GlucoseMath.isValidMgDl(ptVal)) continue
                    val ptTs = parseTimestampMs(obj.str("FactoryTimestamp"), obj.str("Timestamp"))
                    points.add(GlucosePoint(timestampMs = ptTs, mgDl = ptVal))
                }
            }
            // Ensure latest reading is included at the tail
            if (points.none { it.timestampMs == tsMs }) {
                points.add(GlucosePoint(timestampMs = tsMs, mgDl = mgDl))
            }
            points.sortBy { it.timestampMs }

            val baseReading = GlucoseReading(
                mgDl = mgDl,
                timestampMs = tsMs,
                trend = trend,
                sensorSerial = serial,
                sensorStartEpochSec = sensorStart,
                isHighFlag = measurement.boolVal("isHigh") ?: false,
                isLowFlag = measurement.boolVal("isLow") ?: false,
                receivedAtMs = nowMs
            )
            val delta = GlucoseMath.computeDeltaMgDl(baseReading, points)
            return baseReading.copy(deltaMgDl = delta) to points
        }

        private fun parseJsonSafe(raw: String?): Map<String, Any?>? {
            if (raw.isNullOrBlank()) return null
            return try {
                MiniJson.parseObject(raw)
            } catch (_: Exception) {
                null
            }
        }
    }

    class UrlConnectionTransport(
        private val connectTimeoutMs: Int = 10_000,
        private val readTimeoutMs: Int = 20_000
    ) : HttpTransport {
        override fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?
        ): HttpResult {
            var conn: HttpURLConnection? = null
            return try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    doInput = true
                    headers.forEach { (k, v) -> setRequestProperty(k, v) }
                    if (method == "POST") {
                        doOutput = true
                        val bytes = (body ?: "").toByteArray(Charsets.UTF_8)
                        outputStream.use { it.write(bytes) }
                    }
                }
                val code = conn.responseCode
                val msg = conn.responseMessage
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.let { rawStream ->
                    val decoded = if (conn.contentEncoding?.equals("gzip", ignoreCase = true) == true) {
                        GZIPInputStream(rawStream)
                    } else {
                        rawStream
                    }
                    decoded.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                HttpResult(code = code, body = text, message = msg)
            } catch (ex: IOException) {
                HttpResult(code = -1, body = null, message = ex.message ?: "Verbindungsfehler")
            } catch (ex: Exception) {
                HttpResult(code = -1, body = null, message = ex.message ?: "Unbekannter Fehler")
            } finally {
                conn?.disconnect()
            }
        }
    }
}
