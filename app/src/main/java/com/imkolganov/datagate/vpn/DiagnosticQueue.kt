package com.imkolganov.datagate.vpn

import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One serialized background owner per private backend directory. No VPN-thread I/O. */
internal class DiagnosticQueue(private val dir: File) {
    enum class Result { EMPTY, SENT, RETRY, DISABLED, LEGACY, SPLIT }
    data class Response(val code: Int, val body: String, val retryAfterSeconds: Long? = null)
    data class Outcome(val result: Result, val retryAfterSeconds: Long? = null, val splitLimit: Int = 0)

    private fun files(): List<File> {
        val files = dir.listFiles()?.filter { it.extension == "json" && it.isFile }
            ?.sortedBy { it.lastModified() }.orEmpty()
        var bytes = files.sumOf { it.length() }
        val cutoff = System.currentTimeMillis() - 30L * 86400000
        var remove = 0
        for (file in files) {
            if (file.lastModified() >= cutoff && bytes <= 1048576 && files.size - remove <= 500) break
            bytes -= file.length()
            check(file.delete())
            remove++
        }
        return files.drop(remove)
    }

    fun clear() { files().forEach { check(it.delete()) } }

    fun enqueue(report: JSONObject) {
        val id = UUID.fromString(report.getString("reportId"))
        val bytes = report.toString().toByteArray()
        require(bytes.size <= 32768 && report.getInt("schemaVersion") == 1)
        dir.mkdirs()
        val target = File(dir, "$id.json")
        if (target.exists()) return
        val tmp = File(dir, "pending.tmp")
        tmp.outputStream().use { it.write(bytes); it.fd.sync() }
        check(tmp.renameTo(target))
        files()
    }

    fun flush(maxBatch: Int, maxBytes: Int, post: (String) -> Response): Outcome {
        if (maxBatch <= 0 || maxBytes <= 0) return Outcome(Result.RETRY)
        val sent = linkedMapOf<UUID, File>()
        val body = StringBuilder("{\"schemaVersion\":1,\"reports\":[")
        var remaining = 512 * 1024 - body.length - 2
        for (file in files()) {
            if (sent.size >= maxBatch.coerceIn(1, 50)) break
            if (file.length() > maxBytes.coerceIn(1, 32768)) { file.delete(); continue }
            val raw = file.readText()
            val id = runCatching { UUID.fromString(JSONObject(raw).getString("reportId")) }.getOrNull()
            if (id == null || id.toString() != file.nameWithoutExtension) { file.delete(); continue }
            val size = raw.toByteArray().size + 1
            if (size > remaining) break
            remaining -= size
            if (sent.isNotEmpty()) body.append(',')
            body.append(raw)
            sent[id] = file
        }
        if (sent.isEmpty()) return Outcome(Result.EMPTY)
        val reply = runCatching { post(body.append("]}").toString()) }.getOrNull()
            ?: return Outcome(Result.RETRY)
        when (reply.code) {
            401, 403, 404 -> return Outcome(Result.LEGACY, 86400)
            400, 413 -> {
                if (sent.size > 1) return Outcome(Result.SPLIT, splitLimit = sent.size / 2)
                if (reply.code == 413) { sent.values.single().delete(); return Outcome(Result.SENT) }
            }
        }
        if (reply.code != 200) return Outcome(Result.RETRY, reply.retryAfterSeconds)
        val json = runCatching { JSONObject(reply.body) }.getOrNull() ?: return Outcome(Result.RETRY, reply.retryAfterSeconds)
        if (json.opt("disabled") == true) {
            files().forEach { check(it.delete()) }
            return Outcome(Result.DISABLED)
        }
        val items = json.optJSONArray("results") ?: return Outcome(Result.RETRY, reply.retryAfterSeconds)
        // The sender retries the batch together. Respect the longest applicable minimum delay.
        var delay = reply.retryAfterSeconds
        val receipts = (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val id = runCatching { UUID.fromString(item.getString("reportId")) }.getOrNull() ?: return@mapNotNull null
            if (id !in sent) return@mapNotNull null
            DiagnosticReceipt(id, when (item.optString("status")) {
                "Accepted" -> DiagnosticReceipt.Status.ACCEPTED
                "Duplicate" -> DiagnosticReceipt.Status.DUPLICATE
                "Rejected" -> DiagnosticReceipt.Status.REJECTED
                "RetryLater" -> {
                    val seconds = (item.opt("retryAfterSeconds") as? Number)?.toString()?.toLongOrNull() ?: 0L
                    if (seconds in 1L..86400L) delay = maxOf(delay ?: 0L, seconds)
                    DiagnosticReceipt.Status.RETRY_LATER
                }
                else -> DiagnosticReceipt.Status.UNKNOWN
            })
        }
        var retry = false
        for ((id, file) in sent) {
            if (DiagnosticReceipt.resolve(id, receipts) == DiagnosticReceipt.Disposition.REMOVE) check(file.delete())
            else retry = true
        }
        return if (retry) Outcome(Result.RETRY, delay) else Outcome(Result.SENT)
    }
}
