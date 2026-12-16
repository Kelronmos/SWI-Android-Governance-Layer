package com.example.swi.core

enum class DiagnosticOutcome {
    READY,
    DEGRADED,
    UNKNOWN
}

enum class CheckStatus {
    PASS,
    FAIL,
    UNKNOWN,
    NOT_CONNECTED,
    NOT_RUN
}

enum class EvidenceState {
    OBSERVED,
    VERIFIED,
    UNKNOWN,
    FAILED,
    NOT_CONNECTED,
    NOT_AUTHORIZED
}

enum class IntegrationStatus {
    CONNECTED,
    NOT_CONNECTED,
    VERIFIED,
    NOT_VERIFIED,
    AUTHORIZED,
    NOT_AUTHORIZED,
    UNKNOWN,
    UNSUPPORTED,
    DEGRADED,
    ERROR,
    NOT_IMPLEMENTED
}

enum class AuthorityResult {
    PASS,
    PENDING,
    UNKNOWN,
    FAIL
}

enum class AuthorityOutcome {
    PERMIT,
    HOLD,
    UNKNOWN,
    REFUSE
}

enum class AiProviderState {
    AI_PROVIDER_CONNECTED,
    AI_PROVIDER_NOT_CONNECTED,
    AI_RESPONSE_UNVERIFIED,
    AI_RESPONSE_VERIFIED,
    AI_ACTION_NOT_AUTHORIZED
}

enum class TestStatus {
    PASS,
    FAIL,
    UNKNOWN,
    NOT_RUN
}

enum class CoreComponentId {
    JOE,
    ALITA,
    FIREFLY,
    SENTINEL,
    CEK,
    SWI_KERNEL,
    UNIVERSAL_ADAPTER,
    COMMONSENSE
}

data class CoreComponentBoundary(
    val id: CoreComponentId,
    val displayName: String,
    val roleSummary: String,
    val status: IntegrationStatus,
    val authorityScope: String,
    val limitations: String
)

object SwiInvariants {
    const val NORMAL_TARGET_MS = 4_700L
    const val ABSOLUTE_DEADLINE_MS = 9_400L
    const val DIAGNOSTIC_SCHEMA = "swi.boot-diagnostic.v1"

    val MANDATORY_DISTINCTIONS = listOf(
        "DATA != EVIDENCE != ADMISSION != AUTHORIZATION != ACTION",
        "UNKNOWN != FALSE",
        "UNKNOWN != PASS",
        "MATCH != PERMIT != EXECUTE",
        "TESTED != PROVEN != SEALED != PRODUCTION_AUTHORIZED",
        "AVAILABLE != IDENTIFIED != VERIFIED != CONNECTED != AUTHORIZED",
        "DISCOVERED != REGISTERED != VERIFIED != COMPATIBLE != INSTALLABLE != INSTALLED",
        "OBSERVATION != AUTHORITY",
        "NOTIFICATION != APPROVAL",
        "BOOT_COMPLETED != SWI_AUTHORIZED",
        "DIAGNOSTIC_PASS != PRODUCTION_AUTHORIZATION",
        "FIREFLY_ROUTE != PERMISSION",
        "AI_RECOMMENDATION != HUMAN_APPROVAL",
        "BORROWED_AUTHORITY != OWNED_AUTHORITY"
    )

    /**
     * Derives the diagnostic outcome strictly from observed check statuses.
     * Missing, timed-out, or UNKNOWN checks must never silently become READY.
     */
    fun deriveFinalDiagnosticOutcome(
        deviceObservation: CheckStatus,
        sentinelIntegration: CheckStatus,
        evidenceIntegrity: CheckStatus,
        componentRegistry: CheckStatus,
        timedOut: Boolean,
        interrupted: Boolean
    ): DiagnosticOutcome {
        if (timedOut || interrupted) {
            return if (
                deviceObservation == CheckStatus.FAIL ||
                evidenceIntegrity == CheckStatus.FAIL ||
                componentRegistry == CheckStatus.FAIL
            ) {
                DiagnosticOutcome.DEGRADED
            } else {
                DiagnosticOutcome.UNKNOWN
            }
        }

        val checks = listOf(
            deviceObservation,
            sentinelIntegration,
            evidenceIntegrity,
            componentRegistry
        )

        if (checks.any { it == CheckStatus.FAIL }) {
            return DiagnosticOutcome.DEGRADED
        }

        if (checks.any {
                it == CheckStatus.UNKNOWN ||
                    it == CheckStatus.NOT_RUN ||
                    it == CheckStatus.NOT_CONNECTED
            }
        ) {
            // If Sentinel is NOT_CONNECTED (expected when Termux/external daemon is absent),
            // we cannot report READY because external Sentinel verification was not established.
            return if (sentinelIntegration == CheckStatus.NOT_CONNECTED) {
                DiagnosticOutcome.DEGRADED
            } else {
                DiagnosticOutcome.UNKNOWN
            }
        }

        return DiagnosticOutcome.READY
    }
}
