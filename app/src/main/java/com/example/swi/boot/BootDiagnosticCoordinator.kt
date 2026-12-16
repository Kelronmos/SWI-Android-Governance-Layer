package com.example.swi.boot

import com.example.swi.core.BootState
import com.example.swi.core.BootStateMachine
import com.example.swi.core.CheckStatus
import com.example.swi.core.DiagnosticOutcome
import com.example.swi.core.StateTransitionRecord
import com.example.swi.core.SwiInvariants
import com.example.swi.notifications.BootNotificationManager
import com.example.swi.sentinel.SentinelVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class StageTimingBudget(
    val stageName: String,
    val targetBudgetMs: Long,
    val actualDurationMs: Long
)

data class BootDiagnosticRecord(
    val schema: String = SwiInvariants.DIAGNOSTIC_SCHEMA,
    val runId: String,
    val trigger: String,
    val deviceObservation: DeviceObservation?,
    val startMonotonicMs: Long,
    val durationMs: Long,
    val normalTargetMs: Long = SwiInvariants.NORMAL_TARGET_MS,
    val absoluteDeadlineMs: Long = SwiInvariants.ABSOLUTE_DEADLINE_MS,
    val deviceObservationStatus: CheckStatus,
    val sentinelIntegrationStatus: CheckStatus,
    val evidenceIntegrityStatus: CheckStatus,
    val componentRegistryStatus: CheckStatus,
    val result: DiagnosticOutcome,
    val timedOut: Boolean,
    val exceededNormalTarget: Boolean,
    val notificationPublished: Boolean,
    val notificationStatusReason: String,
    val limitations: List<String>,
    val stageTimings: List<StageTimingBudget>,
    val stateTransitions: List<StateTransitionRecord>,
    val authorization: String = "NOT_GRANTED"
) {
    fun toJsonString(): String {
        val root = JSONObject().apply {
            put("schema", schema)
            put("run_id", runId)
            put("trigger", trigger)
            put("device_observation", JSONObject().apply {
                put("manufacturer", deviceObservation?.manufacturer ?: "UNKNOWN")
                put("model", deviceObservation?.model ?: "UNKNOWN")
                put("android_api", deviceObservation?.androidApi ?: -1)
                put("abi", deviceObservation?.primaryAbi ?: "UNKNOWN")
            })
            put("timing", JSONObject().apply {
                put("start_monotonic_ms", startMonotonicMs)
                put("duration_ms", durationMs)
                put("normal_target_ms", normalTargetMs)
                put("absolute_deadline_ms", absoluteDeadlineMs)
                put("exceeded_normal_target", exceededNormalTarget)
                put("timed_out", timedOut)
            })
            put("checks", JSONObject().apply {
                put("device_observation", deviceObservationStatus.name)
                put("sentinel_integration", sentinelIntegrationStatus.name)
                put("evidence_integrity", evidenceIntegrityStatus.name)
                put("component_registry", componentRegistryStatus.name)
            })
            put("result", result.name)
            put("notification_published", notificationPublished)
            put("notification_status_reason", notificationStatusReason)
            put("limitations", JSONArray(limitations))
            put("authorization", authorization)
        }
        return root.toString(2)
    }
}

interface DiagnosticChecksRunner {
    suspend fun observeDevice(): DeviceObservation
    suspend fun verifySentinel(): Pair<CheckStatus, CheckStatus> // (sentinelIntegration, evidenceIntegrity)
    suspend fun checkComponentRegistry(): Pair<CheckStatus, List<String>>
}

class DefaultDiagnosticChecksRunner(
    private val deviceObserver: DeviceObserver,
    private val sentinelVerifier: SentinelVerifier,
    private val registrySummaryCheck: () -> Pair<CheckStatus, List<String>>
) : DiagnosticChecksRunner {
    override suspend fun observeDevice(): DeviceObservation = deviceObserver.observe()

    override suspend fun verifySentinel(): Pair<CheckStatus, CheckStatus> {
        val report = sentinelVerifier.verify()
        return report.sentinelCheckStatus to report.evidenceCheckStatus
    }

    override suspend fun checkComponentRegistry(): Pair<CheckStatus, List<String>> {
        return registrySummaryCheck()
    }
}

/**
 * Coordinates bounded startup diagnostics with:
 * - Monotonic elapsed-time tracking
 * - 4,700 ms normal target & 9,400 ms hard execution deadline
 * - Single-flight deduplication (repeated boot broadcasts cannot run concurrently)
 * - Typed BootStateMachine preventing late worker overwrites
 * - Consolidated single notification publication
 */
