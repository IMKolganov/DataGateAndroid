package com.imkolganov.datagate.vpn

import com.imkolganov.datagate.servers.BestServerResult
import kotlinx.coroutines.*

/** Main-thread owner. The existing engine owns reconnect until a foreground handshake times out. */
internal class CatalogRecovery(
    private val networkAvailable: () -> Boolean,
    private val stopEngine: () -> Unit,
    private val candidates: suspend () -> List<BestServerResult>,
    private val restart: suspend (BestServerResult) -> Unit,
    private val clock: () -> Long,
    private val policy: () -> DiagnosticPolicy? = { ClientDiagnostics.policy },
    private val foreground: () -> Boolean = { ClientDiagnostics.foreground },
    private val emit: (org.json.JSONObject, Boolean, Double) -> Unit = ClientDiagnostics::send,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private var timer: Job? = null
    private var stopped: CompletableDeferred<Unit>? = null
    private var trace: ConnectionTrace? = null
    private var automatic = false
    private var waitingNetwork = false
    private var issued = false
    private var original = 0
    private var since = 0L
    private var retries = 0
    private val failed = mutableSetOf<Int>()

    fun begin(auto: Boolean) {
        cancel()
        automatic = auto
        issued = false
        waitingNetwork = false
        reset()
        trace = ConnectionTrace(auto, emit).also { it.event("ConnectionRequested") }
    }

    private fun reset() {
        original = 0
        since = 0
        retries = 0
        failed.clear()
    }

    fun selected(server: BestServerResult) {
        if (original == 0) original = server.serverId
        issued = false
        trace?.selected(server.serverId, if (server.serverType.name == "OpenVpn") "OpenVPN" else server.serverType.name)
    }

    fun started() {
        issued = true
        arm()
    }

    fun preparationFailed() {
        if (trace?.server == null) finish("ServerSelectionFailed", "ServerListUnavailable")
        else finish("ConfigurationFailed", "Unknown")
    }

    fun cancel() {
        trace?.let { it.finish(if (it.connectedAt == null) "UserCancelled" else "UserDisconnected", "UserCancelled") }
        trace = null
        suspendTimer()
    }

    fun suspendTimer() {
        timer?.cancel()
        timer = null
        stopped = null
    }

    fun finish(type: String, reason: String) {
        trace?.finish(type, reason)
        trace = null
        suspendTimer()
    }

    fun status(name: String) {
        val session = trace ?: return
        if (!issued) return
        val now = clock()
        if (waitingNetwork && name in setOf("CONNECTING", "RECONNECTING", "CONNECTED")) {
            waitingNetwork = false
            session.event("NetworkRestored")
            if (name == "CONNECTING") arm()
        }
        when (name) {
            "CONNECTED" -> {
                if (stopped != null) return
                suspendTimer()
                reset()
                original = session.server ?: 0
                session.connected(now)
            }
            "RECONNECTING" -> {
                session.lost(now, "Unknown")
                if (timer == null) {
                    session.event("ReconnectStarted")
                    arm()
                }
            }
            "WAITING_NETWORK" -> {
                suspendTimer()
                waitingNetwork = true
                session.lost(now, "NetworkUnavailable")
                session.event("NetworkLost", "NetworkUnavailable")
                since = 0
            }
            "NETWORK_CHANGED" -> session.event("NetworkChanged", "NetworkChanged")
            "PAUSED" -> suspendTimer()
            "DISCONNECTED" -> {
                if (stopped != null) {
                    issued = false
                    stopped?.complete(Unit)
                    return
                }
                session.lost(now, "Unknown")
                finish("ConnectionFailed", "Unknown")
            }
            "AUTH_FAILED" -> finish("AuthenticationFailed", "AuthenticationFailed")
            "TUN_SETUP_FAILED" -> finish("AdapterCreationFailed", "AdapterCreationFailed")
            "ERROR" -> {
                session.failedAttempt("Unknown")
                finish("ConnectionFailed", "Unknown")
            }
        }
    }

    private fun arm() {
        val session = trace ?: return
        val config = policy() ?: return
        if (waitingNetwork || !automatic || !config.recovery.enabled || !foreground() || original == 0) return
        if (since == 0L) since = clock()
        timer = scope.launch {
            try {
                delay(config.handshakeMs)
                if (!foreground() || policy()?.recovery?.enabled != true ||
                    !networkAvailable() || trace !== session) return@launch
                val catalog = withTimeoutOrNull(10000) { candidates() }
                if (catalog == null) {
                    session.event("NonFatalError", "ServerListUnavailable")
                    return@launch
                }
                ensureActive()
                val live = policy()?.recovery ?: return@launch
                if (!live.enabled || !foreground() || !networkAvailable()) return@launch
                val cycle = RecoveryPlanner.Cycle(original, RecoveryPlanner.Mode.AUTO, RecoveryPlanner.Failure.TRANSPORT,
                    true, true, clock() - since, retries, failed.toSet())
                val decision = RecoveryPlanner.decide(live, cycle, catalog.map { it.serverId })
                val next = catalog.firstOrNull { it.serverId == decision.serverId }
                session.failedAttempt("VpnHandshakeTimeout")
                val ack = CompletableDeferred<Unit>()
                stopped = ack
                stopEngine()
                if (withTimeoutOrNull(8000) { ack.await() } == null) {
                    finish("ConnectionFailed", "EngineExited")
                    return@launch
                }
                stopped = null
                if (next == null) {
                    val type = when (decision.action) {
                        RecoveryPlanner.Action.ALL_SERVERS_FAILED -> "AllServersFailed"
                        RecoveryPlanner.Action.NO_ELIGIBLE_SERVERS -> "NoEligibleServers"
                        else -> "RecoveryBudgetExhausted"
                    }
                    finish(type, type)
                    return@launch
                }
                if (trace !== session) return@launch
                if (!foreground() || policy()?.recovery != live || clock() - since >= live.budgetMs) {
                    finish("RecoveryBudgetExhausted", "RecoveryBudgetExhausted")
                    return@launch
                }
                if (!networkAvailable()) {
                    finish("ConnectionFailed", "NetworkUnavailable")
                    return@launch
                }
                if (next.serverId == original) retries++ else failed.add(next.serverId)
                session.switching(next.serverId)
                restart(next)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                session.event("NonFatalError", "ServerListUnavailable")
            } finally {
                if (timer === coroutineContext[Job]) {
                    stopped = null
                    timer = null
                }
            }
        }
    }
}
