package com.example.swi.core

enum class AuthoritySource {
    HUMAN_JOE,
    UI_STATE,
    NOTIFICATION_ACTION,
    QR_SCAN_ONLY,
    DEVICE_MODEL_ONLY,
    BOOT_BROADCAST,
    UNVERIFIED_REGISTRY,
    RAW_BOOLEAN,
    FIREFLY_DISCOVERY,
    SENTINEL_OBSERVATION,
    AI_RECOMMENDATION
}

data class AuthorityRequest(
    val humanIdentity: String,
    val assignedRole: String,
    val deviceId: String,
    val componentId: String,
    val workflow: String,
    val action: String,
    val scope: String,
    val nonce: String,
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val evidenceSet: List<String>,
    val source: AuthoritySource = AuthoritySource.HUMAN_JOE,
    val biometricPresenceConfirmed: Boolean = false
)

data class AuthorityGrant(
    val grantId: String,
    val humanIdentity: String,
    val assignedRole: String,
    val deviceId: String,
    val componentId: String,
    val workflow: String,
    val action: String,
    val scope: String,
    val nonce: String,
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val evidenceSet: List<String>,
    val result: AuthorityResult,
    val outcome: AuthorityOutcome,
    val reason: String,
    val revoked: Boolean = false
)

/**
 * JOE (Human Authority Evaluator).
 * Evaluates sensitive operations against exact human identity, role, workflow, action,
 * target device/component, scope, fresh evidence, expiry, nonce, and replay protection.
 *
 * Local human-authorized grants are strictly scoped, time-limited, and revocable.
 * Remote JOE authority connectivity is reported separately as NOT_CONNECTED when no
 * authenticated remote authority server is configured.
 */
class JoeAuthorityEngine {
    private val lock = Any()
    private val consumedNonces = mutableSetOf<String>()
    private val revokedGrantIds = mutableSetOf<String>()
    private val issuedGrants = linkedMapOf<String, AuthorityGrant>()

    var remoteAuthorityStatus: IntegrationStatus = IntegrationStatus.NOT_CONNECTED
        private set

    fun evaluate(
        request: AuthorityRequest,
        expectedDeviceId: String,
        expectedComponentId: String,
        expectedWorkflow: String,
        expectedAction: String,
        expectedScope: String,
        allowedRoles: Set<String> = setOf("OPERATOR", "ADMIN", "OWNER"),
        nowEpochMs: Long
    ): AuthorityGrant = synchronized(lock) {
        fun deny(
            result: AuthorityResult,
            outcome: AuthorityOutcome,
            reason: String
        ): AuthorityGrant {
            return AuthorityGrant(
                grantId = "joe-denied-${request.nonce.ifBlank { "none" }}",
                humanIdentity = request.humanIdentity,
                assignedRole = request.assignedRole,
                deviceId = request.deviceId,
                componentId = request.componentId,
                workflow = request.workflow,
                action = request.action,
                scope = request.scope,
                nonce = request.nonce,
                issuedAtEpochMs = request.issuedAtEpochMs,
                expiresAtEpochMs = request.expiresAtEpochMs,
                evidenceSet = request.evidenceSet,
                result = result,
                outcome = outcome,
                reason = reason
            )
        }

        if (request.source != AuthoritySource.HUMAN_JOE) {
            return deny(
                AuthorityResult.FAIL,
                AuthorityOutcome.REFUSE,
                "Authority source ${request.source} cannot grant human authority."
            )
        }
        if (request.humanIdentity.isBlank()) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Missing authenticated human identity.")
        }
        if (request.assignedRole !in allowedRoles) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Role '${request.assignedRole}' is not permitted.")
        }
        if (request.deviceId.isBlank() || request.deviceId != expectedDeviceId) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Device mismatch: expected $expectedDeviceId.")
        }
        if (request.componentId.isBlank() || request.componentId != expectedComponentId) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Component mismatch: expected $expectedComponentId.")
        }
        if (request.workflow.isBlank() || request.workflow != expectedWorkflow) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Workflow mismatch: expected $expectedWorkflow.")
        }
        if (request.action.isBlank() || request.action != expectedAction) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Action mismatch: expected $expectedAction.")
        }
        if (request.scope.isBlank() || request.scope != expectedScope) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Scope mismatch: expected $expectedScope.")
        }
        if (request.nonce.isBlank()) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Missing anti-replay nonce.")
        }
        if (request.nonce in consumedNonces) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Replayed nonce rejected.")
        }
        if (request.expiresAtEpochMs <= request.issuedAtEpochMs || nowEpochMs >= request.expiresAtEpochMs) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Authorization request expired.")
        }
        if (nowEpochMs < request.issuedAtEpochMs) {
            return deny(AuthorityResult.FAIL, AuthorityOutcome.REFUSE, "Authorization issuedAt is in the future.")
        }
        if (request.evidenceSet.isEmpty() || request.evidenceSet.any { it.isBlank() }) {
            return deny(AuthorityResult.UNKNOWN, AuthorityOutcome.HOLD, "Fresh verified evidence set is required.")
        }

        consumedNonces.add(request.nonce)
        val grantId = "joe-grant-${request.nonce}"
        val grant = AuthorityGrant(
            grantId = grantId,
            humanIdentity = request.humanIdentity,
            assignedRole = request.assignedRole,
            deviceId = request.deviceId,
            componentId = request.componentId,
            workflow = request.workflow,
            action = request.action,
            scope = request.scope,
            nonce = request.nonce,
            issuedAtEpochMs = request.issuedAtEpochMs,
            expiresAtEpochMs = request.expiresAtEpochMs,
            evidenceSet = request.evidenceSet,
            result = AuthorityResult.PASS,
            outcome = AuthorityOutcome.PERMIT,
            reason = if (request.biometricPresenceConfirmed) {
                "JOE policy satisfied with local device/biometric presence confirmation."
            } else {
                "JOE policy satisfied for bound human identity and scope."
            }
        )
        issuedGrants[grantId] = grant
        return grant
    }

    fun listGrants(): List<AuthorityGrant> = synchronized(lock) {
        issuedGrants.values.map { grant ->
            if (grant.grantId in revokedGrantIds) grant.copy(revoked = true) else grant
        }.reversed()
    }

    fun findValidGrantFor(
        deviceId: String,
        componentId: String,
        workflow: String,
        action: String,
        scope: String,
        nowEpochMs: Long
    ): AuthorityGrant? = synchronized(lock) {
        issuedGrants.values.lastOrNull { grant ->
            grant.grantId !in revokedGrantIds &&
                !grant.revoked &&
                grant.result == AuthorityResult.PASS &&
                grant.outcome == AuthorityOutcome.PERMIT &&
                nowEpochMs < grant.expiresAtEpochMs &&
                grant.deviceId == deviceId &&
                grant.componentId == componentId &&
                grant.workflow == workflow &&
                grant.action == action &&
                grant.scope == scope
        }
    }

    fun revokeGrant(grantId: String) = synchronized(lock) {
        revokedGrantIds.add(grantId)
        issuedGrants[grantId]?.let { existing ->
            issuedGrants[grantId] = existing.copy(revoked = true)
        }
    }

    fun revokeAllGrants() = synchronized(lock) {
        issuedGrants.keys.forEach { key ->
            revokedGrantIds.add(key)
            issuedGrants[key]?.let { existing ->
                issuedGrants[key] = existing.copy(revoked = true)
            }
        }
    }

    fun isRevoked(grantId: String): Boolean = synchronized(lock) {
        grantId in revokedGrantIds
    }
}
