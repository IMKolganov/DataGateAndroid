package com.imkolganov.datagate.vpn

import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

/** Only normalized internal event names reach the wire. Never include eventInfo or config. */
internal class ConnectionTrace(private val automatic: Boolean, private val emit: (JSONObject, Boolean, Double) -> Unit) {
    private val session = UUID.randomUUID().toString()
    private val sample = Random.nextDouble()
    private var sequence = 0
    private var attempt: String? = null
    private var protocol: String? = null
    var server: Int? = null
        private set
    var connectedAt: Long? = null
        private set
    private var established = false
    private var switchingFrom: Int? = null
    private var switchingTo: Int? = null
    private var pendingFailure = false
    private var ended = false

    fun selected(id: Int, engine: String) {
        server = id
        protocol = engine
        attempt = UUID.randomUUID().toString()
        pendingFailure = true
        event("ConnectionAttemptStarted")
    }

    fun connected(now: Long) {
        if (connectedAt != null) return
        connectedAt = now
        pendingFailure = false
        if (!established) event("ConnectionEstablished")
        else event("ReconnectSucceeded")
        if (switchingFrom != null) event("FailoverSucceeded")
        switchingTo = null
        switchingFrom = null
        established = true
    }

    fun lost(now: Long, reason: String) {
        val since = connectedAt ?: return
        connectedAt = null
        event("ConnectionLost", reason, duration = (now - since).coerceIn(0, 2592000000L))
    }

    fun failedAttempt(reason: String) {
        if (pendingFailure) event("ConnectionAttemptFailed", reason)
        if (switchingFrom != null) event("FailoverFailed", reason)
        switchingFrom = null
        switchingTo = null
        pendingFailure = false
    }

    fun switching(next: Int) {
        if (server != next) {
            switchingFrom = server
            switchingTo = next
            event("FailoverStarted")
        } else event("ReconnectStarted")
    }

    fun finish(type: String, reason: String) {
        if (ended) return
        if (switchingFrom != null && reason != "UserCancelled") event("FailoverFailed", reason)
        event(type, reason)
        ended = true
    }

    fun event(type: String, reason: String? = null, duration: Long? = null) {
        if (ended) return
        val user = reason == "UserCancelled"
        val error = reason != null && !user
        val message = JSONObject().put("schemaVersion", 1).put("reportId", UUID.randomUUID().toString())
            .put("connectionSessionId", session).put("attemptId", attempt).put("sequenceNumber", ++sequence)
            .put("eventType", type).put("occurredAtUtc", diagnosticTimestamp())
            .put("severity", if (error) "Warning" else "Info")
            .put("connection", JSONObject().put("serverId", server).put("protocol", protocol)
                .put("connectedDurationMs", duration).put("selectionMode", if (automatic) "Automatic" else "Manual"))
        if (reason != null) message.put("failure", JSONObject().put("reason", reason).put("userInitiated", user))
        if (type.startsWith("Failover")) message.put("recovery", JSONObject().put("originalServerId", switchingFrom)
            .put("newServerId", switchingTo).put("recovered", type == "FailoverSucceeded"))
        emit(message, error, sample)
    }
}