class BootDiagnosticCoordinator(
    private val checksRunner: DiagnosticChecksRunner,
    private val notificationManager: BootNotificationManager,
    private val clock: SwiClock = AndroidSwiClock(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onRecordCompleted: (BootDiagnosticRecord) -> Unit = {}
) {
    private val activeRunGuard = AtomicBoolean(false)

    fun isRunActive(): Boolean = activeRunGuard.get()

    suspend fun runDiagnostic(
        trigger: String,
        requestedRunId: String? = null,
        absoluteDeadlineMs: Long = SwiInvariants.ABSOLUTE_DEADLINE_MS,
        normalTargetMs: Long = SwiInvariants.NORMAL_TARGET_MS
    ): BootDiagnosticRecord? {
        if (!activeRunGuard.compareAndSet(false, true)) {
            // Another diagnostic run is active; reject duplicate concurrent execution.
            return null
        }

        val runId = requestedRunId ?: "swi-run-${UUID.randomUUID().toString().take(8)}"
        val startMs = clock.monotonicMillis()
        val stateMachine = BootStateMachine(runId = runId, initialTimestampMs = startMs)
        val stageTimings = mutableListOf<StageTimingBudget>()
        val limitations = mutableListOf<String>()

        var observedDevice: DeviceObservation? = null
        var deviceStatus = CheckStatus.UNKNOWN
        var sentinelStatus = CheckStatus.UNKNOWN
        var evidenceStatus = CheckStatus.UNKNOWN
        var registryStatus = CheckStatus.UNKNOWN
        var timedOut = false

        try {
            val initStart = clock.monotonicMillis()
            stateMachine.transitionTo(
                destination = BootState.SWI_INITIALIZING,
                condition = "Coordinator initialized via $trigger",
                monotonicTimestampMs = initStart,
                evidenceReference = "trigger:$trigger",
                outcome = "OBSERVED"
            )
            stageTimings.add(StageTimingBudget("Coordinator initialization", 300L, clock.monotonicMillis() - initStart))

            val completedWithinDeadline = withContext(ioDispatcher) {
                withTimeoutOrNull(absoluteDeadlineMs) {
                    // 1. Device observation
                    val devStart = clock.monotonicMillis()
                    val devObs = checksRunner.observeDevice()
                    observedDevice = devObs
                    deviceStatus = devObs.checkStatus
                    limitations.addAll(devObs.limitations)
                    stateMachine.transitionTo(
                        destination = BootState.DEVICE_OBSERVED,
                        condition = "Device metadata collected",
                        monotonicTimestampMs = clock.monotonicMillis(),
                        evidenceReference = "device:${devObs.model}",
                        outcome = devObs.checkStatus.name
                    )
                    stageTimings.add(StageTimingBudget("Device observation", 500L, clock.monotonicMillis() - devStart))

                    // 2. Sentinel & Evidence verification
                    val sentStart = clock.monotonicMillis()
                    val (sStatus, eStatus) = checksRunner.verifySentinel()
                    sentinelStatus = sStatus
                    evidenceStatus = eStatus
                    val sentState = if (sStatus == CheckStatus.PASS) {
                        BootState.SENTINEL_CHECKED
                    } else {
                        BootState.SENTINEL_UNAVAILABLE
                    }
                    stateMachine.transitionTo(
                        destination = sentState,
                        condition = "Sentinel integration boundary checked",
                        monotonicTimestampMs = clock.monotonicMillis(),
                        evidenceReference = "sentinel:$sStatus",
                        outcome = sStatus.name,
                        failureReason = if (sStatus == CheckStatus.NOT_CONNECTED) {
                            "Sentinel external daemon NOT_CONNECTED"
                        } else null
                    )
                    stageTimings.add(StageTimingBudget("Sentinel source/integrity checks", 1000L, clock.monotonicMillis() - sentStart))

                    val evStart = clock.monotonicMillis()
                    val evState = when (eStatus) {
                        CheckStatus.PASS -> BootState.EVIDENCE_CHECKED
                        CheckStatus.FAIL -> BootState.EVIDENCE_INVALID
                        else -> BootState.EVIDENCE_INCOMPLETE
                    }
                    stateMachine.transitionTo(
                        destination = evState,
                        condition = "Local evidence integrity evaluated",
                        monotonicTimestampMs = clock.monotonicMillis(),
                        evidenceReference = "evidence:$eStatus",
                        outcome = eStatus.name,
                        failureReason = if (eStatus != CheckStatus.PASS) {
                            "Local evidence status is $eStatus"
                        } else null
                    )
                    stageTimings.add(StageTimingBudget("Local evidence verification", 1200L, clock.monotonicMillis() - evStart))

                    // 3. Component registry check
                    val regStart = clock.monotonicMillis()
                    val (rStatus, regLimitations) = checksRunner.checkComponentRegistry()
                    registryStatus = rStatus
                    limitations.addAll(regLimitations)
                    stateMachine.transitionTo(
                        destination = if (rStatus == CheckStatus.PASS) BootState.COMPONENTS_RECONCILED else BootState.COMPONENT_UNAVAILABLE,
                        condition = "Canonical component registry checked",
                        monotonicTimestampMs = clock.monotonicMillis(),
                        evidenceReference = "registry:$rStatus",
                        outcome = rStatus.name
                    )
                    stageTimings.add(StageTimingBudget("Component registry checks", 700L, clock.monotonicMillis() - regStart))
                    true
                }
            }

            if (completedWithinDeadline == null) {
                timedOut = true
                limitations.add("Diagnostic exceeded ${absoluteDeadlineMs}ms hard execution deadline; unfinished checks classified as UNKNOWN.")
                stateMachine.transitionTo(
                    destination = BootState.DIAGNOSTIC_TIMEOUT,
                    condition = "Absolute deadline (${absoluteDeadlineMs}ms) reached",
                    monotonicTimestampMs = clock.monotonicMillis(),
                    evidenceReference = "deadline:$absoluteDeadlineMs",
                    outcome = "UNKNOWN",
                    failureReason = "DIAGNOSTIC_TIMEOUT"
                )
            }

            val reconcileStart = clock.monotonicMillis()
            val derivedOutcome = SwiInvariants.deriveFinalDiagnosticOutcome(
                deviceObservation = deviceStatus,
                sentinelIntegration = sentinelStatus,
                evidenceIntegrity = evidenceStatus,
                componentRegistry = registryStatus,
                timedOut = timedOut,
                interrupted = false
            )
            if (!timedOut) {
                stateMachine.transitionTo(
                    destination = BootState.RESULT_FINALIZED,
                    condition = "Final outcome derived strictly from checks",
                    monotonicTimestampMs = clock.monotonicMillis(),
                    evidenceReference = "outcome:${derivedOutcome.name}",
                    outcome = derivedOutcome.name
                )
            }
            stateMachine.lockFinalOutcome(derivedOutcome)
            stageTimings.add(StageTimingBudget("Result reconciliation", 300L, clock.monotonicMillis() - reconcileStart))

            val notifStart = clock.monotonicMillis()
            val notifResult = notificationManager.publishBootSummary(
                runId = runId,
                outcome = derivedOutcome,
                isCancelledOrLate = false
            )
            if (!notifResult.published) {
                limitations.add("Notification not delivered: ${notifResult.reason}")
            }
            stateMachine.transitionTo(
                destination = notifResult.state,
                condition = notifResult.reason,
                monotonicTimestampMs = clock.monotonicMillis(),
                evidenceReference = "notif:${notifResult.notificationId}",
                outcome = if (notifResult.published) "PUBLISHED" else "UNAVAILABLE",
                failureReason = if (!notifResult.published) notifResult.reason else null
            )
            stateMachine.transitionTo(
                destination = BootState.COMPLETED,
                condition = "Diagnostic lifecycle finished and resources released",
                monotonicTimestampMs = clock.monotonicMillis(),
                evidenceReference = "run:$runId",
                outcome = derivedOutcome.name
            )
            stageTimings.add(StageTimingBudget("UI/notification preparation", 300L, clock.monotonicMillis() - notifStart))

            val totalDurationMs = (clock.monotonicMillis() - startMs).coerceAtLeast(0L)
            val record = BootDiagnosticRecord(
                runId = runId,
                trigger = trigger,
                deviceObservation = observedDevice,
                startMonotonicMs = startMs,
                durationMs = totalDurationMs,
                normalTargetMs = normalTargetMs,
                absoluteDeadlineMs = absoluteDeadlineMs,
                deviceObservationStatus = deviceStatus,
                sentinelIntegrationStatus = sentinelStatus,
                evidenceIntegrityStatus = evidenceStatus,
                componentRegistryStatus = registryStatus,
                result = derivedOutcome,
                timedOut = timedOut,
                exceededNormalTarget = totalDurationMs > normalTargetMs,
                notificationPublished = notifResult.published,
                notificationStatusReason = notifResult.reason,
                limitations = limitations.distinct(),
                stageTimings = stageTimings,
                stateTransitions = stateMachine.transitions,
                authorization = "NOT_GRANTED"
            )
            onRecordCompleted(record)
            return record
        } catch (ce: CancellationException) {
            stateMachine.transitionTo(
                destination = BootState.DIAGNOSTIC_CANCELLED,
                condition = "Diagnostic coroutine cancelled",
                monotonicTimestampMs = clock.monotonicMillis(),
                evidenceReference = "run:$runId",
                outcome = "UNKNOWN",
                failureReason = ce.message
            )
            throw ce
        } finally {
            activeRunGuard.set(false)
        }
    }
}
