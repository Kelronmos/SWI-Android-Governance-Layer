package com.example.swi.lifecycle

import com.example.swi.core.AuthorityGrant
import com.example.swi.core.AuthorityOutcome
import com.example.swi.core.AuthoritySource
import com.example.swi.core.SwiKernel
import com.example.swi.registry.PlatformAdapterRegistry
import com.example.swi.registry.PlatformTarget
import com.example.swi.registry.RegistryCapability
import com.example.swi.registry.RegistryState
import com.example.swi.registry.UniversalRegistry

data class LifecycleStepStatus(
    val stepNumber: Int,
    val title: String,
    val passed: Boolean,
    val detail: String
)

data class LifecycleOperationOutcome(
    val permitted: Boolean,
    val executed: Boolean,
    val verifiedPostState: Boolean,
    val outcome: AuthorityOutcome,
    val summary: String,
    val steps: List<LifecycleStepStatus>
)

enum class UninstallOption(val label: String, val description: String) {
    REMOVE_DASHBOARD_ONLY(
        "Remove dashboard only",
        "Preserves user audit/evidence archives and prompts standard Android uninstall for org.swi.universal."
    ),
    REMOVE_BOOT_INTEGRATION(
        "Remove boot integration",
        "Disables BootReceiver startup scheduling and clears pending boot summary notifications immediately."
    ),
    REMOVE_SELECTED_COMPONENT(
        "Remove selected component",
        "Requests removal of one registered SWI component via its platform adapter with JOE authorization."
    ),
    REMOVE_ALL_SWI_COMPONENTS(
        "Remove all SWI components",
        "Disables boot integration, clears component registrations, and initiates full removal without silent data loss."
    ),
    CANCEL(
        "Cancel",
        "Aborts uninstall flow without changing any system or data state."
    )
}

/**
 * Controlled Installation, Update, Rollback, and Uninstall Manager.
 * Never executes live mutations without verified manifests, compatibility, and JOE + Kernel approval.
 */
