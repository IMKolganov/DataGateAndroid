package com.imkolganov.datagate.vpn

/** Pure decision after a failed attempt. Never starts an engine or requests a profile. */
internal object RecoveryPlanner {
    enum class Mode { AUTO, MANUAL, IMPORTED }
    enum class Failure { TRANSPORT, NETWORK_LOST, ACCESS_DENIED, AUTH, LOCAL, UNKNOWN }
    enum class Action {
        LEGACY, IGNORE, STOP, WAIT_NETWORK, RETRY_ORIGINAL, TRY_ALTERNATIVE,
        CATALOG_UNAVAILABLE, NO_ELIGIBLE_SERVERS, ALL_SERVERS_FAILED, BUDGET_EXHAUSTED
    }

    // Only a supported, validated, unexpired policy may reach the planner. Otherwise pass null.
    data class Policy(
        val enabled: Boolean = false,
        val allowManual: Boolean = false,
        val retries: Int = 2,
        val alternatives: Int = 3,
        val budgetMs: Long = 60_000,
    )

    data class Cycle(
        val originalId: Int,
        val mode: Mode,
        val failure: Failure,
        val desired: Boolean,
        val networkAvailable: Boolean,
        val activeElapsedMs: Long,
        val originalRetries: Int = 0,
        val failedAlternatives: Set<Int> = emptySet(),
        val inFlight: Boolean = false,
        val stale: Boolean = false,
        val manualOptIn: Boolean = false,
    )

    data class Decision(val action: Action, val serverId: Int? = null)

    // Eligible IDs are ranked by the existing selector. Null means the catalog could not be read.
    fun decide(policy: Policy?, cycle: Cycle, eligibleIds: List<Int>?): Decision = with(cycle) {
        if (stale || !desired || inFlight) return Decision(Action.IGNORE)
        if (policy == null || !policy.enabled || mode == Mode.IMPORTED ||
            (mode == Mode.MANUAL && !(policy.allowManual && manualOptIn))
        ) return Decision(Action.LEGACY)
        when (failure) {
            Failure.ACCESS_DENIED, Failure.AUTH, Failure.LOCAL -> return Decision(Action.STOP)
            Failure.UNKNOWN -> return Decision(Action.LEGACY)
            Failure.TRANSPORT, Failure.NETWORK_LOST -> Unit
        }
        if (!networkAvailable) return Decision(Action.WAIT_NETWORK)
        if (activeElapsedMs >= policy.budgetMs) return Decision(Action.BUDGET_EXHAUSTED)
        if (eligibleIds == null) return Decision(Action.CATALOG_UNAVAILABLE)
        if (eligibleIds.isEmpty()) return Decision(Action.NO_ELIGIBLE_SERVERS)
        if (failedAlternatives.isEmpty() && originalRetries < policy.retries && originalId in eligibleIds)
            return Decision(Action.RETRY_ORIGINAL, originalId)
        val next = eligibleIds.firstOrNull { it != originalId && it !in failedAlternatives }
            ?: return Decision(Action.ALL_SERVERS_FAILED)
        if (failedAlternatives.size >= policy.alternatives) return Decision(Action.BUDGET_EXHAUSTED)
        Decision(Action.TRY_ALTERNATIVE, next)
    }
}
