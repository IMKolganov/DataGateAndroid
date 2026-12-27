package com.imkolganov.datagate.vpn

import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.random.Random

internal data class DiagnosticPolicy(
    val enabled: Boolean, val connections: Boolean, val failures: Boolean,
    val batch: Int, val bytes: Int, val ttl: Long, val sample: Double,
    val recovery: RecoveryPlanner.Policy, val handshakeMs: Long,
) {
    companion object {
        fun parse(body: String): DiagnosticPolicy {
            val j = JSONObject(body)
            fun flag(key: String) = j.get(key) as Boolean
            fun number(key: String, range: IntRange) =
                (j.get(key) as Number).toString().toInt().also { require(it in range) }
            number("schemaVersion", 1..1)
            val enabled = flag("diagnosticsEnabled")
            return DiagnosticPolicy(
                enabled, flag("connectionReportsEnabled"), flag("failureReportsEnabled"),
                number("maxBatchReports", 1..50), number("maxReportBytes", 1024..32768),
                number("policyCacheSeconds", 60..86400) * 1000L,
                (j.get("successfulSessionSampleRate") as Number).toDouble().also { require(it in 0.0..1.0) },
                RecoveryPlanner.Policy(
                    enabled = enabled && flag("automaticFailoverEnabled"),
                    retries = number("sameServerRetryCount", 0..10),
                    alternatives = number("maxAlternativeServers", 0..10),
                    budgetMs = number("maxRecoveryDurationSeconds", 5..600) * 1000L,
                ),
                number("vpnHandshakeTimeoutMs", 1000..120000).toLong(),
            )
        }
    }
}

/** All disk and HTTP operations run on the diagnostics worker. */
internal class DiagnosticClient(
    private val dir: File, private val version: String, private val os: String,
    private val request: (String, String?) -> DiagnosticQueue.Response,
) {
    private val queue = DiagnosticQueue(File(dir, "reports"))
    private val cache = File(dir, "policy")
    private val cacheVersion = File(dir, "policy-version")
    private var failuresUntil = 0L
    @Volatile private var current: DiagnosticPolicy? = null
    @Volatile private var refreshAt = 0L
    private var sendAt = 0L
    private var backoff = 30L
    private var batch = 50
    private var initialized = false
    private val installation by lazy {
        val file = File(dir, "installation")
        if (file.exists()) UUID.fromString(file.readText()).toString()
        else UUID.randomUUID().toString().also { file.writeText(it) }
    }

    fun policy(now: Long = System.currentTimeMillis()) = current?.takeIf { now < refreshAt && it.enabled }

    fun record(event: JSONObject, failure: Boolean, sampled: Double) {
        val p = policy()
        if (failure) {
            if (System.currentTimeMillis() >= failuresUntil) return
        } else if (p == null || !p.connections || sampled >= p.sample) return
        event.put("client", JSONObject().put("platform", "Android").put("version", version.take(32))
            .put("osVersion", os.take(64)))
        event.put("installationId", installation)
        queue.enqueue(event)
    }

    fun tick(now: Long = System.currentTimeMillis()) {
        if (!initialized) {
            dir.mkdirs()
            initialized = true
            runCatching {
                if (cacheVersion.readText() != version) return@runCatching
                val cached = DiagnosticPolicy.parse(cache.readText())
                if (cached.enabled && cached.failures && cache.lastModified() <= now)
                    failuresUntil = cache.lastModified() + 7L * 86400000
                if (now - cache.lastModified() in 0 until cached.ttl) {
                    refreshAt = cache.lastModified() + cached.ttl
                    current = cached
                }
            }
            sendAt = File(dir, "retry").takeIf { it.exists() }?.readText()?.toLongOrNull() ?: 0L
            refreshAt = maxOf(refreshAt, File(dir, "legacy").takeIf { it.exists() }?.readText()?.toLongOrNull() ?: 0L)
        }
        if (now >= refreshAt) {
            current = null
            refreshAt = now + 900000
            val response = request("policy", null)
            when (response.code) {
                401, 403, 404 -> return disable(now + 86400000)
                429 -> { refreshAt = now + (response.retryAfterSeconds ?: 900).coerceIn(1, 86400) * 1000; return }
                200 -> {
                    failuresUntil = 0
                    cacheVersion.delete()
                    val p = DiagnosticPolicy.parse(response.body)
                    if (!p.enabled) queue.clear()
                    cache.writeText(response.body)
                    cacheVersion.writeText(version)
                    if (p.enabled && p.failures) failuresUntil = now + 7L * 86400000
                    refreshAt = now + p.ttl
                    current = p
                }
                else -> return
            }
        }
        val p = policy(now) ?: return
        if (now < sendAt) return
        val outcome = queue.flush(minOf(batch, p.batch), p.bytes) { request("batch", it) }
        when (outcome.result) {
            DiagnosticQueue.Result.DISABLED -> disable(now + p.ttl)
            DiagnosticQueue.Result.LEGACY -> disable(now + 86400000)
            DiagnosticQueue.Result.SPLIT -> batch = outcome.splitLimit
            DiagnosticQueue.Result.RETRY -> {
                val seconds = outcome.retryAfterSeconds ?: (backoff * Random.nextDouble(0.8, 1.2)).toLong()
                sendAt = now + seconds.coerceIn(1, 86400) * 1000
                File(dir, "retry").writeText(sendAt.toString())
                backoff = minOf(backoff * 2, 900)
            }
            else -> backoff = 30
        }
    }

    private fun disable(until: Long) {
        current = null
        refreshAt = until
        failuresUntil = 0
        cache.delete()
        File(dir, "legacy").writeText(until.toString())
        queue.clear()
    }
}

internal fun diagnosticTimestamp(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