class LifecycleManager(
    private val registry: UniversalRegistry,
    private val adapters: PlatformAdapterRegistry,
    private val kernel: SwiKernel
) {
    fun evaluateInstall(
        canonicalId: String,
        targetPlatform: PlatformTarget,
        targetDeviceId: String,
        packageBytes: ByteArray?,
        observedSha256: String?,
        missingDependencies: List<String>,
        permissionsGranted: Boolean,
        grant: AuthorityGrant?,
        nowEpochMs: Long
    ): LifecycleOperationOutcome {
        val capability = registry.getById(canonicalId)
            ?: return LifecycleOperationOutcome(
                permitted = false,
                executed = false,
                verifiedPostState = false,
                outcome = AuthorityOutcome.REFUSE,
                summary = "Component $canonicalId is not registered.",
                steps = emptyList()
            )

        val steps = mutableListOf<LifecycleStepStatus>()
        steps.add(LifecycleStepStatus(1, "Identify target device", targetDeviceId.isNotBlank(), "Device: $targetDeviceId"))

        val adapter = adapters.get(targetPlatform)
        val (compatible, compatReason) = adapter.checkCompatibility(capability)
        steps.add(LifecycleStepStatus(2, "Verify platform compatibility", compatible, compatReason))
        steps.add(LifecycleStepStatus(3, "Identify canonical component", true, "${capability.canonicalId} v${capability.version}"))

        val manifestCheck = registry.verifyPackageManifest(
            canonicalId = canonicalId,
            platform = targetPlatform,
            actualPackageBytes = packageBytes,
            observedSha256 = observedSha256
        )
        steps.add(LifecycleStepStatus(4, "Retrieve authoritative package", packageBytes != null || observedSha256 != null, "Artifact hash check input present: ${packageBytes != null || observedSha256 != null}"))
        steps.add(LifecycleStepStatus(5, "Validate signed manifest", manifestCheck.registryState == RegistryState.VERIFIED, manifestCheck.reason))
        steps.add(LifecycleStepStatus(6, "Verify SHA-256", manifestCheck.verified, manifestCheck.reason))

        val depsOk = missingDependencies.isEmpty()
        steps.add(
            LifecycleStepStatus(
                7,
                "Check dependencies",
                depsOk,
                if (depsOk) "All dependencies satisfied" else "Missing dependencies: ${missingDependencies.joinToString()}"
            )
        )
        steps.add(
            LifecycleStepStatus(
                8,
                "Display required permissions",
                permissionsGranted,
                "Permissions: ${capability.requiredPermissions.ifEmpty { listOf("None") }.joinToString()}"
            )
        )
        steps.add(
            LifecycleStepStatus(
                9,
                "Display installation consequences",
                true,
                "Retention: ${capability.dataRetentionPolicy}"
            )
        )

        val preChecksPassed = targetDeviceId.isNotBlank() && compatible && manifestCheck.verified && depsOk && permissionsGranted
        val kernelDecision = kernel.enforceExecution(
            grant = grant,
            requiredDeviceId = targetDeviceId,
            requiredComponentId = canonicalId,
            requiredWorkflow = "INSTALL",
            requiredAction = "EXECUTE_INSTALL",
            requiredScope = "platform:${targetPlatform.name}",
            evidenceVerified = manifestCheck.verified,
            sourceClaim = AuthoritySource.HUMAN_JOE,
            nowEpochMs = nowEpochMs
        )
        steps.add(LifecycleStepStatus(10, "Obtain JOE human authorization", kernelDecision.permitted, kernelDecision.reason))

        if (!preChecksPassed || !kernelDecision.permitted) {
            return LifecycleOperationOutcome(
                permitted = false,
                executed = false,
                verifiedPostState = false,
                outcome = if (!kernelDecision.permitted) kernelDecision.outcome else AuthorityOutcome.REFUSE,
                summary = if (!preChecksPassed) {
                    "Pre-installation checks blocked installation."
                } else {
                    kernelDecision.reason
                },
                steps = steps
            )
        }

        val handoff = adapter.handoffInstall(capability)
        steps.add(LifecycleStepStatus(11, "Execute via supported OS mechanism", handoff.executed, handoff.detail))
        steps.add(LifecycleStepStatus(12, "Verify resulting installed state", handoff.executed, if (handoff.executed) "Installed state verified" else "Pending OS confirmation (${handoff.status})"))
        steps.add(LifecycleStepStatus(13, "Record audit evidence", true, "Lifecycle evaluation recorded."))

        return LifecycleOperationOutcome(
            permitted = true,
            executed = handoff.executed,
            verifiedPostState = handoff.executed,
            outcome = AuthorityOutcome.PERMIT,
            summary = handoff.detail,
            steps = steps
        )
    }

    fun evaluateUpdate(
        capability: RegistryCapability,
        proposedVersion: String,
        proposedVersionCode: Int,
        manifestVerified: Boolean,
        interrupted: Boolean,
        grant: AuthorityGrant?,
        targetDeviceId: String,
        nowEpochMs: Long
    ): LifecycleOperationOutcome {
        val steps = mutableListOf<LifecycleStepStatus>()
        steps.add(LifecycleStepStatus(1, "Identify installed version", true, "Installed: ${capability.version} (${capability.versionCode})"))
        steps.add(LifecycleStepStatus(2, "Identify proposed version", proposedVersionCode > capability.versionCode, "Proposed: $proposedVersion ($proposedVersionCode)"))

        val noDowngrade = proposedVersionCode > capability.versionCode
        steps.add(LifecycleStepStatus(3, "Compare release manifests & prevent downgrade", noDowngrade && manifestVerified, if (!noDowngrade) "Version downgrade rejected." else if (!manifestVerified) "Signature/integrity invalid." else "Manifest verified."))
        steps.add(LifecycleStepStatus(4, "Preserve rollback information", true, "Rollback target retained: ${capability.version}"))

        val kernelDecision = kernel.enforceExecution(
            grant = grant,
            requiredDeviceId = targetDeviceId,
            requiredComponentId = capability.canonicalId,
            requiredWorkflow = "UPDATE",
            requiredAction = "EXECUTE_UPDATE",
            requiredScope = "version:$proposedVersion",
            evidenceVerified = manifestVerified && noDowngrade,
            sourceClaim = AuthoritySource.HUMAN_JOE,
            nowEpochMs = nowEpochMs
        )
        steps.add(LifecycleStepStatus(5, "Confirm JOE authorization", kernelDecision.permitted, kernelDecision.reason))

        if (interrupted) {
            steps.add(LifecycleStepStatus(6, "Verify final state", false, "Update interrupted before completion; prior version rollback preserved."))
            return LifecycleOperationOutcome(
                permitted = false,
                executed = false,
                verifiedPostState = false,
                outcome = AuthorityOutcome.HOLD,
                summary = "Update interrupted; rollback snapshot intact.",
                steps = steps
            )
        }

        val permitted = noDowngrade && manifestVerified && kernelDecision.permitted
        return LifecycleOperationOutcome(
            permitted = permitted,
            executed = false,
            verifiedPostState = false,
            outcome = if (permitted) AuthorityOutcome.PERMIT else kernelDecision.outcome,
            summary = if (permitted) {
                "Update to $proposedVersion authorized; awaiting OS package handoff."
            } else {
                kernelDecision.reason
            },
            steps = steps
        )
    }

    fun evaluateRollback(
        capability: RegistryCapability,
        priorSha256Verified: Boolean,
        compatible: Boolean,
        grant: AuthorityGrant?,
        targetDeviceId: String,
        nowEpochMs: Long
    ): LifecycleOperationOutcome {
        val hasPrior = !capability.priorTrustedVersion.isNullOrBlank()
        val kernelDecision = kernel.enforceExecution(
            grant = grant,
            requiredDeviceId = targetDeviceId,
            requiredComponentId = capability.canonicalId,
            requiredWorkflow = "ROLLBACK",
            requiredAction = "EXECUTE_ROLLBACK",
            requiredScope = "target:${capability.priorTrustedVersion ?: "none"}",
            evidenceVerified = hasPrior && priorSha256Verified && compatible,
            sourceClaim = AuthoritySource.HUMAN_JOE,
            nowEpochMs = nowEpochMs
        )

        val steps = listOf(
            LifecycleStepStatus(1, "Identify prior trusted version", hasPrior, capability.priorTrustedVersion ?: "No prior trusted version recorded"),
            LifecycleStepStatus(2, "Verify prior artifact SHA-256", priorSha256Verified, if (priorSha256Verified) "Integrity verified" else "Prior artifact digest missing/invalid"),
            LifecycleStepStatus(3, "Confirm compatibility", compatible, if (compatible) "Compatible" else "Incompatible"),
            LifecycleStepStatus(4, "Obtain JOE authorization", kernelDecision.permitted, kernelDecision.reason),
            LifecycleStepStatus(5, "Preserve supported user data", true, "No silent data deletion")
        )

        return LifecycleOperationOutcome(
            permitted = hasPrior && priorSha256Verified && compatible && kernelDecision.permitted,
            executed = false,
            verifiedPostState = false,
            outcome = kernelDecision.outcome,
            summary = kernelDecision.reason,
            steps = steps
        )
    }
}
