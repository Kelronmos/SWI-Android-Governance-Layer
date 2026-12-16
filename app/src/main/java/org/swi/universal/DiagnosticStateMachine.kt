package org.swi.universal

import com.example.swi.core.DiagnosticOutcome

enum class BootState {
    ANDROID_BOOTED,
    SWI_INITIALIZING,
    DEVICE_OBSERVED,
    SENTINEL_CHECKED,
    EVIDENCE_CHECKED,
    COMPONENTS_RECONCILED,
    RESULT_FINALIZED,
    NOTIFICATION_PUBLISHED,
    COMPLETED,

    // Failure & interruption states
    STARTUP_RESTRICTED,
    PERMISSION_MISSING,
    SENTINEL_UNAVAILABLE,
    EVIDENCE_INVALID,
    EVIDENCE_INCOMPLETE,
    COMPONENT_UNAVAILABLE,
    DIAGNOSTIC_TIMEOUT,
    DIAGNOSTIC_CANCELLED,
    NOTIFICATION_UNAVAILABLE
}

data class StateTransitionRecord(
    val sourceState: BootState,
    val destinationState: BootState,
    val transitionCondition: String,
    val monotonicTimestampMs: Long,
    val evidenceReference: String,
    val outcome: String,
    val failureReason: String? = null
)

sealed class TransitionResult {
    data class Accepted(val record: StateTransitionRecord) : TransitionResult()
    data class Rejected(val reason: String) : TransitionResult()
}

/**
 * Typed diagnostic state machine tracking states from ANDROID_BOOTED to COMPLETED
 * with explicit timeout, cancellation, and failure paths.
 *
 * Enforces immutable finalization: once finalized or terminated, late workers cannot
 * overwrite the final outcome or state transitions.
 */
