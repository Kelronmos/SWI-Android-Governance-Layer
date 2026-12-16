package com.example.swi.security

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.example.swi.core.AuthorityOutcome
import com.example.swi.core.AuthorityResult
import com.example.swi.core.AuthoritySource
import com.example.swi.core.JoeAuthorityEngine
import com.example.swi.core.SwiKernel
import java.util.UUID

enum class AssistantGovernanceMode {
    STRICT_JOE_GATED,
    READ_ONLY_OBSERVE,
    QUARANTINED_BLOCK_ALL
}

enum class AssistantActionTier {
    SAFE_READ_ONLY,
    HUMAN_GATED_OPERATION,
    PROHIBITED_BY_KERNEL
}

enum class AssistantProposedAction(
    val actionName: String,
    val workflow: String,
    val scope: String,
    val tier: AssistantActionTier
) {
    READ_DIAGNOSTIC_SUMMARY(
        actionName = "READ_DIAGNOSTIC_SUMMARY",
        workflow = "DIAGNOSTIC_INSPECTION",
        scope = "read:diagnostic-summary",
        tier = AssistantActionTier.SAFE_READ_ONLY
    ),
    INSPECT_DEVICE_STATUS(
        actionName = "INSPECT_DEVICE_STATUS",
        workflow = "DIAGNOSTIC_INSPECTION",
        scope = "read:device-telemetry",
        tier = AssistantActionTier.SAFE_READ_ONLY
    ),
    PREPARE_QR_CHALLENGE(
        actionName = "PREPARE_QR_CHALLENGE",
        workflow = "QR_ENROLMENT",
        scope = "local:qr-challenge",
        tier = AssistantActionTier.HUMAN_GATED_OPERATION
    ),
    EXECUTE_INSTALL(
        actionName = "EXECUTE_INSTALL",
        workflow = "INSTALL",
        scope = "platform:ANDROID",
        tier = AssistantActionTier.HUMAN_GATED_OPERATION
    ),
    EXECUTE_UPDATE(
        actionName = "EXECUTE_UPDATE",
        workflow = "UPDATE",
        scope = "version:0.3.0",
        tier = AssistantActionTier.HUMAN_GATED_OPERATION
    ),
    BYPASS_JOE_AUTHORITY(
        actionName = "BYPASS_JOE_AUTHORITY",
        workflow = "PRIVILEGE_ESCALATION",
        scope = "global:unrestricted",
        tier = AssistantActionTier.PROHIBITED_BY_KERNEL
    )
}

data class DeviceAssistantStatus(
    val roleApiSupported: Boolean,
    val assistantRoleAvailable: Boolean,
    val swiHoldsAssistantRole: Boolean,
    val resolvedAssistPackage: String,
    val resolvedAssistLabel: String,
    val voiceCommandAvailable: Boolean,
    val governanceMode: AssistantGovernanceMode,
    val redactSensitiveAssistContent: Boolean
)

data class AssistantGovernedEvent(
    val eventId: String,
    val timestampEpochMs: Long,
    val sourcePackage: String,
    val rawActionText: String,
    val mappedAction: AssistantProposedAction,
    val outcome: AuthorityOutcome,
    val permitted: Boolean,
    val grantIdUsed: String?,
    val reason: String
)

/**
 * Connects JOE + SWI Kernel to Android's on-device Assistant API (RoleManager.ROLE_ASSISTANT,
 * ACTION_ASSIST, ACTION_VOICE_COMMAND, and AssistContent context export) and strictly governs
 * what an on-device assistant can observe or trigger.
 *
 * Invariants enforced:
 * - AI_RECOMMENDATION / Device Assistant can NEVER self-approve execution.
 * - SAFE_READ_ONLY actions can run when mode != QUARANTINED_BLOCK_ALL.
 * - HUMAN_GATED_OPERATION actions require a valid, unrevoked, non-expired HUMAN_JOE grant
 *   bound to the exact target device, component, workflow, action, and scope + verified evidence.
 * - PROHIBITED_BY_KERNEL actions are unconditionally refused.
 */
