package com.imkolganov.datagate.vpn

import java.util.UUID

/** Resolve one persisted report against its own batch response. Empty for transport failures. */
internal data class DiagnosticReceipt(val reportId: UUID, val status: Status) {
    enum class Status { ACCEPTED, DUPLICATE, REJECTED, RETRY_LATER, UNKNOWN }
    enum class Disposition { REMOVE, RETAIN }

    companion object {
        fun resolve(id: UUID, receipts: List<DiagnosticReceipt>): Disposition =
            when (receipts.singleOrNull { it.reportId == id }?.status) {
                Status.ACCEPTED, Status.DUPLICATE, Status.REJECTED -> Disposition.REMOVE
                else -> Disposition.RETAIN
            }
    }
}