class DiagnosticStateMachine(
    val runId: String,
    val initialTimestampMs: Long,
    val normalTargetMs: Long = 4_700L,
    val absoluteDeadlineMs: Long = 9_400L
) {
    private val lock = Any()
    private var _currentState: BootState = BootState.ANDROID_BOOTED
    private var _resultFinalized: Boolean = false
    private var _finalOutcome: DiagnosticOutcome? = null
    private val _transitions = mutableListOf(
        StateTransitionRecord(
            sourceState = BootState.ANDROID_BOOTED,
            destinationState = BootState.ANDROID_BOOTED,
            transitionCondition = "Boot diagnostic state machine initialized",
            monotonicTimestampMs = initialTimestampMs,
            evidenceReference = "run:$runId",
            outcome = "OBSERVED"
        )
    )

    val currentState: BootState
        get() = synchronized(lock) { _currentState }

    val isFinalized: Boolean
        get() = synchronized(lock) { _resultFinalized }

    val finalOutcome: DiagnosticOutcome?
        get() = synchronized(lock) { _finalOutcome }

    val transitions: List<StateTransitionRecord>
        get() = synchronized(lock) { _transitions.toList() }

    fun elapsedMs(monotonicNowMs: Long): Long =
        (monotonicNowMs - initialTimestampMs).coerceAtLeast(0L)

    fun remainingBudgetMs(monotonicNowMs: Long): Long =
        (absoluteDeadlineMs - elapsedMs(monotonicNowMs)).coerceAtLeast(0L)

    fun isWithinNormalTarget(monotonicNowMs: Long): Boolean =
        elapsedMs(monotonicNowMs) <= normalTargetMs

    fun isDeadlineExceeded(monotonicNowMs: Long): Boolean =
        elapsedMs(monotonicNowMs) >= absoluteDeadlineMs

    fun enforceDeadlineIfExceeded(monotonicNowMs: Long): TransitionResult? = synchronized(lock) {
        if (canAcceptLateWorkerUpdate() && isDeadlineExceeded(monotonicNowMs)) {
            markTimeout(absoluteDeadlineMs, monotonicNowMs)
        } else {
            null
        }
    }

    fun canAcceptLateWorkerUpdate(): Boolean = synchronized(lock) {
        !_resultFinalized &&
            _currentState != BootState.COMPLETED &&
            _currentState != BootState.DIAGNOSTIC_CANCELLED
    }

    fun transitionTo(
        destination: BootState,
        condition: String,
        monotonicTimestampMs: Long,
        evidenceReference: String,
        outcome: String,
        failureReason: String? = null
    ): TransitionResult = synchronized(lock) {
        if (_currentState == BootState.COMPLETED ||
            _currentState == BootState.DIAGNOSTIC_CANCELLED
        ) {
            return TransitionResult.Rejected(
                "Terminal state $_currentState already reached; late transition to $destination rejected."
            )
        }

        if (_resultFinalized && !isPostFinalizationAllowed(_currentState, destination)) {
            return TransitionResult.Rejected(
                "Result already finalized ($_finalOutcome); late worker transition to $destination rejected."
            )
        }

        if (!isValidTransition(_currentState, destination)) {
            return TransitionResult.Rejected(
                "Invalid transition from $_currentState to $destination."
            )
        }

        val record = StateTransitionRecord(
            sourceState = _currentState,
            destinationState = destination,
            transitionCondition = condition,
            monotonicTimestampMs = monotonicTimestampMs,
            evidenceReference = evidenceReference,
            outcome = outcome,
            failureReason = failureReason
        )
        _currentState = destination
        _transitions.add(record)

        if (destination == BootState.RESULT_FINALIZED ||
            destination == BootState.DIAGNOSTIC_TIMEOUT ||
            destination == BootState.DIAGNOSTIC_CANCELLED
        ) {
            _resultFinalized = true
        }
        return TransitionResult.Accepted(record)
    }

    fun markStartupRestricted(reason: String, monotonicTimestampMs: Long): TransitionResult =
        transitionTo(
            destination = BootState.STARTUP_RESTRICTED,
            condition = "Android/OEM restricted startup background execution",
            monotonicTimestampMs = monotonicTimestampMs,
            evidenceReference = "restriction:background",
            outcome = "UNKNOWN",
            failureReason = reason
        )

    fun markPermissionMissing(permission: String, monotonicTimestampMs: Long): TransitionResult =
        transitionTo(
            destination = BootState.PERMISSION_MISSING,
            condition = "Required permission unavailable: $permission",
            monotonicTimestampMs = monotonicTimestampMs,
            evidenceReference = "perm:$permission",
            outcome = "DEGRADED",
            failureReason = "Missing permission $permission"
        )

    fun markTimeout(deadlineMs: Long, monotonicTimestampMs: Long): TransitionResult =
        transitionTo(
            destination = BootState.DIAGNOSTIC_TIMEOUT,
            condition = "Absolute deadline (${deadlineMs}ms) reached",
            monotonicTimestampMs = monotonicTimestampMs,
            evidenceReference = "deadline:$deadlineMs",
            outcome = "UNKNOWN",
            failureReason = "DIAGNOSTIC_TIMEOUT"
        )

    fun markCancelled(reason: String, monotonicTimestampMs: Long): TransitionResult =
        transitionTo(
            destination = BootState.DIAGNOSTIC_CANCELLED,
            condition = "Diagnostic execution cancelled",
            monotonicTimestampMs = monotonicTimestampMs,
            evidenceReference = "run:$runId",
            outcome = "UNKNOWN",
            failureReason = reason
        )

    fun lockFinalOutcome(outcome: DiagnosticOutcome) = synchronized(lock) {
        if (_finalOutcome == null) {
            _finalOutcome = outcome
            _resultFinalized = true
        }
    }

    private fun isPostFinalizationAllowed(from: BootState, to: BootState): Boolean {
        return when (from) {
            BootState.COMPONENTS_RECONCILED,
            BootState.COMPONENT_UNAVAILABLE -> to == BootState.RESULT_FINALIZED
            BootState.RESULT_FINALIZED,
            BootState.DIAGNOSTIC_TIMEOUT,
            BootState.STARTUP_RESTRICTED,
            BootState.PERMISSION_MISSING -> to in setOf(
                BootState.RESULT_FINALIZED,
                BootState.NOTIFICATION_PUBLISHED,
                BootState.NOTIFICATION_UNAVAILABLE,
                BootState.COMPLETED
            )
            BootState.NOTIFICATION_PUBLISHED,
            BootState.NOTIFICATION_UNAVAILABLE -> to == BootState.COMPLETED
            else -> false
        }
    }

    private fun isValidTransition(from: BootState, to: BootState): Boolean {
        if (to == BootState.DIAGNOSTIC_TIMEOUT || to == BootState.DIAGNOSTIC_CANCELLED) {
            return !_resultFinalized
        }

        return when (from) {
            BootState.ANDROID_BOOTED -> to in setOf(
                BootState.SWI_INITIALIZING,
                BootState.STARTUP_RESTRICTED,
                BootState.PERMISSION_MISSING
            )
            BootState.SWI_INITIALIZING -> to in setOf(
                BootState.DEVICE_OBSERVED,
                BootState.STARTUP_RESTRICTED,
                BootState.PERMISSION_MISSING
            )
            BootState.DEVICE_OBSERVED -> to in setOf(
                BootState.SENTINEL_CHECKED,
                BootState.SENTINEL_UNAVAILABLE
            )
            BootState.SENTINEL_CHECKED,
            BootState.SENTINEL_UNAVAILABLE -> to in setOf(
                BootState.EVIDENCE_CHECKED,
                BootState.EVIDENCE_INVALID,
                BootState.EVIDENCE_INCOMPLETE
            )
            BootState.EVIDENCE_CHECKED,
            BootState.EVIDENCE_INVALID,
            BootState.EVIDENCE_INCOMPLETE -> to in setOf(
                BootState.COMPONENTS_RECONCILED,
                BootState.COMPONENT_UNAVAILABLE
            )
            BootState.COMPONENTS_RECONCILED,
            BootState.COMPONENT_UNAVAILABLE -> to == BootState.RESULT_FINALIZED
            BootState.RESULT_FINALIZED -> to in setOf(
                BootState.NOTIFICATION_PUBLISHED,
                BootState.NOTIFICATION_UNAVAILABLE
            )
            BootState.NOTIFICATION_PUBLISHED,
            BootState.NOTIFICATION_UNAVAILABLE -> to == BootState.COMPLETED
            BootState.DIAGNOSTIC_TIMEOUT -> to in setOf(
                BootState.NOTIFICATION_PUBLISHED,
                BootState.NOTIFICATION_UNAVAILABLE,
                BootState.COMPLETED
            )
            BootState.STARTUP_RESTRICTED,
            BootState.PERMISSION_MISSING -> to in setOf(
                BootState.RESULT_FINALIZED,
                BootState.NOTIFICATION_UNAVAILABLE,
                BootState.COMPLETED
            )
            BootState.DIAGNOSTIC_CANCELLED,
            BootState.COMPLETED -> false
        }
    }
}