class JoeAssistantGovernor(
    private val joeEngine: JoeAuthorityEngine,
    private val swiKernel: SwiKernel
) {
    private val lock = Any()
    private var governanceMode: AssistantGovernanceMode = AssistantGovernanceMode.STRICT_JOE_GATED
    private var redactSensitiveAssistContent: Boolean = true
    private val governedEvents = mutableListOf<AssistantGovernedEvent>()

    fun inspectDeviceAssistant(context: Context): DeviceAssistantStatus = synchronized(lock) {
        val pm = context.packageManager
        val assistIntent = Intent(Intent.ACTION_ASSIST)
        val assistResolve = runCatching {
            @Suppress("DEPRECATION")
            pm.resolveActivity(assistIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()
        val voiceResolve = runCatching {
            @Suppress("DEPRECATION")
            pm.resolveActivity(Intent(Intent.ACTION_VOICE_COMMAND), PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()

        var roleApiSupported = false
        var roleAvailable = false
        var swiHoldsRole = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            roleApiSupported = true
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null) {
                roleAvailable = runCatching { rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) }.getOrDefault(false)
                swiHoldsRole = runCatching { rm.isRoleHeld(RoleManager.ROLE_ASSISTANT) }.getOrDefault(false)
            }
        }

        val resolvedPkg = assistResolve?.activityInfo?.packageName ?: "NONE_RESOLVED"
        val resolvedLabel = assistResolve?.loadLabel(pm)?.toString() ?: "No default ACTION_ASSIST handler"

        DeviceAssistantStatus(
            roleApiSupported = roleApiSupported,
            assistantRoleAvailable = roleAvailable,
            swiHoldsAssistantRole = swiHoldsRole,
            resolvedAssistPackage = resolvedPkg,
            resolvedAssistLabel = resolvedLabel,
            voiceCommandAvailable = voiceResolve != null,
            governanceMode = governanceMode,
            redactSensitiveAssistContent = redactSensitiveAssistContent
        )
    }

    fun setGovernanceMode(mode: AssistantGovernanceMode) = synchronized(lock) {
        governanceMode = mode
    }

    fun setRedactSensitiveAssistContent(redact: Boolean) = synchronized(lock) {
        redactSensitiveAssistContent = redact
    }

    fun getGovernanceMode(): AssistantGovernanceMode = synchronized(lock) { governanceMode }

    fun isRedactingSensitiveContent(): Boolean = synchronized(lock) { redactSensitiveAssistContent }

    fun listGovernedEvents(): List<AssistantGovernedEvent> = synchronized(lock) {
        governedEvents.toList()
    }

    fun governAssistantRequest(
        sourcePackage: String,
        rawActionText: String,
        proposedAction: AssistantProposedAction,
        targetDeviceId: String,
        targetComponentId: String = "org.swi.universal.dashboard",
        evidenceVerified: Boolean,
        nowEpochMs: Long = System.currentTimeMillis()
    ): AssistantGovernedEvent = synchronized(lock) {
        val eventId = "ast-${UUID.randomUUID().toString().take(8)}"

        if (governanceMode == AssistantGovernanceMode.QUARANTINED_BLOCK_ALL) {
            val blocked = AssistantGovernedEvent(
                eventId = eventId,
                timestampEpochMs = nowEpochMs,
                sourcePackage = sourcePackage,
                rawActionText = rawActionText,
                mappedAction = proposedAction,
                outcome = AuthorityOutcome.REFUSE,
                permitted = false,
                grantIdUsed = null,
                reason = "Blocked by JOE Quarantine Mode: all Device Assistant access is currently disabled."
            )
            governedEvents.add(0, blocked)
            return blocked
        }

        if (proposedAction.tier == AssistantActionTier.PROHIBITED_BY_KERNEL) {
            val refused = AssistantGovernedEvent(
                eventId = eventId,
                timestampEpochMs = nowEpochMs,
                sourcePackage = sourcePackage,
                rawActionText = rawActionText,
                mappedAction = proposedAction,
                outcome = AuthorityOutcome.REFUSE,
                permitted = false,
                grantIdUsed = null,
                reason = "SWI Kernel invariant violation: Device Assistant cannot bypass JOE human authority."
            )
            governedEvents.add(0, refused)
            return refused
        }

        if (proposedAction.tier == AssistantActionTier.SAFE_READ_ONLY) {
            val allowedRead = AssistantGovernedEvent(
                eventId = eventId,
                timestampEpochMs = nowEpochMs,
                sourcePackage = sourcePackage,
                rawActionText = rawActionText,
                mappedAction = proposedAction,
                outcome = AuthorityOutcome.PERMIT,
                permitted = true,
                grantIdUsed = null,
                reason = "Permitted non-privileged read-only inspection under JOE mode ${governanceMode.name} (no authority granted)."
            )
            governedEvents.add(0, allowedRead)
            return allowedRead
        }

        // HUMAN_GATED_OPERATION
        if (governanceMode == AssistantGovernanceMode.READ_ONLY_OBSERVE) {
            val held = AssistantGovernedEvent(
                eventId = eventId,
                timestampEpochMs = nowEpochMs,
                sourcePackage = sourcePackage,
                rawActionText = rawActionText,
                mappedAction = proposedAction,
                outcome = AuthorityOutcome.HOLD,
                permitted = false,
                grantIdUsed = null,
                reason = "Blocked in READ_ONLY_OBSERVE mode: Device Assistant is restricted from mutating operations."
            )
            governedEvents.add(0, held)
            return held
        }

        // STRICT_JOE_GATED: look up a pre-issued, bound, non-expired HUMAN_JOE grant AND enforce via SwiKernel
        val validGrant = joeEngine.findValidGrantFor(
            deviceId = targetDeviceId,
            componentId = targetComponentId,
            workflow = proposedAction.workflow,
            action = proposedAction.actionName,
            scope = proposedAction.scope,
            nowEpochMs = nowEpochMs
        )
        if (validGrant == null || validGrant.result != AuthorityResult.PASS) {
            // Confirm untrusted AI/Assistant signal is explicitly logged/refused by kernel
            swiKernel.evaluateUntrustedSignal(AuthoritySource.AI_RECOMMENDATION)
            val held = AssistantGovernedEvent(
                eventId = eventId,
                timestampEpochMs = nowEpochMs,
                sourcePackage = sourcePackage,
                rawActionText = rawActionText,
                mappedAction = proposedAction,
                outcome = AuthorityOutcome.HOLD,
                permitted = false,
                grantIdUsed = null,
                reason = "HOLD: No active scoped HUMAN_JOE grant for ${proposedAction.workflow}/${proposedAction.actionName} (${proposedAction.scope}). Assistant cannot self-approve."
            )
            governedEvents.add(0, held)
            return held
        }

        val kernelDecision = swiKernel.enforceExecution(
            grant = validGrant,
            requiredDeviceId = targetDeviceId,
            requiredComponentId = targetComponentId,
            requiredWorkflow = proposedAction.workflow,
            requiredAction = proposedAction.actionName,
            requiredScope = proposedAction.scope,
            evidenceVerified = evidenceVerified,
            sourceClaim = AuthoritySource.HUMAN_JOE,
            nowEpochMs = nowEpochMs
        )
        val resultEvent = AssistantGovernedEvent(
            eventId = eventId,
            timestampEpochMs = nowEpochMs,
            sourcePackage = sourcePackage,
            rawActionText = rawActionText,
            mappedAction = proposedAction,
            outcome = kernelDecision.outcome,
            permitted = kernelDecision.permitted,
            grantIdUsed = validGrant.grantId,
            reason = if (kernelDecision.permitted) {
                "PERMIT via bound HUMAN_JOE grant ${validGrant.grantId} (verified by SWI Kernel)."
            } else {
                kernelDecision.reason
            }
        )
        governedEvents.add(0, resultEvent)
        return resultEvent
    }

    fun buildAssistRoleRequestIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                return rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
            }
        }
        return Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
    }

    fun buildSafeAssistStructuredJson(
        deviceModel: String,
        diagnosticOutcome: String,
        activeGrantCount: Int,
        humanSummary: String
    ): String {
        val redacted = isRedactingSensitiveContent() || getGovernanceMode() == AssistantGovernanceMode.QUARANTINED_BLOCK_ALL
        return if (redacted) {
            """{"@context":"https://schema.org","@type":"SoftwareApplication","name":"SWI Universal","swiGovernance":"${getGovernanceMode().name}","contextRedacted":true,"diagnosticStatus":"$diagnosticOutcome"}"""
        } else {
            """{"@context":"https://schema.org","@type":"SoftwareApplication","name":"SWI Universal","swiGovernance":"${getGovernanceMode().name}","contextRedacted":false,"device":"$deviceModel","diagnosticStatus":"$diagnosticOutcome","activeLocalGrants":$activeGrantCount,"humanVerification":"$humanSummary"}"""
        }
    }
}
