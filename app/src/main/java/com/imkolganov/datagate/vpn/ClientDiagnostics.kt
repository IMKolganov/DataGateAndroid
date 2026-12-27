package com.imkolganov.datagate.vpn

import com.imkolganov.datagate.network.ClientIdentity
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object ClientDiagnostics {
    private val worker = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "vpn-diagnostics").apply { isDaemon = true }
    }
    @Volatile private var client: DiagnosticClient? = null
    @Volatile var foreground = false
    val policy get() = client?.policy()

    fun start(root: File, base: String, version: String, os: String) {
        if (!base.startsWith("https://", true)) return
        worker.execute {
            runCatching {
                val http = OkHttpClient.Builder().followRedirects(false).callTimeout(8, TimeUnit.SECONDS).build()
                val endpoint = base.trimEnd('/').removeSuffix("/api") + "/api/v1/client-diagnostics/"
                val dir = File(root, "diagnostics-" + UUID.nameUUIDFromBytes(endpoint.toByteArray()))
                client = DiagnosticClient(dir, version, os) { path, body ->
                    val request = Request.Builder().url(endpoint + path)
                        .header(ClientIdentity.NAME_HEADER, ClientIdentity.CLIENT_NAME)
                        .header(ClientIdentity.VERSION_HEADER, ClientIdentity.clientVersion)
                    if (body != null) request.post(body.toRequestBody("application/json".toMediaType()))
                    http.newCall(request.build()).execute().use {
                        DiagnosticQueue.Response(it.code, it.peekBody(131072).string(), it.header("Retry-After")?.toLongOrNull())
                    }
                }
                worker.scheduleWithFixedDelay({
                    if (foreground) runCatching { client?.tick() }
                }, 0, 5, TimeUnit.SECONDS)
            }
        }
    }

    fun resume() {
        foreground = true
        worker.execute { runCatching { client?.tick() } }
    }

    fun send(event: JSONObject, failure: Boolean, sample: Double) {
        worker.execute { runCatching { client?.record(event, failure, sample) } }
    }
}
