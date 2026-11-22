package com.libreglance.app

import com.libreglance.app.data.LibreLinkUpClient
import com.libreglance.app.model.TrendArrow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibreLinkUpClientTest {

    @Test
    fun sha256AccountIdMatchesKnownVector() {
        val hash = LibreLinkUpClient.sha256Hex("user-12345")
        assertEquals(64, hash.length)
        assertEquals(
            "43a2f41a7bffacce74013d74a2f459db5d69d38e061cb8d0e5e262102e2d98d7",
            hash
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            LibreLinkUpClient.sha256Hex("abc")
        )
        assertEquals("", LibreLinkUpClient.sha256Hex("   "))
    }

    @Test
    fun loginFollowsRegionRedirectAndFetchesGraphAndDelta() {
        val calls = mutableListOf<Pair<String, Map<String, String>>>()
        val nowMs = 1_730_000_000_000L

        val fakeTransport = object : LibreLinkUpClient.HttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: String?
            ): LibreLinkUpClient.HttpResult {
                calls.add(url to headers)
                return when {
                    url == "https://api.libreview.io/llu/auth/login" -> LibreLinkUpClient.HttpResult(
                        code = 200,
                        body = """{"status":0,"data":{"redirect":true,"region":"de"}}"""
                    )
                    url == "https://api-de.libreview.io/llu/auth/login" -> LibreLinkUpClient.HttpResult(
                        code = 200,
                        body = """
                            {
                              "status": 0,
                              "data": {
                                "user": { "id": "user-12345" },
                                "authTicket": { "token": "jwt-token-xyz", "expires": 1999999999 }
                              }
                            }
                        """.trimIndent()
                    )
                    url == "https://api-de.libreview.io/llu/connections" -> LibreLinkUpClient.HttpResult(
                        code = 200,
                        body = """
                            {
                              "status": 0,
                              "data": [
                                { "patientId": "pat-001", "firstName": "Max", "lastName": "Muster" }
                              ]
                            }
                        """.trimIndent()
                    )
                    url == "https://api-de.libreview.io/llu/connections/pat-001/graph" -> LibreLinkUpClient.HttpResult(
                        code = 200,
                        body = """
                            {
                              "status": 0,
                              "data": {
                                "connection": {
                                  "sensor": { "sn": "3MH00ABC123", "a": 1729500000 },
                                  "glucoseMeasurement": {
                                    "FactoryTimestamp": "11/10/2026 3:45:00 PM",
                                    "Timestamp": "11/10/2026 4:45:00 PM",
                                    "ValueInMgPerDl": 118,
                                    "TrendArrow": 4,
                                    "isHigh": false,
                                    "isLow": false
                                  }
                                },
                                "graphData": [
                                  {
                                    "FactoryTimestamp": "11/10/2026 3:40:00 PM",
                                    "Timestamp": "11/10/2026 4:40:00 PM",
                                    "ValueInMgPerDl": 112
                                  },
                                  {
                                    "FactoryTimestamp": "11/10/2026 3:44:00 PM",
                                    "Timestamp": "11/10/2026 4:44:00 PM",
                                    "ValueInMgPerDl": 115
                                  }
                                ]
                              }
                            }
                        """.trimIndent()
                    )
                    else -> LibreLinkUpClient.HttpResult(404, "{}")
                }
            }
        }

        val client = LibreLinkUpClient(fakeTransport)
        val outcome = client.fetchLatest(
            email = "test@example.com",
            password = "secret",
            initialSession = LibreLinkUpClient.SessionState(),
            preferredPatientId = "",
            nowMs = nowMs
        )

        assertTrue("Expected Success but got $outcome", outcome is LibreLinkUpClient.FetchOutcome.Success)
        val ok = outcome as LibreLinkUpClient.FetchOutcome.Success
        assertEquals("de", ok.session.region)
        assertEquals("Max Muster", ok.selectedPatient.displayName)
        assertEquals(118, ok.latestReading.mgDl)
        assertEquals(TrendArrow.RISING, ok.latestReading.trend)
        assertEquals(3, ok.latestReading.deltaMgDl)
        assertEquals("3MH00ABC123", ok.latestReading.sensorSerial)
        assertEquals(3, ok.graphPoints.size)

        // Verify Account-Id SHA-256 header was sent on the connections call
        val connHeaders = calls.first { it.first.endsWith("/llu/connections") }.second
        assertEquals(
            "43a2f41a7bffacce74013d74a2f459db5d69d38e061cb8d0e5e262102e2d98d7",
            connHeaders["Account-Id"]
        )
        assertEquals("Bearer jwt-token-xyz", connHeaders["Authorization"])
    }

    @Test
    fun autoUpgradesApiVersionOnHttp403MinimumVersion() {
        var attempts = 0
        val fakeTransport = object : LibreLinkUpClient.HttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: String?
            ): LibreLinkUpClient.HttpResult {
                attempts++
                if (headers["version"] == "4.17.0") {
                    return LibreLinkUpClient.HttpResult(
                        code = 403,
                        body = """{"data":{"minimumVersion":"4.19.0"},"status":920}"""
                    )
                }
                return when {
                    url.endsWith("/llu/auth/login") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":{"user":{"id":"u1"},"authTicket":{"token":"tok","expires":1999999999}}}"""
                    )
                    url.endsWith("/llu/connections") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":[{"patientId":"p1","firstName":"Anna","lastName":""}]}"""
                    )
                    else -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":{"connection":{"glucoseMeasurement":{"FactoryTimestamp":"11/10/2026 3:45:00 PM","ValueInMgPerDl":102,"TrendArrow":3}},"graphData":[]}}"""
                    )
                }
            }
        }

        val client = LibreLinkUpClient(fakeTransport)
        val outcome = client.fetchLatest(
            email = "a@b.de",
            password = "pw",
            initialSession = LibreLinkUpClient.SessionState(apiVersion = "4.17.0"),
            preferredPatientId = ""
        )

        assertTrue(outcome is LibreLinkUpClient.FetchOutcome.Success)
        val ok = outcome as LibreLinkUpClient.FetchOutcome.Success
        assertEquals("4.19.0", ok.session.apiVersion)
        assertEquals(102, ok.latestReading.mgDl)
        assertTrue(attempts >= 4)
    }

    @Test
    fun handlesStatus4TouContinueAutomatically() {
        val fakeTransport = object : LibreLinkUpClient.HttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: String?
            ): LibreLinkUpClient.HttpResult {
                return when {
                    url.endsWith("/llu/auth/login") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":4,"data":{"step":{"type":"tou"},"user":{"id":"u2"},"authTicket":{"token":"temp-tok","expires":1999999999}}}"""
                    )
                    url.endsWith("/auth/continue/tou") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":{"user":{"id":"u2"},"authTicket":{"token":"final-tok","expires":1999999999}}}"""
                    )
                    url.endsWith("/llu/connections") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":[{"patientId":"p2","firstName":"Tom"}]}"""
                    )
                    else -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":{"connection":{"glucoseMeasurement":{"FactoryTimestamp":"11/10/2026 3:45:00 PM","ValueInMgPerDl":95,"TrendArrow":3}},"graphData":[]}}"""
                    )
                }
            }
        }

        val client = LibreLinkUpClient(fakeTransport)
        val outcome = client.fetchLatest(
            email = "tom@example.com",
            password = "pw",
            initialSession = LibreLinkUpClient.SessionState(),
            preferredPatientId = "",
            autoAcceptTou = true
        )

        assertTrue(outcome is LibreLinkUpClient.FetchOutcome.Success)
        val ok = outcome as LibreLinkUpClient.FetchOutcome.Success
        assertEquals("final-tok", ok.session.token)
        assertEquals(95, ok.latestReading.mgDl)
    }

    @Test
    fun fetchesAllPatientsForMultiPersonWidgets() {
        val fakeTransport = object : LibreLinkUpClient.HttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: String?
            ): LibreLinkUpClient.HttpResult {
                return when {
                    url.endsWith("/llu/auth/login") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":{"user":{"id":"u-multi"},"authTicket":{"token":"tok-m","expires":1999999999}}}"""
                    )
                    url.endsWith("/llu/connections") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":[{"patientId":"p-mama","firstName":"Mama","lastName":""},{"patientId":"p-papa","firstName":"Papa","lastName":""}]}"""
                    )
                    url.endsWith("/llu/connections/p-mama/graph") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":{"connection":{"glucoseMeasurement":{"FactoryTimestamp":"11/10/2026 3:45:00 PM","ValueInMgPerDl":112,"TrendArrow":3}},"graphData":[]}}"""
                    )
                    url.endsWith("/llu/connections/p-papa/graph") -> LibreLinkUpClient.HttpResult(
                        200,
                        """{"status":0,"data":{"connection":{"glucoseMeasurement":{"FactoryTimestamp":"11/10/2026 3:45:00 PM","ValueInMgPerDl":208,"TrendArrow":4}},"graphData":[]}}"""
                    )
                    else -> LibreLinkUpClient.HttpResult(404, "{}")
                }
            }
        }

        val client = LibreLinkUpClient(fakeTransport)
        val outcome = client.fetchLatest(
            email = "family@example.com",
            password = "pw",
            initialSession = LibreLinkUpClient.SessionState(),
            preferredPatientId = "p-mama"
        )

        assertTrue(outcome is LibreLinkUpClient.FetchOutcome.Success)
        val ok = outcome as LibreLinkUpClient.FetchOutcome.Success
        assertEquals(2, ok.patients.size)
        assertEquals(2, ok.patientData.size)
        assertEquals(112, ok.patientData["p-mama"]?.first?.mgDl)
        assertEquals(208, ok.patientData["p-papa"]?.first?.mgDl)
        assertEquals(TrendArrow.RISING, ok.patientData["p-papa"]?.first?.trend)
    }
}
