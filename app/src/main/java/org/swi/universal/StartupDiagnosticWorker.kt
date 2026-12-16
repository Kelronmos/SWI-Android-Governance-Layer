package org.swi.universal

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.swi.SwiServiceLocator
import com.example.swi.core.SwiInvariants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * WorkManager worker executing bounded SWI startup diagnostics after boot or manual test trigger.
 * Never launches activities and enforces strict 4.7s target / 9.4s hard deadline bounds.
 */
class StartupDiagnosticWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = SwiServiceLocator.getInstance(applicationContext)
        val trigger = inputData.getString(KEY_TRIGGER) ?: "WORKMANAGER_TRIGGER"
        val requestedRunId = inputData.getString(KEY_RUN_ID)
        val requestedTargetMs = inputData.getLong(KEY_NORMAL_TARGET_MS, NORMAL_TARGET_MS)
        val requestedDeadlineMs = inputData.getLong(KEY_ABSOLUTE_DEADLINE_MS, ABSOLUTE_DEADLINE_MS)
        // Strict time bounds: callers may tighten bounds for testing, never loosen past 4.7s / 9.4s.
        val clampedDeadlineMs = requestedDeadlineMs.coerceIn(100L, ABSOLUTE_DEADLINE_MS)
        val clampedTargetMs = requestedTargetMs.coerceIn(50L, minOf(NORMAL_TARGET_MS, clampedDeadlineMs))

        return try {
            var timedOutAtWorkerBoundary = false
            val record = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                withTimeoutOrNull(clampedDeadlineMs + WORKER_TIMEOUT_GRACE_MS) {
                    container.bootCoordinator.runDiagnostic(
                        trigger = trigger,
                        requestedRunId = requestedRunId,
                        absoluteDeadlineMs = clampedDeadlineMs,
                        normalTargetMs = clampedTargetMs
                    )
                }
            } ?: run {
                timedOutAtWorkerBoundary = true
                null
            }

            if (timedOutAtWorkerBoundary) {
                container.auditRepository.recordEvent(
                    category = "STARTUP_WORKER",
                    summary = "StartupDiagnosticWorker outer hard guard triggered at ${clampedDeadlineMs + WORKER_TIMEOUT_GRACE_MS}ms for trigger=$trigger.",
                    outcome = "DIAGNOSTIC_TIMEOUT"
                )
                Result.success(
                    workDataOf(
                        KEY_OUTCOME to "UNKNOWN",
                        KEY_TRIGGER to trigger,
                        KEY_TIMED_OUT to true,
                        KEY_EXCEEDED_NORMAL_TARGET to true,
                        KEY_TERMINAL_STATE to BootState.DIAGNOSTIC_TIMEOUT.name
                    )
                )
            } else if (record == null) {
                Result.success(
                    workDataOf(
                        KEY_OUTCOME to "DEDUPLICATED",
                        KEY_TRIGGER to trigger
                    )
                )
            } else {
                val terminalState = record.stateTransitions.lastOrNull()?.destinationState?.name
                    ?: BootState.COMPLETED.name
                Result.success(
                    workDataOf(
                        KEY_RUN_ID to record.runId,
                        KEY_OUTCOME to record.result.name,
                        KEY_DURATION_MS to record.durationMs,
                        KEY_TIMED_OUT to record.timedOut,
                        KEY_EXCEEDED_NORMAL_TARGET to record.exceededNormalTarget,
                        KEY_TERMINAL_STATE to terminalState,
                        KEY_NOTIFICATION_PUBLISHED to record.notificationPublished
                    )
                )
            }
        } catch (ce: CancellationException) {
            container.auditRepository.recordEvent(
                category = "STARTUP_WORKER",
                summary = "StartupDiagnosticWorker cancelled for trigger=$trigger.",
                outcome = "DIAGNOSTIC_CANCELLED"
            )
            throw ce
        } catch (t: Throwable) {
            container.auditRepository.recordEvent(
                category = "STARTUP_WORKER",
                summary = "StartupDiagnosticWorker failed: ${t.message ?: t::class.java.simpleName}",
                outcome = "UNKNOWN"
            )
            Result.failure(
                workDataOf(
                    KEY_OUTCOME to "UNKNOWN",
                    KEY_ERROR to (t.message ?: "Worker failure")
                )
            )
        }
    }

    companion object {
        const val NORMAL_TARGET_MS = SwiInvariants.NORMAL_TARGET_MS
        const val ABSOLUTE_DEADLINE_MS = SwiInvariants.ABSOLUTE_DEADLINE_MS
        const val WORKER_TIMEOUT_GRACE_MS = 250L

        const val UNIQUE_WORK_NAME = "swi_startup_diagnostic"
        const val WORK_TAG = "swi_boot_diagnostic_tag"
        const val KEY_TRIGGER = "trigger"
        const val KEY_RUN_ID = "run_id"
        const val KEY_NORMAL_TARGET_MS = "normal_target_ms"
        const val KEY_ABSOLUTE_DEADLINE_MS = "absolute_deadline_ms"
        const val KEY_OUTCOME = "outcome"
        const val KEY_DURATION_MS = "duration_ms"
        const val KEY_TIMED_OUT = "timed_out"
        const val KEY_EXCEEDED_NORMAL_TARGET = "exceeded_normal_target"
        const val KEY_TERMINAL_STATE = "terminal_state"
        const val KEY_NOTIFICATION_PUBLISHED = "notification_published"
        const val KEY_ERROR = "error"

        fun enqueue(
            context: Context,
            trigger: String,
            replaceExisting: Boolean = false,
            normalTargetMs: Long = NORMAL_TARGET_MS,
            absoluteDeadlineMs: Long = ABSOLUTE_DEADLINE_MS
        ): UUID {
            val clampedDeadline = absoluteDeadlineMs.coerceIn(100L, ABSOLUTE_DEADLINE_MS)
            val clampedTarget = normalTargetMs.coerceIn(50L, minOf(NORMAL_TARGET_MS, clampedDeadline))
            val runId = "swi-run-${UUID.randomUUID().toString().take(8)}"
            val request = OneTimeWorkRequestBuilder<StartupDiagnosticWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(WORK_TAG)
                .setInputData(
                    workDataOf(
                        KEY_TRIGGER to trigger,
                        KEY_RUN_ID to runId,
                        KEY_NORMAL_TARGET_MS to clampedTarget,
                        KEY_ABSOLUTE_DEADLINE_MS to clampedDeadline
                    )
                )
                .build()

            val policy = if (replaceExisting) {
                ExistingWorkPolicy.REPLACE
            } else {
                ExistingWorkPolicy.KEEP
            }
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
            return request.id
        }
    }
}
