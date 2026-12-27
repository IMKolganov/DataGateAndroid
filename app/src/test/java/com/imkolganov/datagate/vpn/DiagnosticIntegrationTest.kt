package com.imkolganov.datagate.vpn

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticIntegrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val policy = """{"schemaVersion":1,"diagnosticsEnabled":true,"connectionReportsEnabled":true,
        "failureReportsEnabled":true,"automaticFailoverEnabled":true,"sameServerRetryCount":1,
        "maxAlternativeServers":3,"maxRecoveryDurationSeconds":60,"policyCacheSeconds":3600,
        "successfulSessionSampleRate":1,"vpnHandshakeTimeoutMs":15000,"maxBatchReports":50,"maxReportBytes":32768}"""

    @Test
    fun legacyPolicySurvivesProcessRestart() {
        var calls = 0
        repeat(2) {
            val client = DiagnosticClient(folder.root, "1.0.21", "16") { _, _ ->
                calls++
                DiagnosticQueue.Response(404, "")
            }
            client.tick()
            assertNull(client.policy())
        }
        assertEquals(1, calls)
    }

    @Test
    fun offlineRestartPersistsOnlyFailuresWithoutSwitchingOrUploading() {
        DiagnosticClient(folder.root, "1", "16") { _, _ -> DiagnosticQueue.Response(200, policy) }.tick()
        val cache = java.io.File(folder.root, "policy")
        for (age in listOf(2L, 192L)) {
            assertTrue(cache.setLastModified(System.currentTimeMillis() - age * 3600000))
            val client = DiagnosticClient(folder.root, "1", "16") { path, _ ->
                assertEquals("policy", path)
                DiagnosticQueue.Response(503, "")
            }
            client.tick()
            assertNull(client.policy())
            val session = ConnectionTrace(true, client::record)
            session.event("ConnectionRequested")
            session.finish("ConnectionFailed", "NetworkUnavailable")
            client.tick()
            assertEquals(1, java.io.File(folder.root, "reports").listFiles()!!.size)
        }
    }

    @Test
    fun invalidPolicyNeverEnablesRecovery() {
        for (invalid in listOf("{}", policy.replace("60,", "0,"), policy.replace("schemaVersion\":1", "schemaVersion\":2"))) {
            assertTrue(runCatching { DiagnosticPolicy.parse(invalid) }.isFailure)
        }
        assertFalse(DiagnosticPolicy.parse(policy.replace("diagnosticsEnabled\":true", "diagnosticsEnabled\":false")).recovery.enabled)
    }

    @Test
    fun retryDelayPersistsAndReplayKeepsReportIds() {
        val bodies = mutableListOf<String>()
        val now = System.currentTimeMillis()
        fun client() = DiagnosticClient(folder.root, "1.0.21", "16") { path, body ->
            if (path == "policy") DiagnosticQueue.Response(200, policy)
            else {
                bodies += body!!
                if (bodies.size == 1) DiagnosticQueue.Response(429, "", 90)
                else DiagnosticQueue.Response(200, """{"disabled":true}""")
            }
        }
        val first = client()
        first.tick(now)
        val session = ConnectionTrace(true, first::record)
        session.event("ConnectionRequested")
        session.selected(45, "OpenVpn")
        session.failedAttempt("VpnHandshakeTimeout")
        session.switching(51)
        session.selected(51, "Xray")
        session.connected(1000)
        session.connected(2000)
        session.lost(3500, "NetworkUnavailable")
        session.finish("UserDisconnected", "UserCancelled")
        first.tick(now)
        val second = client()
        second.tick(now + 80000)
        assertEquals(1, bodies.size)
        second.tick(now + 91000)
        assertNull(second.policy())
        assertEquals(2, bodies.size)
        fun reports(index: Int): List<JSONObject> {
            val array = JSONObject(bodies[index]).getJSONArray("reports")
            return (0 until array.length()).map { array.getJSONObject(it) }
        }
        val events = reports(0)
        assertEquals(events.map { it.getString("reportId") }.toSet(), reports(1).map { it.getString("reportId") }.toSet())
        assertEquals(1, events.map { it.getString("connectionSessionId") }.distinct().size)
        assertEquals(1, events.count { it.getString("eventType") == "ConnectionEstablished" })
        assertEquals(1, events.count { it.getString("eventType") == "FailoverSucceeded" })
        assertEquals(2500L, events.single { it.getString("eventType") == "ConnectionLost" }
            .getJSONObject("connection").getLong("connectedDurationMs"))
    }

    @Test
    fun sampledOutSuccessStillReportsFailures() {
        var body = ""
        val client = DiagnosticClient(folder.root, "1", "16") { path, data ->
            if (path == "policy") DiagnosticQueue.Response(200, policy.replace("SampleRate\":1", "SampleRate\":0"))
            else { body = data!!; DiagnosticQueue.Response(503, "") }
        }
        client.tick()
        val trace = ConnectionTrace(true, client::record)
        trace.event("ConnectionRequested")
        trace.finish("AllServersFailed", "AllServersFailed")
        trace.finish("ConnectionFailed", "Unknown")
        client.tick()
        assertTrue(body.contains("AllServersFailed"))
        assertFalse(body.contains("ConnectionRequested"))
        assertFalse(body.contains("ConnectionFailed"))
    }

    @Test
    fun handshakeRequiresStopAcknowledgementAndRespectsCancel() = kotlinx.coroutines.runBlocking {
        val first = com.imkolganov.datagate.servers.BestServerResult(45, countConnectedClients = 0, isDefault = true)
        val second = first.copy(serverId = 51)
        val config = DiagnosticPolicy.parse(policy).copy(handshakeMs = 1,
            recovery = RecoveryPlanner.Policy(enabled = true, retries = 0))
        for (cancel in listOf(false, true)) {
            val stop = kotlinx.coroutines.CompletableDeferred<Unit>()
            val restarted = kotlinx.coroutines.CompletableDeferred<Int>()
            val events = mutableListOf<String>()
            val coordinator = CatalogRecovery(
                networkAvailable = { true }, stopEngine = { stop.complete(Unit) },
                candidates = { listOf(first, second) }, restart = { restarted.complete(it.serverId) },
                clock = { 100L }, policy = { config }, foreground = { true },
                emit = { event, _, _ -> events += event.getString("eventType") }, scope = this,
            )
            coordinator.begin(true)
            coordinator.selected(first)
            coordinator.started()
            kotlinx.coroutines.withTimeout(1000) { stop.await() }
            assertFalse(restarted.isCompleted)
            if (cancel) coordinator.cancel()
            coordinator.status("DISCONNECTED")
            kotlinx.coroutines.yield()
            if (cancel) {
                assertFalse(restarted.isCompleted)
                assertEquals("UserCancelled", events.last())
            } else {
                assertEquals(51, kotlinx.coroutines.withTimeout(1000) { restarted.await() })
                assertEquals("FailoverStarted", events.last())
            }
        }
    }

    @Test
    fun manualAndOfflineDoNotStopEngine() = kotlinx.coroutines.runBlocking {
        val server = com.imkolganov.datagate.servers.BestServerResult(45, countConnectedClients = 0, isDefault = true)
        var stops = 0
        val coordinator = CatalogRecovery(
            networkAvailable = { false }, stopEngine = { stops++ },
            candidates = { error("no catalog expected") }, restart = { error("must not switch") },
            clock = { 100L }, policy = { DiagnosticPolicy.parse(policy).copy(handshakeMs = 1) },
            foreground = { true }, emit = { _, _, _ -> }, scope = this,
        )
        for (auto in listOf(true, false)) {
            coordinator.begin(auto)
            coordinator.selected(server)
            coordinator.started()
            kotlinx.coroutines.delay(10)
            coordinator.cancel()
        }
        assertEquals(0, stops)
    }

    @Test
    fun lostNetworkAtDeadlineDoesNotBlockLaterRecovery() = kotlinx.coroutines.runBlocking {
        val first = com.imkolganov.datagate.servers.BestServerResult(4, countConnectedClients = 0, isDefault = true)
        val checked = kotlinx.coroutines.CompletableDeferred<Unit>()
        var online = false
        var fetched = false
        val coordinator = CatalogRecovery(
            networkAvailable = { checked.complete(Unit); online }, stopEngine = { error("no stop") },
            candidates = { fetched = true; throw java.io.IOException() }, restart = { error("no restart") },
            clock = { 10L }, policy = { DiagnosticPolicy.parse(policy).copy(handshakeMs = 1) },
            foreground = { true }, emit = { _, _, _ -> }, scope = this,
        )
        coordinator.begin(true)
        coordinator.selected(first)
        coordinator.started()
        kotlinx.coroutines.withTimeout(1000) { checked.await() }
        online = true
        coordinator.status("RECONNECTING")
        coroutineContext[kotlinx.coroutines.Job]!!.children.toList().forEach { it.join() }
        assertTrue(fetched)
    }

    @Test
    fun stopAcknowledgementCannotExtendRecoveryBudget() = kotlinx.coroutines.runBlocking {
        val first = com.imkolganov.datagate.servers.BestServerResult(4, countConnectedClients = 0, isDefault = true)
        val stopped = kotlinx.coroutines.CompletableDeferred<Unit>()
        var now = 100L
        var restarted = false
        val events = mutableListOf<String>()
        val coordinator = CatalogRecovery(
            networkAvailable = { true }, stopEngine = { stopped.complete(Unit) },
            candidates = { listOf(first.copy(serverId = 5)) }, restart = { restarted = true },
            clock = { now }, policy = { DiagnosticPolicy.parse(policy).copy(handshakeMs = 1) },
            foreground = { true }, emit = { e, _, _ -> events += e.getString("eventType") }, scope = this,
        )
        coordinator.begin(true)
        coordinator.selected(first)
        coordinator.started()
        kotlinx.coroutines.withTimeout(1000) { stopped.await() }
        now += 60000
        coordinator.status("DISCONNECTED")
        coroutineContext[kotlinx.coroutines.Job]!!.children.toList().forEach { it.join() }
        assertFalse(restarted)
        assertEquals("RecoveryBudgetExhausted", events.last())
    }

    @Test
    fun engineEventsAndTerminalErrorsAreDeduplicated() = kotlinx.coroutines.runBlocking {
        val first = com.imkolganov.datagate.servers.BestServerResult(4, countConnectedClients = 0, isDefault = true)
        val events = mutableListOf<String>()
        val coordinator = CatalogRecovery(
            networkAvailable = { true }, stopEngine = { error("stop") },
            candidates = { error("fetch") }, restart = { error("restart") },
            clock = { 100L }, policy = { DiagnosticPolicy.parse(policy) },
            foreground = { true }, emit = { e, _, _ -> events += e.getString("eventType") }, scope = this,
        )
        coordinator.begin(true)
        coordinator.preparationFailed()
        assertEquals("ServerSelectionFailed", events.last())
        coordinator.begin(true)
        coordinator.selected(first)
        coordinator.preparationFailed()
        assertEquals("ConfigurationFailed", events.last())
        for ((status, terminal) in mapOf("AUTH_FAILED" to "AuthenticationFailed", "ERROR" to "ConnectionFailed",
            "TUN_SETUP_FAILED" to "AdapterCreationFailed", "DISCONNECTED" to "ConnectionFailed")) {
            coordinator.begin(true)
            coordinator.selected(first)
            coordinator.started()
            coordinator.status(status)
            val count = events.size
            coordinator.status("DISCONNECTED")
            assertEquals(terminal, events.last())
            assertEquals(count, events.size)
        }
        events.clear()
        coordinator.begin(true)
        coordinator.selected(first)
        coordinator.started()
        listOf("CONNECTED", "CONNECTED", "NETWORK_CHANGED", "WAITING_NETWORK", "CONNECTING",
            "RECONNECTING", "CONNECTED", "PAUSED").forEach(coordinator::status)
        coordinator.cancel()
        for (type in listOf("ConnectionEstablished", "NetworkChanged", "NetworkLost", "NetworkRestored",
            "ConnectionLost", "ReconnectSucceeded", "UserDisconnected")) assertEquals(type, 1, events.count { it == type })
    }

    @Test
    fun rateLimitThenSplitThenLegacyStopsAllUploads() {
        var calls = 0
        val sizes = mutableListOf<Int>()
        val client = DiagnosticClient(folder.root, "1", "16") { path, body ->
            calls++
            if (path == "policy") {
                if (calls == 1) DiagnosticQueue.Response(429, "", 90)
                else DiagnosticQueue.Response(200, policy)
            } else {
                sizes += JSONObject(body!!).getJSONArray("reports").length()
                DiagnosticQueue.Response(if (sizes.size == 1) 413 else 404, "")
            }
        }
        val now = System.currentTimeMillis()
        client.tick(now)
        client.tick(now + 89000)
        assertEquals(1, calls)
        client.tick(now + 90000)
        val session = ConnectionTrace(true, client::record)
        session.event("ConnectionRequested")
        session.selected(7, "OpenVPN")
        repeat(3) { client.tick(now + 95000) }
        assertEquals(listOf(2, 1), sizes)
        assertNull(client.policy())
        assertTrue(java.io.File(folder.root, "reports").listFiles()!!.isEmpty())
    }

    @Test
    fun recoveryBoundariesAndRealTimeouts() = kotlinx.coroutines.runBlocking {
        val first = com.imkolganov.datagate.servers.BestServerResult(4, countConnectedClients = 0, isDefault = true)
        val config = DiagnosticPolicy.parse(policy).copy(handshakeMs = 1)
        val cases = mapOf(
            "empty" to "NoEligibleServers", "all" to "AllServersFailed", "deadline" to "RecoveryBudgetExhausted",
            "network" to "ConnectionFailed", "policy" to "RecoveryBudgetExhausted", "retry" to "ReconnectStarted",
            "catalog timeout" to "NonFatalError", "stop timeout" to "ConnectionFailed",
        )
        // Run both real watchdog timeouts concurrently. The other cases acknowledge immediately.
        cases.map { (scenario, expected) ->
            run {
                val events = mutableListOf<String>()
                var now = 100L
                var online = true
                var current: DiagnosticPolicy? = if (scenario == "all")
                    config.copy(recovery = config.recovery.copy(retries = 0)) else config
                lateinit var coordinator: CatalogRecovery
                coordinator = CatalogRecovery(
                    networkAvailable = { online },
                    stopEngine = {
                        if (scenario == "network") online = false
                        if (scenario == "policy") current = null
                        if (scenario != "stop timeout") coordinator.status("DISCONNECTED")
                    },
                    candidates = {
                        if (scenario == "catalog timeout") kotlinx.coroutines.awaitCancellation()
                        if (scenario == "deadline") now += 60000
                        if (scenario == "empty") emptyList() else listOf(first)
                    },
                    restart = { assertEquals("retry", scenario); assertEquals(first.serverId, it.serverId) },
                    clock = { now }, policy = { current }, foreground = { true },
                    emit = { e, _, _ -> events += e.getString("eventType") }, scope = this@runBlocking,
                )
                coordinator.begin(true)
                coordinator.selected(first)
                coordinator.started()
                Triple(scenario, expected, events)
            }
        }.let { results ->
            coroutineContext[kotlinx.coroutines.Job]!!.children.toList().forEach { it.join() }
            results.forEach { (scenario, expected, events) -> assertEquals(scenario, expected, events.last()) }
        }
    }
}
