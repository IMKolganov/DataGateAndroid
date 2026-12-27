package com.imkolganov.datagate.vpn

import com.imkolganov.datagate.vpn.DiagnosticQueue.Response
import com.imkolganov.datagate.vpn.DiagnosticQueue.Result
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.UUID

class DiagnosticQueueTest {
    @get:Rule val folder = TemporaryFolder()

    private fun report(id: UUID) = JSONObject().put("schemaVersion", 1).put("reportId", id.toString())

    @Test
    fun partialBatchSurvivesRestart() {
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val queue = DiagnosticQueue(folder.root)
        queue.enqueue(report(first))
        queue.enqueue(report(second))
        val result = queue.flush(50, 32768) {
            Response(200, """{"results":[{"reportId":"$second","status":"RetryLater"},
                {"reportId":"$first","status":"Accepted"}]}""")
        }
        assertEquals(Result.RETRY, result.result)
        var payload = ""
        val restarted = DiagnosticQueue(folder.root)
        val replay = restarted.flush(50, 32768) {
            payload = it
            Response(200, """{"results":[{"reportId":"$second","status":"Duplicate"}]}""")
        }
        val reports = JSONObject(payload).getJSONArray("reports")
        assertEquals(1, reports.length())
        assertEquals(second.toString(), reports.getJSONObject(0).getString("reportId"))
        assertEquals(Result.SENT, replay.result)
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun keepOnErrorsAndClearEvenUnsentWhenDisabled() {
        val q = DiagnosticQueue(folder.root)
        repeat(2) { q.enqueue(report(UUID.randomUUID())) }
        assertEquals(Result.RETRY, q.flush(50, 32768) { throw java.io.IOException() }.result)
        assertEquals(Result.RETRY, q.flush(50, 32768) { Response(200, "invalid") }.result)
        assertEquals(Result.SPLIT, q.flush(50, 32768) { Response(413, "") }.result)
        assertEquals(86400L, q.flush(50, 32768) { Response(404, "") }.retryAfterSeconds)
        assertEquals(90L, q.flush(50, 32768) { Response(429, "", 90) }.retryAfterSeconds)
        assertEquals(2, folder.root.listFiles()!!.size)
        assertEquals(Result.DISABLED, q.flush(1, 32768) { Response(200, """{"disabled":true}""") }.result)
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun invalidLimitsMustNotEraseQueueOrPost() {
        val q = DiagnosticQueue(folder.root)
        q.enqueue(report(UUID.randomUUID()))
        for ((count, bytes) in listOf(0 to 1000, 1 to 0, -1 to -1)) {
            var called = false
            val result = q.flush(count, bytes) { called = true; Response(200, "{}") }
            assertEquals(false, called)
            assertEquals(Result.RETRY, result.result)
            assertEquals(1, folder.root.listFiles()!!.size)
        }
    }

    @Test
    fun corruptExpiredAndMismatchedFilesCannotBlockValidReport() {
        val q = DiagnosticQueue(folder.root)
        val old = folder.newFile("old.json")
        old.writeText("{}")
        check(old.setLastModified(1000L))
        folder.newFile("broken.json").writeText("{")
        folder.newFile("wrong.json").writeText(report(UUID.randomUUID()).toString())
        folder.newFile("pending.tmp").writeText("partial")
        val id = UUID.randomUUID()
        q.enqueue(report(id))
        q.enqueue(report(id))
        assertEquals(Result.SENT, q.flush(50, 32768) {
            assertEquals(1, JSONObject(it).getJSONArray("reports").length())
            Response(200, """{"results":[{"reportId":"$id","status":"Rejected"}]}""")
        }.result)
        assertEquals(Result.EMPTY, q.flush(50, 32768) { error("empty") }.result)
    }

    @Test
    fun delayedAndAmbiguousRepliesPreserveReport() {
        val id = UUID.randomUUID()
        val q = DiagnosticQueue(folder.root)
        q.enqueue(report(id))
        for (code in listOf(401, 403, 404)) {
            assertEquals(Result.LEGACY, q.flush(1, 32768) { Response(code, "") }.result)
        }
        for (code in listOf(400, 500, 503)) {
            assertEquals(120L, q.flush(1, 32768) { Response(code, "", 120) }.retryAfterSeconds)
        }
        val ack = """{"reportId":"$id","status":"Accepted"}"""
        for (items in listOf("", "null", "$ack,$ack", ack.replace("Accepted", "FutureStatus"),
            ack.replace(id.toString(), UUID.randomUUID().toString()))) {
            val outcome = q.flush(1, 32768) { Response(200, """{"results":[$items]}""") }
            assertEquals(Result.RETRY, outcome.result)
            assertEquals(1, folder.root.listFiles()!!.size)
        }
        assertEquals(Result.SENT, q.flush(1, 32768) { Response(413, "") }.result)
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun boundedQueueDropsOldestAndBoundsBatchBytes() {
        val q = DiagnosticQueue(folder.root)
        repeat(40) { q.enqueue(report(UUID.randomUUID()).put("padding", "x".repeat(32000))) }
        val files = folder.root.listFiles()!!
        assertEquals(32, files.size)
        check(files.sumOf { it.length() } <= 1048576)
        var payload = ""
        q.flush(50, 32768) { payload = it; Response(503, "") }
        check(payload.toByteArray().size <= 524288)
        assertEquals(16, JSONObject(payload).getJSONArray("reports").length())
        assertEquals(Result.EMPTY, q.flush(50, 1024) { error("oversize") }.result)
    }

    @Test
    fun oldestFirstAndHardCountLimits() {
        val q = DiagnosticQueue(folder.root)
        val now = System.currentTimeMillis()
        val ids = List(501) { UUID.randomUUID() }
        ids.forEachIndexed { index, id ->
            val file = folder.newFile("$id.json")
            file.writeText(report(id).toString())
            check(file.setLastModified(now - (501 - index) * 2000L))
        }
        var payload = ""
        q.flush(100, 32768) { payload = it; Response(503, "") }
        val reports = JSONObject(payload).getJSONArray("reports")
        assertEquals(500, folder.root.listFiles()!!.size)
        assertEquals(50, reports.length())
        assertEquals(ids[1].toString(), reports.getJSONObject(0).getString("reportId"))
    }

    @Test
    fun invalidInputIsNeverPersisted() {
        val q = DiagnosticQueue(folder.root)
        for (bad in listOf(report(UUID.randomUUID()).put("schemaVersion", 2),
            report(UUID.randomUUID()).put("padding", "x".repeat(32768)))) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { q.enqueue(bad) }
        }
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun mixedBatchHonorsLongestApplicableDelay() {
        val q = DiagnosticQueue(folder.root)
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val c = UUID.randomUUID()
        listOf(a, b, c).forEach { q.enqueue(report(it)) }
        val body = """{"results":[
            {"reportId":"$b","status":"RetryLater","retryAfterSeconds":120},
            {"reportId":"$a","status":"RetryLater","retryAfterSeconds":30},
            {"reportId":"$c","status":"Accepted","retryAfterSeconds":400},
            {"reportId":"${UUID.randomUUID()}","status":"RetryLater","retryAfterSeconds":999}
        ]}"""
        for (header in listOf(null, 60L, 180L)) {
            val result = q.flush(50, 32768) { Response(200, body, header) }
            assertEquals(Result.RETRY, result.result)
            assertEquals(maxOf(header ?: 0L, 120L), result.retryAfterSeconds)
            assertEquals(2, folder.root.listFiles()!!.size)
        }
    }

    @Test
    fun nullIdDoesNotLoseValidAcknowledgementsOrDelay() {
        val q = DiagnosticQueue(folder.root)
        val id = UUID.randomUUID()
        q.enqueue(report(id))
        q.enqueue(report(UUID.randomUUID()))
        val outcome = q.flush(50, 32768) {
            Response(200, """{"results":[{"reportId":null,"status":"Rejected"},
                {"reportId":"$id","status":"Duplicate"}]}""", 90)
        }
        assertEquals(90L, outcome.retryAfterSeconds)
        assertEquals(1, folder.root.listFiles()!!.size)
    }

    @Test
    fun malformedReceiptDoesNotOverrideHeaderOrBlockValidSiblings() {
        val q = DiagnosticQueue(folder.root)
        val pending = UUID.randomUUID()
        q.enqueue(report(pending))
        for (invalid in listOf("-1", "0", "86401", "60.5", "\"900\"", "null")) {
            val accepted = UUID.randomUUID()
            q.enqueue(report(accepted))
            val outcome = q.flush(50, 32768) {
                Response(200, """{"results":[{"reportId":"bad","status":"Rejected"},
                    {"reportId":"$accepted","status":"Accepted"},
                    {"reportId":"$pending","status":"RetryLater","retryAfterSeconds":$invalid}]}""", 15)
            }
            assertEquals(15L, outcome.retryAfterSeconds)
            assertEquals("$pending.json", folder.root.listFiles()!!.single().name)
        }
    }
}
