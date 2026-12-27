package com.imkolganov.datagate.vpn

import com.imkolganov.datagate.vpn.DiagnosticReceipt.Disposition
import com.imkolganov.datagate.vpn.DiagnosticReceipt.Status
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticReceiptTest {
    private val id = UUID.randomUUID()
    private val other = UUID.randomUUID()

    @Test
    fun partialBatchUsesIdsRegardlessOfOrder() {
        val batch = listOf(DiagnosticReceipt(other, Status.ACCEPTED), DiagnosticReceipt(id, Status.RETRY_LATER))
        assertEquals(Disposition.RETAIN, DiagnosticReceipt.resolve(id, batch))
        assertEquals(Disposition.REMOVE, DiagnosticReceipt.resolve(other, batch))
        assertEquals(Disposition.RETAIN, DiagnosticReceipt.resolve(UUID.randomUUID(), batch))
    }

    @Test
    fun lostResponseThenReplay() {
        assertEquals(Disposition.RETAIN, DiagnosticReceipt.resolve(id, emptyList()))
        assertEquals(Disposition.REMOVE, DiagnosticReceipt.resolve(id, listOf(DiagnosticReceipt(id, Status.DUPLICATE))))
    }

    @Test
    fun ambiguousOrUnsupportedReplyCannotDelete() {
        val batch = listOf(DiagnosticReceipt(id, Status.ACCEPTED), DiagnosticReceipt(id, Status.REJECTED))
        assertEquals(Disposition.RETAIN, DiagnosticReceipt.resolve(id, batch))
        assertEquals(Disposition.RETAIN, DiagnosticReceipt.resolve(id, listOf(DiagnosticReceipt(id, Status.UNKNOWN))))
        assertEquals(Disposition.REMOVE, DiagnosticReceipt.resolve(id, listOf(batch.last())))
    }
}
