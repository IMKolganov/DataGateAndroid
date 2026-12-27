package com.imkolganov.datagate.vpn

import org.junit.Assert.*
import org.junit.Test

class BridgeReplyWatchdogTest {
    private val watch = BridgeReplyWatchdog()
    private val timeout = BridgeIdleProbePolicy.IDLE_TIMEOUT_MS

    @Test fun continuousWritesCannotHideADeadDownlink() {
        for (now in 0L until timeout step 1000L) {
            watch.outbound(now)
            assertNull(watch.stalledFor(now))
        }
        watch.outbound(timeout)
        assertEquals(timeout, watch.stalledFor(timeout))
    }

    @Test fun quietTunnelAndHealthyTransferNeverStall() {
        assertNull(watch.stalledFor(10 * timeout))
        for (now in 1L..(10 * timeout) step 1000L) {
            watch.outbound(now)
            watch.inbound()
            assertNull(watch.stalledFor(now + timeout))
        }
    }

    @Test fun sleepDoesNotConsumeAwakeBudgetAndLateReplyResetsIt() {
        watch.outbound(100)
        // The uptime clock advances only during awake time.
        assertNull(watch.stalledFor(101))
        assertEquals(timeout, watch.stalledFor(100 + timeout))
        watch.inbound()
        assertNull(watch.stalledFor(3 * timeout))
        watch.outbound(4 * timeout)
        assertNull(watch.stalledFor(5 * timeout - 1))
    }
}
