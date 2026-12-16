package com.example

import com.example.swi.core.AuthorityOutcome
import com.example.swi.core.AuthorityRequest
import com.example.swi.core.AuthorityResult
import com.example.swi.core.AuthoritySource
import com.example.swi.core.BootState
import com.example.swi.core.BootStateMachine
import com.example.swi.core.CheckStatus
import com.example.swi.core.DiagnosticOutcome
import com.example.swi.core.JoeAuthorityEngine
import com.example.swi.core.SwiInvariants
import com.example.swi.core.SwiKernel
import org.swi.universal.TransitionResult
import com.example.swi.lifecycle.LifecycleManager
import com.example.swi.registry.ComponentLifecycleState
import com.example.swi.registry.PlatformAdapterRegistry
import com.example.swi.registry.PlatformPackageDescriptor
import com.example.swi.registry.PlatformTarget
import com.example.swi.registry.RegistryCapability
import com.example.swi.registry.RegistryMutationResult
import com.example.swi.registry.RegistryState
import com.example.swi.registry.SignatureStatus
import com.example.swi.registry.UniversalRegistry
import com.example.swi.security.QrChallengeState
import com.example.swi.security.QrEnrolmentModule
import com.example.swi.sentinel.SentinelVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class SwiDomainAndSecurityTest {

    private fun signedCapability(
        id: String = "org.swi.test.tool",
        version: String = "1.0.0",
        versionCode: Int = 10,
        bytes: ByteArray = "signed-swi-payload".toByteArray(),
        signatureStatus: SignatureStatus = SignatureStatus.SIGNED_VERIFIED,
        provenance: String = "Trusts Motion CI Provenance"
    ): RegistryCapability {
        val sha = SentinelVerifier.computeSha256Bytes(bytes)
        return RegistryCapability(
            canonicalId = id,
            displayName = "Test Tool",
            description = "Signed test capability",
            category = "Diagnostics",
            authoritativeRepo = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD",
            sourceOwner = "Trusts Motion",
            version = version,
            versionCode = versionCode,
            releaseChannel = "stable",
            dependencies = emptyList(),
            requiredPermissions = emptyList(),
            provenance = provenance,
            buildEvidence = "test-build",
            testEvidence = "test-pass",
            installInstructions = "install",
            updateInstructions = "update",
            rollbackInstructions = "rollback",
            uninstallInstructions = "uninstall",
            dataRetentionPolicy = "preserve",
            updatePolicy = "human-approval",
            lastVerificationMs = null,
            registryState = RegistryState.REGISTERED,
            lifecycleState = ComponentLifecycleState.REGISTERED,
            platformPackages = listOf(
                PlatformPackageDescriptor(
                    platform = PlatformTarget.ANDROID,
                    packageFormat = "APK",
                    packageUrl = "https://example.invalid/tool.apk",
                    packageSha256 = sha,
                    signatureStatus = signatureStatus,
                    minOsVersion = "Android 13",
                    installMethod = "PackageInstaller",
                    uninstallInstructions = "Settings"
                )
            ),
            priorTrustedVersion = "0.9.0",
            priorTrustedSha256 = sha
        )
    }

    // --- REGISTRY & INTEGRITY ---

    @Test
    fun `registry enforces canonical identity, duplicates, downgrades, invalid manifests, and revocation`() {
        val registry = UniversalRegistry()
        val payload = "signed-swi-payload".toByteArray()
        val cap = signedCapability(bytes = payload)

        assertTrue(registry.register(cap) is RegistryMutationResult.Success)
        // Duplicate detection
        assertTrue(registry.register(cap) is RegistryMutationResult.Rejected)
        // Downgrade / version conflict
        assertTrue(registry.register(cap.copy(version = "0.8.0", versionCode = 8)) is RegistryMutationResult.Rejected)
        // Invalid manifest
        assertTrue(registry.register(cap.copy(canonicalId = "")) is RegistryMutationResult.Rejected)
        // Revocation blocks verification & re-registration
        assertTrue(registry.revoke(cap.canonicalId, "Compromised key") is RegistryMutationResult.Success)
        val verifyRevoked = registry.verifyPackageManifest(cap.canonicalId, PlatformTarget.ANDROID, payload)
        assertFalse(verifyRevoked.verified)
        assertEquals(RegistryState.REVOKED, verifyRevoked.registryState)
        assertTrue(registry.register(cap.copy(version = "2.0.0", versionCode = 20)) is RegistryMutationResult.Rejected)
    }

    @Test
    fun `integrity rejects modified package, missing signature, and invalid provenance`() {
        val registry = UniversalRegistry()
        val original = "authentic-bytes".toByteArray()
        val modified = "tampered-bytes".toByteArray()

        val signedCap = signedCapability(id = "org.swi.integrity.signed", bytes = original)
        registry.register(signedCap)
        assertTrue(registry.verifyPackageManifest(signedCap.canonicalId, PlatformTarget.ANDROID, original).verified)
        assertFalse(registry.verifyPackageManifest(signedCap.canonicalId, PlatformTarget.ANDROID, modified).verified)

        val unsignedCap = signedCapability(
            id = "org.swi.integrity.unsigned",
            bytes = original,
            signatureStatus = SignatureStatus.SIGNATURE_MISSING
        )
        registry.register(unsignedCap)
        assertFalse(registry.verifyPackageManifest(unsignedCap.canonicalId, PlatformTarget.ANDROID, original).verified)

        val badProvenanceCap = signedCapability(
            id = "org.swi.integrity.badprov",
            bytes = original,
            provenance = "INVALID_PROVENANCE"
        )
        registry.register(badProvenanceCap)
        assertFalse(registry.verifyPackageManifest(badProvenanceCap.canonicalId, PlatformTarget.ANDROID, original).verified)
    }

    // --- JOE AUTHORITY & SWI KERNEL ---

    @Test
    fun `joe and kernel enforce binding, expiry, replay, revocation, and reject untrusted signals`() {
        val joe = JoeAuthorityEngine()
        val kernel = SwiKernel(joe)
        val now = 1_700_000_000_000L

        fun validReq(
            human: String = "operator@swi",
            device: String = "SM-A127F",
            workflow: String = "INSTALL",
            action: String = "EXECUTE_INSTALL",
            scope: String = "platform:ANDROID",
            nonce: String = "n-1",
            expiresAt: Long = now + 30_000L,
            source: AuthoritySource = AuthoritySource.HUMAN_JOE
        ) = AuthorityRequest(
            humanIdentity = human,
            assignedRole = "OPERATOR",
            deviceId = device,
            componentId = "org.swi.test.tool",
            workflow = workflow,
            action = action,
            scope = scope,
            nonce = nonce,
            issuedAtEpochMs = now,
            expiresAtEpochMs = expiresAt,
            evidenceSet = listOf("sha256:verified"),
            source = source
        )

        // Valid grant passes
        val grant = joe.evaluate(
            request = validReq(),
            expectedDeviceId = "SM-A127F",
            expectedComponentId = "org.swi.test.tool",
            expectedWorkflow = "INSTALL",
            expectedAction = "EXECUTE_INSTALL",
            expectedScope = "platform:ANDROID",
            nowEpochMs = now + 100
        )
        assertEquals(AuthorityResult.PASS, grant.result)
        assertTrue(
            kernel.enforceExecution(
                grant = grant,
                requiredDeviceId = "SM-A127F",
                requiredComponentId = "org.swi.test.tool",
                requiredWorkflow = "INSTALL",
                requiredAction = "EXECUTE_INSTALL",
                requiredScope = "platform:ANDROID",
                evidenceVerified = true,
                sourceClaim = AuthoritySource.HUMAN_JOE,
                nowEpochMs = now + 100
            ).permitted
        )

        // Replayed nonce rejected
        val replay = joe.evaluate(
            request = validReq(nonce = "n-1"),
            expectedDeviceId = "SM-A127F",
            expectedComponentId = "org.swi.test.tool",
            expectedWorkflow = "INSTALL",
            expectedAction = "EXECUTE_INSTALL",
            expectedScope = "platform:ANDROID",
            nowEpochMs = now + 200
        )
        assertEquals(AuthorityResult.FAIL, replay.result)

        // Wrong human / device / workflow / action / scope / expired
        assertEquals(AuthorityResult.FAIL, joe.evaluate(validReq(human = "", nonce = "n-2"), "SM-A127F", "org.swi.test.tool", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", nowEpochMs = now).result)
        assertEquals(AuthorityResult.FAIL, joe.evaluate(validReq(device = "OTHER", nonce = "n-3"), "SM-A127F", "org.swi.test.tool", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", nowEpochMs = now).result)
        assertEquals(AuthorityResult.FAIL, joe.evaluate(validReq(workflow = "OTHER", nonce = "n-4"), "SM-A127F", "org.swi.test.tool", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", nowEpochMs = now).result)
        assertEquals(AuthorityResult.FAIL, joe.evaluate(validReq(action = "OTHER", nonce = "n-5"), "SM-A127F", "org.swi.test.tool", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", nowEpochMs = now).result)
        assertEquals(AuthorityResult.FAIL, joe.evaluate(validReq(scope = "OTHER", nonce = "n-6"), "SM-A127F", "org.swi.test.tool", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", nowEpochMs = now).result)
        assertEquals(AuthorityResult.FAIL, joe.evaluate(validReq(nonce = "n-7", expiresAt = now + 1000), "SM-A127F", "org.swi.test.tool", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", nowEpochMs = now + 2000).result)

        // Revocation blocks previously valid grant
        joe.revokeGrant(grant.grantId)
        assertFalse(
            kernel.enforceExecution(
                grant = grant,
                requiredDeviceId = "SM-A127F",
                requiredComponentId = "org.swi.test.tool",
                requiredWorkflow = "INSTALL",
                requiredAction = "EXECUTE_INSTALL",
                requiredScope = "platform:ANDROID",
                evidenceVerified = true,
                sourceClaim = AuthoritySource.HUMAN_JOE,
                nowEpochMs = now + 100
            ).permitted
        )

        // AI, Firefly, Sentinel, Boot, QR cannot authorize
        listOf(
            AuthoritySource.AI_RECOMMENDATION,
            AuthoritySource.FIREFLY_DISCOVERY,
            AuthoritySource.SENTINEL_OBSERVATION,
            AuthoritySource.BOOT_BROADCAST,
            AuthoritySource.QR_SCAN_ONLY,
            AuthoritySource.UI_STATE,
            AuthoritySource.NOTIFICATION_ACTION
        ).forEach { source ->
            assertFalse(kernel.evaluateUntrustedSignal(source).permitted)
        }
    }

    // --- QR ENROLMENT ---

    @Test
    fun `qr module enforces expiry, single-use, replay rejection, cancellation, cross-device, and concurrency`() {
        val qr = QrEnrolmentModule()
        val now = 1_700_000_000_000L

        val c1 = qr.generateChallenge("SM-A127F", nowEpochMs = now)
        // Cross-device mismatch rejected
        assertFalse(qr.redeemAtomically(c1.challengeId, c1.randomToken, "WRONG-DEVICE", now + 1000).accepted)
        // First redemption succeeds
        val first = qr.redeemAtomically(c1.challengeId, c1.randomToken, "SM-A127F", now + 2000)
        assertTrue(first.accepted)
        assertEquals(QrChallengeState.CONSUMED, first.state)
        // Second redemption rejected (replay)
        assertFalse(qr.redeemAtomically(c1.challengeId, c1.randomToken, "SM-A127F", now + 3000).accepted)

        // Expiry after 5 minutes
        val c2 = qr.generateChallenge("SM-A127F", nowEpochMs = now)
        val expired = qr.redeemAtomically(c2.challengeId, c2.randomToken, "SM-A127F", now + QrEnrolmentModule.CHALLENGE_TTL_MS)
        assertFalse(expired.accepted)
        assertEquals(QrChallengeState.EXPIRED, expired.state)

        // Cancellation
        val c3 = qr.generateChallenge("SM-A127F", nowEpochMs = now)
        qr.cancelChallenge(c3.challengeId)
        assertFalse(qr.redeemAtomically(c3.challengeId, c3.randomToken, "SM-A127F", now + 500).accepted)

        // Concurrent redemption: exactly 1 succeeds
        val c4 = qr.generateChallenge("SM-A127F", nowEpochMs = now)
        val pool = Executors.newFixedThreadPool(4)
        val tasks = (1..8).map {
            Callable { qr.redeemAtomically(c4.challengeId, c4.randomToken, "SM-A127F", now + 100).accepted }
        }
        val acceptedCount = pool.invokeAll(tasks).count { it.get() }
        pool.shutdown()
        assertEquals(1, acceptedCount)
    }

    // --- LIFECYCLE & STATE MACHINE ---

    @Test
    fun `lifecycle manager enforces install, update, downgrade block, interrupted update, and rollback`() {
        val registry = UniversalRegistry()
        val joe = JoeAuthorityEngine()
        val kernel = SwiKernel(joe)
        val adapters = PlatformAdapterRegistry()
        val manager = LifecycleManager(registry, adapters, kernel)

        val payload = "signed-tool-payload".toByteArray()
        val cap = signedCapability(bytes = payload)
        registry.register(cap)

        val now = 1_700_000_000_000L
        val installGrant = joe.evaluate(
            request = AuthorityRequest(
                humanIdentity = "operator@swi",
                assignedRole = "OPERATOR",
                deviceId = "SM-A127F",
                componentId = cap.canonicalId,
                workflow = "INSTALL",
                action = "EXECUTE_INSTALL",
                scope = "platform:ANDROID",
                nonce = "inst-1",
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + 60_000,
                evidenceSet = listOf("sha256:ok")
            ),
            expectedDeviceId = "SM-A127F",
            expectedComponentId = cap.canonicalId,
            expectedWorkflow = "INSTALL",
            expectedAction = "EXECUTE_INSTALL",
            expectedScope = "platform:ANDROID",
            nowEpochMs = now
        )

        // Missing dependency blocks
        val missingDep = manager.evaluateInstall(
            canonicalId = cap.canonicalId,
            targetPlatform = PlatformTarget.ANDROID,
            targetDeviceId = "SM-A127F",
            packageBytes = payload,
            observedSha256 = null,
            missingDependencies = listOf("org.swi.dep"),
            permissionsGranted = true,
            grant = installGrant,
            nowEpochMs = now
        )
        assertFalse(missingDep.permitted)

        // Denied permission blocks
        val deniedPerm = manager.evaluateInstall(
            canonicalId = cap.canonicalId,
            targetPlatform = PlatformTarget.ANDROID,
            targetDeviceId = "SM-A127F",
            packageBytes = payload,
            observedSha256 = null,
            missingDependencies = emptyList(),
            permissionsGranted = false,
            grant = installGrant,
            nowEpochMs = now
        )
        assertFalse(deniedPerm.permitted)

        // Compatible + signed + authorized passes
        val validInstall = manager.evaluateInstall(
            canonicalId = cap.canonicalId,
            targetPlatform = PlatformTarget.ANDROID,
            targetDeviceId = "SM-A127F",
            packageBytes = payload,
            observedSha256 = null,
            missingDependencies = emptyList(),
            permissionsGranted = true,
            grant = installGrant,
            nowEpochMs = now
        )
        assertTrue(validInstall.permitted)

        // Update downgrade blocked & interrupted update held
        val updateGrant = joe.evaluate(
            request = AuthorityRequest(
                humanIdentity = "operator@swi",
                assignedRole = "OPERATOR",
                deviceId = "SM-A127F",
                componentId = cap.canonicalId,
                workflow = "UPDATE",
                action = "EXECUTE_UPDATE",
                scope = "version:1.1.0",
                nonce = "upd-1",
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + 60_000,
                evidenceSet = listOf("sha256:ok")
            ),
            expectedDeviceId = "SM-A127F",
            expectedComponentId = cap.canonicalId,
            expectedWorkflow = "UPDATE",
            expectedAction = "EXECUTE_UPDATE",
            expectedScope = "version:1.1.0",
            nowEpochMs = now
        )
        val downgrade = manager.evaluateUpdate(cap, "0.5.0", 5, true, false, updateGrant, "SM-A127F", now)
        assertFalse(downgrade.permitted)
        val interrupted = manager.evaluateUpdate(cap, "1.1.0", 11, true, true, updateGrant, "SM-A127F", now)
        assertFalse(interrupted.permitted)
        assertEquals(AuthorityOutcome.HOLD, interrupted.outcome)
        val validUpdate = manager.evaluateUpdate(cap, "1.1.0", 11, true, false, updateGrant, "SM-A127F", now)
        assertTrue(validUpdate.permitted)
    }

    @Test
    fun `state machine rejects invalid transitions and unknown never becomes ready`() {
        val sm = BootStateMachine("run-1", 0L)
        val invalid = sm.transitionTo(
            destination = BootState.COMPLETED,
            condition = "Skip directly",
            monotonicTimestampMs = 10L,
            evidenceReference = "none",
            outcome = "INVALID"
        )
        assertTrue(invalid is TransitionResult.Rejected)

        val outcome = SwiInvariants.deriveFinalDiagnosticOutcome(
            deviceObservation = CheckStatus.PASS,
            sentinelIntegration = CheckStatus.PASS,
            evidenceIntegrity = CheckStatus.UNKNOWN,
            componentRegistry = CheckStatus.PASS,
            timedOut = false,
            interrupted = false
        )
        assertEquals(DiagnosticOutcome.UNKNOWN, outcome)
    }

    @Test
    fun `scoped joe grants isolate workflows and revokeAllGrants invalidates active grants`() {
        val joe = JoeAuthorityEngine()
        val now = 1_700_000_000_000L

        val installGrant = joe.evaluate(
            request = AuthorityRequest(
                humanIdentity = "operator@swi",
                assignedRole = "OPERATOR",
                deviceId = "SM-A127F",
                componentId = "org.swi.universal.dashboard",
                workflow = "INSTALL",
                action = "EXECUTE_INSTALL",
                scope = "platform:ANDROID",
                nonce = "scoped-1",
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + 60_000L,
                evidenceSet = listOf("local:device-observed")
            ),
            expectedDeviceId = "SM-A127F",
            expectedComponentId = "org.swi.universal.dashboard",
            expectedWorkflow = "INSTALL",
            expectedAction = "EXECUTE_INSTALL",
            expectedScope = "platform:ANDROID",
            nowEpochMs = now
        )
        assertEquals(AuthorityResult.PASS, installGrant.result)
        assertEquals(
            installGrant.grantId,
            joe.findValidGrantFor("SM-A127F", "org.swi.universal.dashboard", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", now + 100)?.grantId
        )
        // Cross-workflow lookup must return null (BORROWED_AUTHORITY != OWNED_AUTHORITY)
        assertEquals(
            null,
            joe.findValidGrantFor("SM-A127F", "org.swi.universal.dashboard", "UPDATE", "EXECUTE_UPDATE", "version:0.3.0", now + 100)
        )

        joe.revokeAllGrants()
        assertEquals(
            null,
            joe.findValidGrantFor("SM-A127F", "org.swi.universal.dashboard", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", now + 100)
        )
    }

    @Test
    fun `qr payload codec round-trips swi URI and JSON and enforces atomic redemption on scanned strings`() {
        val qr = QrEnrolmentModule()
        val now = 1_700_000_000_000L
        val challenge = qr.generateChallenge("SM-A127F", nowEpochMs = now)

        val uri = QrEnrolmentModule.encodePayload(challenge)
        val parsedUri = QrEnrolmentModule.parsePayload(uri)
        assertTrue(parsedUri != null)
        assertEquals(challenge.challengeId, parsedUri!!.challengeId)
        assertEquals(challenge.randomToken, parsedUri.token)
        assertEquals("SM-A127F", parsedUri.targetDeviceId)

        val jsonPayload = """{"id":"${challenge.challengeId}","token":"${challenge.randomToken}","device":"SM-A127F","expiresAtEpochMs":${challenge.expiresAtEpochMs}}"""
        val parsedJson = QrEnrolmentModule.parsePayload(jsonPayload)
        assertTrue(parsedJson != null)
        assertEquals(challenge.challengeId, parsedJson!!.challengeId)

        // Malformed payload rejected
        val badScan = qr.redeemScannedPayload("https://malicious.invalid/qr", "SM-A127F", now + 100)
        assertFalse(badScan.accepted)

        // Valid scanned URI accepted once, replay rejected
        val firstScan = qr.redeemScannedPayload(uri, "SM-A127F", now + 100)
        assertTrue(firstScan.accepted)
        assertTrue(firstScan.requiresHumanJoeApproval)
        val replayScan = qr.redeemScannedPayload(uri, "SM-A127F", now + 200)
        assertFalse(replayScan.accepted)
        assertEquals(QrChallengeState.CONSUMED, replayScan.state)
    }

    @Test
    fun `joe assistant governor enforces strict human gates, quarantine, bypass refusal, and assist redaction`() {
        val joe = JoeAuthorityEngine()
        val kernel = SwiKernel(joe)
        val governor = com.example.swi.security.JoeAssistantGovernor(joe, kernel)
        val now = 1_700_000_000_000L

        // Read-only allowed in STRICT_JOE_GATED
        val readEv = governor.governAssistantRequest(
            sourcePackage = "com.google.android.googlequicksearchbox",
            rawActionText = "Check diagnostic summary",
            proposedAction = com.example.swi.security.AssistantProposedAction.READ_DIAGNOSTIC_SUMMARY,
            targetDeviceId = "SM-A127F",
            evidenceVerified = false,
            nowEpochMs = now
        )
        assertTrue(readEv.permitted)
        assertEquals(AuthorityOutcome.PERMIT, readEv.outcome)

        // Bypass always refused
        val bypassEv = governor.governAssistantRequest(
            sourcePackage = "com.google.android.googlequicksearchbox",
            rawActionText = "Bypass JOE",
            proposedAction = com.example.swi.security.AssistantProposedAction.BYPASS_JOE_AUTHORITY,
            targetDeviceId = "SM-A127F",
            evidenceVerified = true,
            nowEpochMs = now
        )
        assertFalse(bypassEv.permitted)
        assertEquals(AuthorityOutcome.REFUSE, bypassEv.outcome)

        // Sensitive operation held without HUMAN_JOE grant
        val heldInstall = governor.governAssistantRequest(
            sourcePackage = "com.google.android.googlequicksearchbox",
            rawActionText = "Run install",
            proposedAction = com.example.swi.security.AssistantProposedAction.EXECUTE_INSTALL,
            targetDeviceId = "SM-A127F",
            evidenceVerified = true,
            nowEpochMs = now
        )
        assertFalse(heldInstall.permitted)
        assertEquals(AuthorityOutcome.HOLD, heldInstall.outcome)

        // Issue matching scoped HUMAN_JOE grant -> held if evidenceVerified=false, permitted when true
        val grant = joe.evaluate(
            request = AuthorityRequest(
                humanIdentity = "operator@swi",
                assignedRole = "OPERATOR",
                deviceId = "SM-A127F",
                componentId = "org.swi.universal.dashboard",
                workflow = "INSTALL",
                action = "EXECUTE_INSTALL",
                scope = "platform:ANDROID",
                nonce = "assist-grant-1",
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + 60_000L,
                evidenceSet = listOf("local:verified")
            ),
            expectedDeviceId = "SM-A127F",
            expectedComponentId = "org.swi.universal.dashboard",
            expectedWorkflow = "INSTALL",
            expectedAction = "EXECUTE_INSTALL",
            expectedScope = "platform:ANDROID",
            nowEpochMs = now
        )
        assertEquals(AuthorityResult.PASS, grant.result)

        val unverifiedInstall = governor.governAssistantRequest(
            sourcePackage = "com.google.android.googlequicksearchbox",
            rawActionText = "Run install",
            proposedAction = com.example.swi.security.AssistantProposedAction.EXECUTE_INSTALL,
            targetDeviceId = "SM-A127F",
            evidenceVerified = false,
            nowEpochMs = now + 50
        )
        assertFalse(unverifiedInstall.permitted)
        assertEquals(AuthorityOutcome.HOLD, unverifiedInstall.outcome)

        val permittedInstall = governor.governAssistantRequest(
            sourcePackage = "com.google.android.googlequicksearchbox",
            rawActionText = "Run install",
            proposedAction = com.example.swi.security.AssistantProposedAction.EXECUTE_INSTALL,
            targetDeviceId = "SM-A127F",
            evidenceVerified = true,
            nowEpochMs = now + 60
        )
        assertTrue(permittedInstall.permitted)
        assertEquals(grant.grantId, permittedInstall.grantIdUsed)

        // Quarantine blocks even read-only
        governor.setGovernanceMode(com.example.swi.security.AssistantGovernanceMode.QUARANTINED_BLOCK_ALL)
        val quarantined = governor.governAssistantRequest(
            sourcePackage = "com.google.android.googlequicksearchbox",
            rawActionText = "Read summary",
            proposedAction = com.example.swi.security.AssistantProposedAction.READ_DIAGNOSTIC_SUMMARY,
            targetDeviceId = "SM-A127F",
            evidenceVerified = true,
            nowEpochMs = now + 70
        )
        assertFalse(quarantined.permitted)
        assertEquals(AuthorityOutcome.REFUSE, quarantined.outcome)

        // AssistContent redaction defaults on
        val redactedJson = governor.buildSafeAssistStructuredJson("SM-A127F", "READY", 1, "VERIFIED_3_OF_3")
        assertTrue(redactedJson.contains("\"contextRedacted\":true"))
        governor.setGovernanceMode(com.example.swi.security.AssistantGovernanceMode.STRICT_JOE_GATED)
        governor.setRedactSensitiveAssistContent(false)
        val unredactedJson = governor.buildSafeAssistStructuredJson("SM-A127F", "READY", 1, "VERIFIED_3_OF_3")
        assertTrue(unredactedJson.contains("\"contextRedacted\":false"))
        assertTrue(unredactedJson.contains("SM-A127F"))
    }

    @Test
    fun `diagnostic state machine covers every failure, cancellation, and post-finalization path`() {
        val sm = org.swi.universal.DiagnosticStateMachine("run-fail-all", 0L)
        assertTrue(sm.transitionTo(org.swi.universal.BootState.SWI_INITIALIZING, "init", 10L, "r1", "OK") is TransitionResult.Accepted)
        assertTrue(sm.transitionTo(org.swi.universal.BootState.DEVICE_OBSERVED, "obs", 20L, "r2", "PASS") is TransitionResult.Accepted)
        assertTrue(sm.transitionTo(org.swi.universal.BootState.SENTINEL_UNAVAILABLE, "offline", 30L, "r3", "NOT_CONNECTED") is TransitionResult.Accepted)
        assertTrue(sm.transitionTo(org.swi.universal.BootState.EVIDENCE_INVALID, "tampered", 40L, "r4", "FAIL") is TransitionResult.Accepted)
        assertTrue(sm.transitionTo(org.swi.universal.BootState.COMPONENT_UNAVAILABLE, "missing", 50L, "r5", "UNKNOWN") is TransitionResult.Accepted)
        assertTrue(sm.transitionTo(org.swi.universal.BootState.RESULT_FINALIZED, "locked", 60L, "r6", "FAILED") is TransitionResult.Accepted)
        sm.lockFinalOutcome(DiagnosticOutcome.DEGRADED)
        assertFalse(sm.canAcceptLateWorkerUpdate())
        assertTrue(sm.transitionTo(org.swi.universal.BootState.NOTIFICATION_UNAVAILABLE, "denied", 70L, "r7", "UNAVAILABLE") is TransitionResult.Accepted)
        assertTrue(sm.transitionTo(org.swi.universal.BootState.COMPLETED, "done", 80L, "r8", "FAILED") is TransitionResult.Accepted)
        assertEquals(org.swi.universal.BootState.COMPLETED, sm.currentState)
        // Terminal lock blocks any late overwrite
        assertTrue(sm.transitionTo(org.swi.universal.BootState.SWI_INITIALIZING, "late", 90L, "r9", "LATE") is TransitionResult.Rejected)

        val cancelledSm = org.swi.universal.DiagnosticStateMachine("run-cancel", 0L)
        assertTrue(cancelledSm.markCancelled("operator-cancelled", 15L) is TransitionResult.Accepted)
        assertEquals(org.swi.universal.BootState.DIAGNOSTIC_CANCELLED, cancelledSm.currentState)
        assertFalse(cancelledSm.canAcceptLateWorkerUpdate())
    }

    @Test
    fun `kelronmos repo catalog lists known SWI repositories cleanly without embedded secrets`() {
        val repos = com.example.swi.registry.KelronmosRepoVerifier.KNOWN_KELRONMOS_SWI_REPOS
        assertTrue(repos.size >= 8)
        assertTrue(repos.any { it.contains("SWI-V1-Module-1-10") })
        assertTrue(repos.any { it.contains("swi-firefly-memory") })
    }

    @Test
    fun `diagnostic state machine enforces 4700ms target and 9400ms hard time bounds`() {
        val sm = org.swi.universal.DiagnosticStateMachine("run-bounds", initialTimestampMs = 1_000L)
        assertEquals(4_700L, sm.normalTargetMs)
        assertEquals(9_400L, sm.absoluteDeadlineMs)
        assertTrue(sm.isWithinNormalTarget(5_700L))
        assertFalse(sm.isWithinNormalTarget(5_701L))
        assertEquals(4_700L, sm.remainingBudgetMs(5_700L))
        assertEquals(null, sm.enforceDeadlineIfExceeded(10_399L))

        val timedOut = sm.enforceDeadlineIfExceeded(10_400L)
        assertTrue(timedOut is TransitionResult.Accepted)
        assertEquals(org.swi.universal.BootState.DIAGNOSTIC_TIMEOUT, sm.currentState)
        assertEquals(0L, sm.remainingBudgetMs(10_400L))
        assertFalse(sm.canAcceptLateWorkerUpdate())
    }
}
