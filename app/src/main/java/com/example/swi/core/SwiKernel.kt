package com.example.swi.core

data class KernelEnforcementDecision(
    val permitted: Boolean,
    val outcome: AuthorityOutcome,
    val reason: String
)

/**
 * SWI Kernel enforces workflow invariants and decision outcomes.
 * It must never accept authority from UI state, notification actions, QR scan alone,
 * device model alone, boot broadcasts, unverified registry entries, raw booleans,
 * Firefly discovery, Sentinel observations, or AI recommendations.
 */
class SwiKernel(
    private val joeEngine: JoeAuthorityEngine
) {
    fun enforceExecution(
        grant: AuthorityGrant?,
        requiredDeviceId: String,
        requiredComponentId: String,
        requiredWorkflow: String,
        requiredAction: String,
        requiredScope: String,
        evidenceVerified: Boolean,
        sourceClaim: AuthoritySource,
        nowEpochMs: Long
    ): KernelEnforcementDecision {
        if (sourceClaim != AuthoritySource.HUMAN_JOE) {
            return KernelEnforcementDecision(
                permitted = false,
                outcome = AuthorityOutcome.REFUSE,
                reason = "SWI Kernel rejected authority from $sourceClaim (OBSERVATION/ROUTING/AI != AUTHORITY)."
            )
        }

        if (!evidenceVerified) {
            return KernelEnforcementDecision(
                permitted = false,
                outcome = AuthorityOutcome.HOLD,
                reason = "Required evidence is not VERIFIED (DATA/OBSERVATION != EVIDENCE)."
            )
        }

        if (grant == null) {
            return KernelEnforcementDecision(
                permitted = false,
                outcome = AuthorityOutcome.REFUSE,
                reason = "No JOE authority grant supplied."
            )
        }

        if (grant.revoked || joeEngine.isRevoked(grant.grantId)) {
            return KernelEnforcementDecision(
                permitted = false,
                outcome = AuthorityOutcome.REFUSE,
                reason = "JOE authority grant ${grant.grantId} has been revoked."
            )
        }

        if (grant.result != AuthorityResult.PASS || grant.outcome != AuthorityOutcome.PERMIT) {
            return KernelEnforcementDecision(
                permitted = false,
                outcome = grant.outcome,
                reason = "JOE did not permit execution: ${grant.reason}"
            )
        }

        if (nowEpochMs >= grant.expiresAtEpochMs) {
            return KernelEnforcementDecision(
                permitted = false,
                outcome = AuthorityOutcome.REFUSE,
                reason = "JOE authority grant expired at ${grant.expiresAtEpochMs}."
            )
        }

        if (grant.deviceId != requiredDeviceId ||
            grant.componentId != requiredComponentId ||
            grant.workflow != requiredWorkflow ||
            grant.action != requiredAction ||
            grant.scope != requiredScope
        ) {
            return KernelEnforcementDecision(
                permitted = false,
                outcome = AuthorityOutcome.REFUSE,
                reason = "Grant scope/target mismatch; borrowed authority across actions or devices is forbidden."
            )
        }

        return KernelEnforcementDecision(
            permitted = true,
            outcome = AuthorityOutcome.PERMIT,
            reason = "SWI Kernel verified JOE grant ${grant.grantId} and verified evidence."
        )
    }

    fun evaluateUntrustedSignal(source: AuthoritySource): KernelEnforcementDecision {
        return KernelEnforcementDecision(
            permitted = false,
            outcome = AuthorityOutcome.REFUSE,
            reason = "Signal from $source cannot authorize execution."
        )
    }
}
