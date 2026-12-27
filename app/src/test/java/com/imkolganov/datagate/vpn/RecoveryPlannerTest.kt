package com.imkolganov.datagate.vpn

import com.imkolganov.datagate.vpn.RecoveryPlanner.Action
import com.imkolganov.datagate.vpn.RecoveryPlanner.Cycle
import com.imkolganov.datagate.vpn.RecoveryPlanner.Decision
import com.imkolganov.datagate.vpn.RecoveryPlanner.Failure
import com.imkolganov.datagate.vpn.RecoveryPlanner.Mode
import com.imkolganov.datagate.vpn.RecoveryPlanner.Policy
import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryPlannerTest {
    private val ids = listOf(45, 51, 62)
    private val on = Policy(enabled = true)
    private val onManual = on.copy(allowManual = true)
    private val cycle = Cycle(
        originalId = 45, mode = Mode.AUTO, failure = Failure.TRANSPORT,
        desired = true, networkAvailable = true, activeElapsedMs = 1000, originalRetries = 2,
    )

    @Test
    fun missingPolicyKeepsLegacy() {
        assertEquals(Decision(Action.LEGACY), RecoveryPlanner.decide(null, cycle, ids))
    }

    @Test
    fun disabledByDefault() {
        assertEquals(Decision(Action.LEGACY), RecoveryPlanner.decide(Policy(), cycle, ids))
    }

    @Test
    fun importedNeverSwitches() {
        val input = cycle.copy(mode = Mode.IMPORTED)
        assertEquals(Decision(Action.LEGACY), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun manualNeedsUserConsent() {
        val input = cycle.copy(mode = Mode.MANUAL)
        assertEquals(Decision(Action.LEGACY), RecoveryPlanner.decide(onManual, input, ids))
    }

    @Test
    fun manualNeedsBackendPermission() {
        val input = cycle.copy(mode = Mode.MANUAL, manualOptIn = true)
        assertEquals(Decision(Action.LEGACY), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun manualWithBothPermissions() {
        val input = cycle.copy(mode = Mode.MANUAL, manualOptIn = true)
        assertEquals(Decision(Action.TRY_ALTERNATIVE, 51), RecoveryPlanner.decide(onManual, input, ids))
    }

    @Test
    fun cancelled() {
        val input = cycle.copy(desired = false)
        assertEquals(Decision(Action.IGNORE), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun oldCallback() {
        val input = cycle.copy(stale = true)
        assertEquals(Decision(Action.IGNORE), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun engineOwnsRetry() {
        val input = cycle.copy(inFlight = true)
        assertEquals(Decision(Action.IGNORE), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun accessRevokedEvenWhileOffline() {
        val input = cycle.copy(failure = Failure.ACCESS_DENIED, networkAvailable = false)
        assertEquals(Decision(Action.STOP), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun authChallenge() {
        val input = cycle.copy(failure = Failure.AUTH)
        assertEquals(Decision(Action.STOP), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun adapterFailure() {
        val input = cycle.copy(failure = Failure.LOCAL)
        assertEquals(Decision(Action.STOP), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun unknownFailure() {
        val input = cycle.copy(failure = Failure.UNKNOWN)
        assertEquals(Decision(Action.LEGACY), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun waitOffline() {
        val input = cycle.copy(networkAvailable = false)
        assertEquals(Decision(Action.WAIT_NETWORK), RecoveryPlanner.decide(on, input, null))
    }

    @Test
    fun resumeAfterNetworkLoss() {
        val input = cycle.copy(failure = Failure.NETWORK_LOST, originalRetries = 0)
        assertEquals(Decision(Action.RETRY_ORIGINAL, 45), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun lastSameServerRetry() {
        val input = cycle.copy(originalRetries = 1)
        assertEquals(Decision(Action.RETRY_ORIGINAL, 45), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun switchAfterRetries() {
        assertEquals(Decision(Action.TRY_ALTERNATIVE, 51), RecoveryPlanner.decide(on, cycle, ids))
    }

    @Test
    fun skipUnavailableOriginal() {
        val input = cycle.copy(originalRetries = 0)
        assertEquals(Decision(Action.TRY_ALTERNATIVE, 62), RecoveryPlanner.decide(on, input, listOf(62)))
    }

    @Test
    fun catalogFetchFailed() {
        assertEquals(Decision(Action.CATALOG_UNAVAILABLE), RecoveryPlanner.decide(on, cycle, null))
    }

    @Test
    fun noAccessToAnyServer() {
        assertEquals(Decision(Action.NO_ELIGIBLE_SERVERS), RecoveryPlanner.decide(on, cycle, listOf()))
    }

    @Test
    fun skipRepeatedAndReorderedServers() {
        val input = cycle.copy(failedAlternatives = setOf(51))
        assertEquals(Decision(Action.TRY_ALTERNATIVE, 62), RecoveryPlanner.decide(on, input, listOf(51, 51, 45, 62)))
    }

    @Test
    fun everyAvailableServerFailed() {
        val input = cycle.copy(failedAlternatives = setOf(51, 62))
        assertEquals(Decision(Action.ALL_SERVERS_FAILED), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun moreServersRemainAfterLimit() {
        val input = cycle.copy(failedAlternatives = setOf(51, 62, 70))
        assertEquals(Decision(Action.BUDGET_EXHAUSTED), RecoveryPlanner.decide(on, input, listOf(45, 51, 62, 70, 81)))
    }

    @Test
    fun atTimeLimit() {
        val input = cycle.copy(activeElapsedMs = 60000)
        assertEquals(Decision(Action.BUDGET_EXHAUSTED), RecoveryPlanner.decide(on, input, ids))
    }

    @Test
    fun noAlternativesAllowed() {
        assertEquals(Decision(Action.BUDGET_EXHAUSTED), RecoveryPlanner.decide(Policy(enabled = true, alternatives = 0), cycle, ids))
    }

    @Test
    fun fullCycleSkipsFailedServersEvenWhenLoadChanges() {
        var input = cycle.copy(originalRetries = 0)
        repeat(2) {
            assertEquals(Decision(Action.RETRY_ORIGINAL, 45), RecoveryPlanner.decide(on, input, ids))
            input = input.copy(originalRetries = input.originalRetries + 1)
        }
        for (next in listOf(51, 62)) {
            val ranked = listOf(51, 45, 51, 62)
            assertEquals(Decision(Action.TRY_ALTERNATIVE, next), RecoveryPlanner.decide(on, input, ranked))
            input = input.copy(failedAlternatives = input.failedAlternatives + next)
        }
        assertEquals(Decision(Action.ALL_SERVERS_FAILED), RecoveryPlanner.decide(on, input, ids.reversed()))
        assertEquals(Decision(Action.IGNORE), RecoveryPlanner.decide(on, input.copy(desired = false), ids))
    }

    @Test
    fun timeBudgetAndRetryBoundaries() {
        val noRetry = on.copy(retries = 0)
        val input = cycle.copy(originalRetries = 0, activeElapsedMs = on.budgetMs - 1)
        assertEquals(Decision(Action.TRY_ALTERNATIVE, 51), RecoveryPlanner.decide(noRetry, input, ids))
        val expired = input.copy(activeElapsedMs = on.budgetMs)
        assertEquals(Decision(Action.BUDGET_EXHAUSTED), RecoveryPlanner.decide(on, expired, ids))
        assertEquals(Decision(Action.STOP), RecoveryPlanner.decide(on, expired.copy(failure = Failure.AUTH), ids))
    }
}
