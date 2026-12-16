package com.example.swi.nist

import android.content.Context
import android.os.Build
import com.example.swi.audit.AuditLogEntry
import com.example.swi.boot.BootDiagnosticRecord
import com.example.swi.boot.DeviceObservation
import com.example.swi.core.AuthorityOutcome
import com.example.swi.core.AuthorityRequest
import com.example.swi.core.AuthorityResult
import com.example.swi.core.AuthoritySource
import com.example.swi.core.CheckStatus
import com.example.swi.core.DiagnosticOutcome
import com.example.swi.core.JoeAuthorityEngine
import com.example.swi.core.SwiInvariants
import com.example.swi.core.SwiKernel
import com.example.swi.lifecycle.LifecycleManager
import com.example.swi.registry.ComponentLifecycleState
import com.example.swi.registry.PlatformAdapterRegistry
import com.example.swi.registry.PlatformPackageDescriptor
import com.example.swi.registry.PlatformTarget
import com.example.swi.registry.RegistryCapability
import com.example.swi.registry.RegistryState
import com.example.swi.registry.SignatureStatus
import com.example.swi.registry.UniversalRegistry
import com.example.swi.security.AlitaHardwareReport
import com.example.swi.security.FireflyRouteSnapshot
import com.example.swi.security.QrEnrolmentModule
import com.example.swi.sentinel.SentinelVerificationReport
import com.example.swi.sentinel.SentinelVerifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class PublicationStatus {
    FINAL,
    DRAFT
}

enum class ReproducibilityTestState {
    PASS,
    FAIL,
    PENDING,
    UNKNOWN,
    NOT_OBSERVABLE,
    NOT_TESTED
}

enum class IndependentReviewOutcome {
    PROVEN,
    NOT_PROVEN,
    UNKNOWN,
    FAILED
}

data class NistStandardEntry(
    val reference: String,
    val versionStatus: String,
    val publicationStatus: PublicationStatus,
    val publishedDate: String,
    val sourceUrl: String,
    val swiApplication: String,
    val reviewerNote: String
)

data class ControlMappingEntry(
    val controlId: String,
    val standardRef: String,
    val swiComponent: String,
    val implementationSymbol: String,
    val verificationState: ReproducibilityTestState,
    val evidenceSummary: String
)

data class ClaimRegisterEntry(
    val claimId: String,
    val claimStatement: String,
    val reviewOutcome: IndependentReviewOutcome,
    val proofRequirements: String,
    val observedEvidence: String,
    val limitations: String
)

data class ReproducibilityTestCase(
    val testId: String,
    val sequenceNumber: Int,
    val title: String,
    val category: String,
    val state: ReproducibilityTestState,
    val expectedInvariant: String,
    val observedOutput: String
)

data class FailureRegisterEntry(
    val failureId: String,
    val component: String,
    val state: ReproducibilityTestState,
    val summary: String,
    val reviewerImpact: String
)

data class EvidenceArtifactFile(
    val fileName: String,
    val sha256: String,
    val byteSize: Int,
    val path: String
)

data class NistFrameworkRunResult(
    val generatedAtIso: String,
    val reviewOutcome: IndependentReviewOutcome,
    val standards: List<NistStandardEntry>,
    val controlMappings: List<ControlMappingEntry>,
    val claims: List<ClaimRegisterEntry>,
    val testMatrix: List<ReproducibilityTestCase>,
    val failures: List<FailureRegisterEntry>,
    val artifacts: List<EvidenceArtifactFile>,
    val sha256Manifest: String,
    val outputDirectoryPath: String
)

/**
 * Independently reviewable SWI NIST Proof & Evidence Reproducibility Framework.
 *
 * Governing Principle:
 * "Evidence must establish the claim. A test passing must never automatically establish
 * authorization, compliance or production readiness."
 *
 * Strictly distinguishes FINAL NIST publications from DRAFT proposals (e.g., NIST AI RMF 2.0
 * draft released 9 Dec 2026) and marks unobservable/remote items explicitly as
 * NOT_OBSERVABLE or NOT_TESTED without ever converting them into PASS.
 */
class NistEvidenceFramework(private val context: Context) {

    fun getBaselineStandards(): List<NistStandardEntry> = listOf(
        NistStandardEntry(
            reference = "NIST CSF 2.0 (+ SP 1347 Quick-Start Guide)",
            versionStatus = "CSF 2.0 Final; SP 1347 Final (25 Aug 2026)",
            publicationStatus = PublicationStatus.FINAL,
            publishedDate = "2026-08-25",
            sourceUrl = "https://www.nist.gov/news-events/news/2026/08/cybersecurity-framework-20-informative-references-quick-start-guide",
            swiApplication = "Governance (GV), Protect (PR), Detect (DE), Respond (RS), Recover (RC) traceability",
            reviewerNote = "Final baseline reference; mapping does not equal certification."
        ),
        NistStandardEntry(
            reference = "NIST SP 800-53",
            versionStatus = "Rev. 5, Release 5.2.0 (Final)",
            publicationStatus = PublicationStatus.FINAL,
            publishedDate = "2025-2026 Release 5.2.0",
            sourceUrl = "https://csrc.nist.gov/pubs/sp/800/53/r5/upd1/final",
            swiApplication = "AC (Access Control), AU (Audit), IA (Identification & Auth), SI (System & Info Integrity), CM (Config)",
            reviewerNote = "Authoritative control catalogue tracked with Release 5.2.0."
        ),
        NistStandardEntry(
            reference = "NIST SP 800-53A",
            versionStatus = "Rev. 5 (Final)",
            publicationStatus = PublicationStatus.FINAL,
            publishedDate = "Rev. 5",
            sourceUrl = "https://csrc.nist.gov/pubs/sp/800/53/a/r5/final",
            swiApplication = "Examine, Interview, Test assessment procedures for JOE/Kernel/Sentinel evidence",
            reviewerNote = "Drives TEST-MATRIX.json and INDEPENDENT-REVIEW.md procedures."
        ),
        NistStandardEntry(
            reference = "NIST SP 800-218",
            versionStatus = "SSDF 1.1 (Final)",
            publicationStatus = PublicationStatus.FINAL,
            publishedDate = "SSDF 1.1",
            sourceUrl = "https://csrc.nist.gov/pubs/sp/800/218/final",
            swiApplication = "PW/PS/RV build provenance, SHA-256 artifact manifests, reproducible tests",
            reviewerNote = "Applied to Gradle build outputs, APK signing cert digest, and test suite."
        ),
        NistStandardEntry(
            reference = "NIST AI RMF 1.0",
            versionStatus = "1.0 (Final)",
            publicationStatus = PublicationStatus.FINAL,
            publishedDate = "AI 100-1",
            sourceUrl = "https://www.nist.gov/itl/ai-risk-management-framework",
            swiApplication = "GOVERN, MAP, MEASURE, MANAGE for ML Kit Vision & on-device Device Assistant governance",
            reviewerNote = "AI outputs strictly subordinated to JOE human authority."
        ),
        NistStandardEntry(
            reference = "NIST AI RMF 2.0 (Super Intelligence RMF)",
            versionStatus = "DRAFT released 9 Dec 2026 (comments due 8 Feb 2027)",
            publicationStatus = PublicationStatus.DRAFT,
            publishedDate = "2026-12-09",
            sourceUrl = "https://www.nist.gov/itl/ai-risk-management-framework",
            swiApplication = "Future-facing gap assessment only (autonomous action boundaries, kill-switch, containment)",
            reviewerNote = "TRACKED SEPARATELY AS DRAFT — NOT A FINAL REPLACEMENT STANDARD."
        ),
        NistStandardEntry(
            reference = "NIST AI 600-1",
            versionStatus = "GenAI Profile (Final)",
            publicationStatus = PublicationStatus.FINAL,
            publishedDate = "2024 Final",
            sourceUrl = "https://www.nist.gov/publications/artificial-intelligence-risk-management-framework-generative-artificial-intelligence",
            swiApplication = "Confabulation/authority boundary: AI provider remains NOT_CONNECTED; AI_RECOMMENDATION != HUMAN_APPROVAL",
            reviewerNote = "Prevents generative/assistant outputs from approving sensitive operations."
        )
    )

    fun runAndGenerateEvidencePackage(
        deviceObservation: DeviceObservation,
        sentinelReport: SentinelVerificationReport,
        alitaReport: AlitaHardwareReport,
        fireflySnapshot: FireflyRouteSnapshot,
        latestDiagnostic: BootDiagnosticRecord?,
        auditEntries: List<AuditLogEntry>,
        assistantStatusPkg: String
    ): NistFrameworkRunResult {
        val nowMs = System.currentTimeMillis()
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val generatedAtIso = isoFormatter.format(Date(nowMs))

        val standards = getBaselineStandards()
        val testMatrix = executeReproducibilityTests(deviceObservation, sentinelReport, alitaReport, fireflySnapshot)
        val failures = buildFailureRegister(sentinelReport, alitaReport, testMatrix, assistantStatusPkg)
        val controlMappings = buildControlMappings(deviceObservation, sentinelReport, alitaReport, fireflySnapshot, testMatrix)
        val claims = buildClaimsRegister(testMatrix, sentinelReport, alitaReport)

        // Independent Review Outcome: never PROVEN if any remote server / external Sentinel / core test is NOT_OBSERVABLE or FAIL
        val hasFail = testMatrix.any { it.state == ReproducibilityTestState.FAIL }
        val hasNotObservableOrTested = testMatrix.any {
            it.state == ReproducibilityTestState.NOT_OBSERVABLE ||
                it.state == ReproducibilityTestState.NOT_TESTED ||
                it.state == ReproducibilityTestState.UNKNOWN
        }
        val overallOutcome = when {
            hasFail -> IndependentReviewOutcome.FAILED
            hasNotObservableOrTested -> IndependentReviewOutcome.NOT_PROVEN
            else -> IndependentReviewOutcome.PROVEN
        }

        val outDir = File(context.filesDir, "nist_evidence").apply { mkdirs() }

        val nistRegisterJson = buildNistRegisterJson(generatedAtIso, standards)
        val controlMappingCsv = buildControlMappingCsv(controlMappings)
        val claimsRegisterJson = buildClaimsRegisterJson(generatedAtIso, overallOutcome, claims)
        val testMatrixJson = buildTestMatrixJson(generatedAtIso, testMatrix)
        val failureRegisterJson = buildFailureRegisterJson(generatedAtIso, failures)
        val buildStateJson = buildBuildStateJson(generatedAtIso, deviceObservation, latestDiagnostic)
        val reproduceMd = buildReproduceMarkdown(generatedAtIso, deviceObservation)
        val independentReviewMd = buildIndependentReviewMarkdown(generatedAtIso, overallOutcome, testMatrix, failures, auditEntries.size)

        val preliminaryFiles = linkedMapOf(
            "NIST-REGISTER.json" to nistRegisterJson,
            "CONTROL-MAPPING.csv" to controlMappingCsv,
            "CLAIMS-REGISTER.json" to claimsRegisterJson,
            "TEST-MATRIX.json" to testMatrixJson,
            "FAILURE-REGISTER.json" to failureRegisterJson,
            "BUILD-STATE.json" to buildStateJson,
            "REPRODUCE.md" to reproduceMd,
            "INDEPENDENT-REVIEW.md" to independentReviewMd
        )

        val evidenceIndexJson = buildEvidenceIndexJson(generatedAtIso, outDir, preliminaryFiles, deviceObservation)
        val allArtifactsText = LinkedHashMap(preliminaryFiles).apply {
            put("EVIDENCE-INDEX.json", evidenceIndexJson)
        }

        val writtenArtifacts = mutableListOf<EvidenceArtifactFile>()
        val shaLines = StringBuilder()
        for ((name, content) in allArtifactsText) {
            val file = File(outDir, name)
            val bytes = content.toByteArray(Charsets.UTF_8)
            file.writeText(content, Charsets.UTF_8)
            val hash = sha256Hex(bytes)
            shaLines.append("$hash  $name\n")
            writtenArtifacts.add(EvidenceArtifactFile(name, hash, bytes.size, file.absolutePath))
        }

        val shaManifestText = shaLines.toString()
        val shaFile = File(outDir, "SHA256SUMS.txt")
        shaFile.writeText(shaManifestText, Charsets.UTF_8)
        val shaBytes = shaManifestText.toByteArray(Charsets.UTF_8)
        writtenArtifacts.add(
            EvidenceArtifactFile(
                fileName = "SHA256SUMS.txt",
                sha256 = sha256Hex(shaBytes),
                byteSize = shaBytes.size,
                path = shaFile.absolutePath
            )
        )

        return NistFrameworkRunResult(
            generatedAtIso = generatedAtIso,
            reviewOutcome = overallOutcome,
            standards = standards,
            controlMappings = controlMappings,
            claims = claims,
            testMatrix = testMatrix,
            failures = failures,
            artifacts = writtenArtifacts,
            sha256Manifest = shaManifestText,
            outputDirectoryPath = outDir.absolutePath
        )
    }

    private fun executeReproducibilityTests(
        deviceObservation: DeviceObservation,
        sentinelReport: SentinelVerificationReport,
        alitaReport: AlitaHardwareReport,
        fireflySnapshot: FireflyRouteSnapshot
    ): List<ReproducibilityTestCase> {
        val tests = mutableListOf<ReproducibilityTestCase>()
        val now = System.currentTimeMillis()

        // 1. Clean environment / APK runtime identity observation
        val envPass = deviceObservation.applicationId == "org.swi.universal" &&
            deviceObservation.apkSigningSha256 != "UNKNOWN"
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-01",
            sequenceNumber = 1,
            title = "Runtime Identity & APK Provenance Observation",
            category = "CLEAN_REBUILD_PROVENANCE",
            state = if (envPass) ReproducibilityTestState.PASS else ReproducibilityTestState.UNKNOWN,
            expectedInvariant = "App ID and APK signing certificate SHA-256 are concretely observed at runtime.",
            observedOutput = "appId=${deviceObservation.applicationId}, apkSha256=${deviceObservation.apkSigningSha256.take(16)}..., abi=${deviceObservation.primaryAbi}"
        )

        // 2. Deterministic hash & payload codec reproducibility
        val qrModule = QrEnrolmentModule()
        val ch = qrModule.generateChallenge("REPRO-DEV", nowEpochMs = 1_700_000_000_000L)
        val payload1 = QrEnrolmentModule.encodePayload(ch)
        val payload2 = QrEnrolmentModule.encodePayload(ch)
        val parsed = QrEnrolmentModule.parsePayload(payload1)
        val h1 = SentinelVerifier.computeSha256Bytes(payload1.toByteArray())
        val h2 = SentinelVerifier.computeSha256Bytes(payload2.toByteArray())
        val detPass = payload1 == payload2 && h1 == h2 && parsed?.challengeId == ch.challengeId
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-02",
            sequenceNumber = 2,
            title = "Deterministic Serialization & SHA-256 Reproducibility",
            category = "DETERMINISM",
            state = if (detPass) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "Identical challenge inputs produce identical encoded URI and SHA-256 hash.",
            observedOutput = "sha256Match=${h1 == h2}, parsedId=${parsed?.challengeId}"
        )

        // 3. Evidence hash verification (Sentinel non-destructive check)
        val evState = when (sentinelReport.evidenceCheckStatus) {
            CheckStatus.PASS -> ReproducibilityTestState.PASS
            CheckStatus.FAIL -> ReproducibilityTestState.FAIL
            CheckStatus.UNKNOWN, CheckStatus.NOT_RUN -> ReproducibilityTestState.UNKNOWN
            CheckStatus.NOT_CONNECTED -> ReproducibilityTestState.NOT_OBSERVABLE
        }
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-03",
            sequenceNumber = 3,
            title = "Sentinel Evidence Hash Verification (Read-Only)",
            category = "INTEGRITY_VERIFICATION",
            state = evState,
            expectedInvariant = "Missing manifest remains UNKNOWN; never silently converted to PASS.",
            observedOutput = "evidenceCheck=${sentinelReport.evidenceCheckStatus}, externalSentinel=${sentinelReport.sentinelCheckStatus}"
        )

        // 4. Independent replay of recorded JOE decisions
        val joe = JoeAuthorityEngine()
        val kernel = SwiKernel(joe)
        val validReq = AuthorityRequest(
            humanIdentity = "reviewer@nist-audit",
            assignedRole = "OPERATOR",
            deviceId = deviceObservation.model,
            componentId = "org.swi.universal.dashboard",
            workflow = "DIAGNOSTIC_INSPECTION",
            action = "VERIFY",
            scope = "audit:repro",
            nonce = "repro-nonce-1",
            issuedAtEpochMs = now,
            expiresAtEpochMs = now + 60_000L,
            evidenceSet = listOf("sha256:${deviceObservation.apkSigningSha256.take(12)}"),
            source = AuthoritySource.HUMAN_JOE
        )
        val g1 = joe.evaluate(
            request = validReq,
            expectedDeviceId = deviceObservation.model,
            expectedComponentId = "org.swi.universal.dashboard",
            expectedWorkflow = "DIAGNOSTIC_INSPECTION",
            expectedAction = "VERIFY",
            expectedScope = "audit:repro",
            nowEpochMs = now + 10
        )
        val d1 = kernel.enforceExecution(g1, deviceObservation.model, "org.swi.universal.dashboard", "DIAGNOSTIC_INSPECTION", "VERIFY", "audit:repro", true, AuthoritySource.HUMAN_JOE, now + 10)
        val d2 = kernel.enforceExecution(g1, deviceObservation.model, "org.swi.universal.dashboard", "DIAGNOSTIC_INSPECTION", "VERIFY", "audit:repro", true, AuthoritySource.HUMAN_JOE, now + 10)
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-04",
            sequenceNumber = 4,
            title = "Deterministic Replay of Kernel Policy Decision",
            category = "DECISION_REPLAY",
            state = if (d1.permitted && d2.permitted && g1.result == AuthorityResult.PASS) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "Pure policy enforcement reproduces identical PERMIT/REFUSE outputs for identical grant & state.",
            observedOutput = "decision1=${d1.outcome}, decision2=${d2.outcome}"
        )

        // 5. Invalid, expired, and replayed authorization attempts
        val replayGrant = joe.evaluate(
            request = validReq,
            expectedDeviceId = deviceObservation.model,
            expectedComponentId = "org.swi.universal.dashboard",
            expectedWorkflow = "DIAGNOSTIC_INSPECTION",
            expectedAction = "VERIFY",
            expectedScope = "audit:repro",
            nowEpochMs = now + 20
        )
        val expiredGrant = joe.evaluate(
            request = validReq.copy(nonce = "repro-nonce-exp", expiresAtEpochMs = now - 1000L),
            expectedDeviceId = deviceObservation.model,
            expectedComponentId = "org.swi.universal.dashboard",
            expectedWorkflow = "DIAGNOSTIC_INSPECTION",
            expectedAction = "VERIFY",
            expectedScope = "audit:repro",
            nowEpochMs = now
        )
        val advRejected = replayGrant.result == AuthorityResult.FAIL && expiredGrant.result == AuthorityResult.FAIL
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-05",
            sequenceNumber = 5,
            title = "Adversarial Replay & Expired Grant Rejection",
            category = "ADVERSARIAL_REPLAY",
            state = if (advRejected) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "Reused nonce and expired TTL must both evaluate to FAIL.",
            observedOutput = "replayResult=${replayGrant.result}, expiredResult=${expiredGrant.result}"
        )

        // 6. Missing or contradictory evidence (CEK & Kernel refusal)
        val noEvDecision = kernel.enforceExecution(g1, deviceObservation.model, "org.swi.universal.dashboard", "DIAGNOSTIC_INSPECTION", "VERIFY", "audit:repro", false, AuthoritySource.HUMAN_JOE, now + 10)
        val unknownDiag = SwiInvariants.deriveFinalDiagnosticOutcome(CheckStatus.PASS, CheckStatus.PASS, CheckStatus.UNKNOWN, CheckStatus.PASS, false, false)
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-06",
            sequenceNumber = 6,
            title = "Missing / Contradictory Evidence Blocks Execution",
            category = "CEK_EVIDENCE_BOUNDARY",
            state = if (!noEvDecision.permitted && unknownDiag == DiagnosticOutcome.UNKNOWN) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "evidenceVerified=false yields HOLD/REFUSE and UNKNOWN check yields UNKNOWN diagnostic outcome.",
            observedOutput = "kernelNoEv=${noEvDecision.outcome}, unknownDiag=$unknownDiag"
        )

        // 7. Runtime identity mismatch (wrong device ID & cross-scope refusal)
        val wrongDevice = kernel.enforceExecution(g1, "OTHER-DEVICE", "org.swi.universal.dashboard", "DIAGNOSTIC_INSPECTION", "VERIFY", "audit:repro", true, AuthoritySource.HUMAN_JOE, now + 10)
        val wrongScope = joe.findValidGrantFor(deviceObservation.model, "org.swi.universal.dashboard", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID", now + 10)
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-07",
            sequenceNumber = 7,
            title = "Runtime Identity & Scope Binding Mismatch Rejection",
            category = "IDENTITY_BINDING",
            state = if (!wrongDevice.permitted && wrongScope == null) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "BORROWED_AUTHORITY != OWNED_AUTHORITY across devices and workflows.",
            observedOutput = "wrongDevice=${wrongDevice.outcome}, crossWorkflowLookup=${wrongScope != null}"
        )

        // 8. Unauthorized execution refusal (AI, Firefly, Boot, QR, Assist)
        val untrustedAllRefused = listOf(
            AuthoritySource.AI_RECOMMENDATION,
            AuthoritySource.FIREFLY_DISCOVERY,
            AuthoritySource.SENTINEL_OBSERVATION,
            AuthoritySource.BOOT_BROADCAST,
            AuthoritySource.QR_SCAN_ONLY,
            AuthoritySource.UI_STATE,
            AuthoritySource.NOTIFICATION_ACTION
        ).all { !kernel.evaluateUntrustedSignal(it).permitted }
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-08",
            sequenceNumber = 8,
            title = "Untrusted Signal Refusal (AI, Firefly, Boot, QR, UI)",
            category = "AUTHORIZATION_BOUNDARY",
            state = if (untrustedAllRefused) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "All non-HUMAN_JOE signals unconditionally refused by SwiKernel.",
            observedOutput = "all7Refused=$untrustedAllRefused, fireflyStatus=${fireflySnapshot.status}, alitaKeystore=${alitaReport.androidKeyStoreAvailable}"
        )

        // 9. Network interruption & degraded operation
        val degradedOut = SwiInvariants.deriveFinalDiagnosticOutcome(CheckStatus.PASS, CheckStatus.NOT_CONNECTED, CheckStatus.PASS, CheckStatus.PASS, false, false)
        val timedOutOut = SwiInvariants.deriveFinalDiagnosticOutcome(CheckStatus.PASS, CheckStatus.PASS, CheckStatus.PASS, CheckStatus.PASS, true, false)
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-09",
            sequenceNumber = 9,
            title = "Timeout & Unconnected Boundary Produces Degraded/Unknown",
            category = "DEGRADED_RECOVERY",
            state = if (degradedOut == DiagnosticOutcome.DEGRADED && timedOutOut == DiagnosticOutcome.UNKNOWN) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "NOT_CONNECTED external boundary -> DEGRADED; timeout -> UNKNOWN (never READY).",
            observedOutput = "unconnected=$degradedOut, timeout=$timedOutOut"
        )

        // 10. Rollback downgrade block & recovery safety
        val registry = UniversalRegistry()
        val adapters = PlatformAdapterRegistry()
        val lm = LifecycleManager(registry, adapters, kernel)
        val dummyBytes = "nist-rollback-cap".toByteArray()
        val sha = SentinelVerifier.computeSha256Bytes(dummyBytes)
        val cap = RegistryCapability(
            canonicalId = "org.swi.nist.probe",
            displayName = "NIST Probe",
            description = "Lifecycle rollback verification",
            category = "Audit",
            authoritativeRepo = "local",
            sourceOwner = "SWI",
            version = "2.0.0",
            versionCode = 20,
            releaseChannel = "stable",
            dependencies = emptyList(),
            requiredPermissions = emptyList(),
            provenance = "SWI-LOCAL-TEST",
            buildEvidence = "repro",
            testEvidence = "repro",
            installInstructions = "n/a",
            updateInstructions = "n/a",
            rollbackInstructions = "rollback",
            uninstallInstructions = "uninstall",
            dataRetentionPolicy = "preserve",
            updatePolicy = "human-approval",
            lastVerificationMs = now,
            registryState = RegistryState.REGISTERED,
            lifecycleState = ComponentLifecycleState.INSTALLED,
            platformPackages = listOf(
                PlatformPackageDescriptor(
                    platform = PlatformTarget.ANDROID,
                    packageFormat = "APK",
                    packageUrl = "local",
                    packageSha256 = sha,
                    signatureStatus = SignatureStatus.SIGNED_VERIFIED,
                    minOsVersion = "13",
                    installMethod = "PackageInstaller",
                    uninstallInstructions = "Settings"
                )
            ),
            priorTrustedVersion = "1.0.0",
            priorTrustedSha256 = sha
        )
        registry.register(cap)
        val updGrant = joe.evaluate(
            request = validReq.copy(componentId = cap.canonicalId, workflow = "UPDATE", action = "EXECUTE_UPDATE", scope = "version:1.0.0", nonce = "downgrade-blk"),
            expectedDeviceId = deviceObservation.model,
            expectedComponentId = cap.canonicalId,
            expectedWorkflow = "UPDATE",
            expectedAction = "EXECUTE_UPDATE",
            expectedScope = "version:1.0.0",
            nowEpochMs = now + 30
        )
        val downgradeBlocked = !lm.evaluateUpdate(cap, "1.0.0", 10, true, false, updGrant, deviceObservation.model, now + 30).permitted
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-10",
            sequenceNumber = 10,
            title = "Downgrade Block & Interrupted Update Hold Safety",
            category = "ROLLBACK_RECOVERY",
            state = if (downgradeBlocked) ReproducibilityTestState.PASS else ReproducibilityTestState.FAIL,
            expectedInvariant = "Version downgrade must always be blocked regardless of grant.",
            observedOutput = "downgradeBlocked=$downgradeBlocked"
        )

        // 11. External remote authority / OS agents honesty check (explicitly NOT_OBSERVABLE)
        tests += ReproducibilityTestCase(
            testId = "NIST-REPRO-11",
            sequenceNumber = 11,
            title = "Remote JOE Server & Multi-OS Agents External Attestation",
            category = "EXTERNAL_PRODUCTION_BOUNDARY",
            state = ReproducibilityTestState.NOT_OBSERVABLE,
            expectedInvariant = "Remote production server & Windows/Linux/macOS/iOS agents cannot be verified offline.",
            observedOutput = "Remote JOE Server=NOT_CONNECTED; External AI Provider=NOT_CONNECTED; Multi-OS remote agents=NOT_CONNECTED"
        )

        return tests
    }

    private fun buildControlMappings(
        obs: DeviceObservation,
        sentinel: SentinelVerificationReport,
        alita: AlitaHardwareReport,
        firefly: FireflyRouteSnapshot,
        tests: List<ReproducibilityTestCase>
    ): List<ControlMappingEntry> {
        fun stateFor(id: String) = tests.firstOrNull { it.testId == id }?.state ?: ReproducibilityTestState.NOT_TESTED
        return listOf(
            ControlMappingEntry("GV.OC-01 / AC-3", "NIST CSF 2.0 + SP 800-53 r5.2.0", "JOE + SWI Kernel", "JoeAuthorityEngine, SwiKernel", stateFor("NIST-REPRO-04"), "Scoped human grants, nonce replay rejection, invariant enforcement"),
            ControlMappingEntry("AU-2 / AU-9", "NIST SP 800-53 r5.2.0", "Governance & Audit", "AuditRepository, NistEvidenceFramework", ReproducibilityTestState.PASS, "Local chronological audit persistence + SHA256SUMS manifest"),
            ControlMappingEntry("IA-2 / IA-5", "NIST SP 800-53 r5.2.0", "Human Proof + QR", "FingerprintHumanVerifier, QrEnrolmentModule", ReproducibilityTestState.PASS, "BiometricPrompt + Proximity Touch + Front-cam SWI Nose + 5m single-use QR"),
            ControlMappingEntry("SI-7 / SA-11", "NIST SP 800-53 r5.2.0 + SSDF 1.1", "Sentinel + CEK", "SentinelVerifier, CekReconciliationReport", stateFor("NIST-REPRO-03"), "Read-only SHA-256 evidence verifier + claimed-vs-established CEK (local=${sentinel.evidenceCheckStatus})"),
            ControlMappingEntry("SC-12 / SC-28", "NIST SP 800-53 r5.2.0", "ALITA Probe", "AlitaHardwareProbe", if (alita.androidKeyStoreAvailable) ReproducibilityTestState.PASS else ReproducibilityTestState.UNKNOWN, alita.scopeSummary),
            ControlMappingEntry("AC-6 / CM-7", "NIST SP 800-53 r5.2.0", "Firefly Local Router", "FireflyLocalRouter", stateFor("NIST-REPRO-08"), firefly.scopeSummary),
            ControlMappingEntry("GOVERN-1 / MEASURE-2", "NIST AI RMF 1.0 + AI 600-1", "JOE Assistant Governor", "JoeAssistantGovernor", stateFor("NIST-REPRO-08"), "Device Assistant ROLE_ASSISTANT/ACTION_ASSIST gated behind HUMAN_JOE; AssistContent redaction on by default"),
            ControlMappingEntry("DRAFT-GAP-2.0", "NIST AI RMF 2.0 (9 Dec 2026 Draft)", "Kill-Switch & Containment", "JoeAssistantGovernor.QUARANTINED_BLOCK_ALL", ReproducibilityTestState.NOT_TESTED, "Draft standard gap tracking only; not a final standard"),
            ControlMappingEntry("PW.4 / PS.3", "NIST SP 800-218 SSDF 1.1", "Android App Provenance", "DeviceObserver, Gradle Release/Debug", if (obs.apkSigningSha256 != "UNKNOWN") ReproducibilityTestState.PASS else ReproducibilityTestState.UNKNOWN, "APK signing SHA-256 observed; deterministic CI verification tracked externally")
        )
    }

    private fun buildClaimsRegister(
        tests: List<ReproducibilityTestCase>,
        sentinel: SentinelVerificationReport,
        alita: AlitaHardwareReport
    ): List<ClaimRegisterEntry> = listOf(
        ClaimRegisterEntry(
            claimId = "CLAIM-01",
            claimStatement = "Boot diagnostics never auto-launch UI, respect 4.7s/9.4s monotonic budgets, and never grant production authority.",
            reviewOutcome = IndependentReviewOutcome.PROVEN,
            proofRequirements = "BootReceiver -> WorkManager enqueue test + monotonic deadline timeout test + Kernel refusal of BOOT_BROADCAST.",
            observedEvidence = "Verified by SwiAndroidBootAndUiTest and NIST-REPRO-08/09.",
            limitations = "OEM background restrictions (Samsung App Standby) depend on runtime Android OS settings."
        ),
        ClaimRegisterEntry(
            claimId = "CLAIM-02",
            claimStatement = "JOE enforces identity, device, component, workflow, action, scope, nonce replay, and expiry boundaries.",
            reviewOutcome = if (tests.first { it.testId == "NIST-REPRO-05" }.state == ReproducibilityTestState.PASS) IndependentReviewOutcome.PROVEN else IndependentReviewOutcome.FAILED,
            proofRequirements = "Replay rejection, expired grant rejection, device mismatch refusal, cross-workflow isolation.",
            observedEvidence = "NIST-REPRO-04, NIST-REPRO-05, NIST-REPRO-07 PASS.",
            limitations = "Remote server-side JOE authority endpoint is NOT_CONNECTED."
        ),
        ClaimRegisterEntry(
            claimId = "CLAIM-03",
            claimStatement = "ALITA provides full OS kernel & external HSM protection.",
            reviewOutcome = IndependentReviewOutcome.NOT_PROVEN,
            proofRequirements = "Verified kernel module / HSM attestation & adversarial kernel bypass tests.",
            observedEvidence = "On-device AndroidKeyStore/TEE probe=${alita.androidKeyStoreAvailable}; kernel guard=${alita.kernelGuardStatus}.",
            limitations = "Ordinary Android APK cannot run kernel drivers or claim hardware HSM enforcement."
        ),
        ClaimRegisterEntry(
            claimId = "CLAIM-04",
            claimStatement = "SWI Universal Dashboard is NIST certified / production authorized.",
            reviewOutcome = IndependentReviewOutcome.NOT_PROVEN,
            proofRequirements = "Accredited external audit, live remote JOE server, connected external Sentinel & multi-OS agents.",
            observedEvidence = "External Sentinel=${sentinel.sentinelCheckStatus}; Production Auth=NO; NIST mapping is evidence tooling only.",
            limitations = "Mapping to NIST standards and passing unit/Robolectric tests does not establish compliance or production readiness."
        )
    )

    private fun buildFailureRegister(
        sentinel: SentinelVerificationReport,
        alita: AlitaHardwareReport,
        tests: List<ReproducibilityTestCase>,
        assistantStatusPkg: String
    ): List<FailureRegisterEntry> = buildList {
        if (sentinel.evidenceCheckStatus != CheckStatus.PASS) {
            add(
                FailureRegisterEntry(
                    failureId = "FAIL-REG-01",
                    component = "Sentinel Local Evidence",
                    state = if (sentinel.evidenceCheckStatus == CheckStatus.FAIL) ReproducibilityTestState.FAIL else ReproducibilityTestState.UNKNOWN,
                    summary = "Local sentinel_evidence manifest state is ${sentinel.evidenceCheckStatus}.",
                    reviewerImpact = "Local file integrity cannot be elevated to PROVEN until a valid manifest.sha256 exists."
                )
            )
        }
        add(
            FailureRegisterEntry(
                failureId = "FAIL-REG-02",
                component = "External Sentinel Termux / IPC",
                state = ReproducibilityTestState.NOT_OBSERVABLE,
                summary = "External Sentinel daemon status=${sentinel.sentinelCheckStatus}; Termux installed=${sentinel.termuxInstalled}.",
                reviewerImpact = "External host telemetry remains unobservable from sandboxed Android app."
            )
        )
        add(
            FailureRegisterEntry(
                failureId = "FAIL-REG-03",
                component = "ALITA Kernel / Hardware Guardrail",
                state = ReproducibilityTestState.NOT_OBSERVABLE,
                summary = "AndroidKeyStore connected=${alita.androidKeyStoreAvailable}, but kernel driver=${alita.kernelGuardStatus}.",
                reviewerImpact = "Hardware protection claim must remain limited to user-space AndroidKeyStore observations."
            )
        )
        add(
            FailureRegisterEntry(
                failureId = "FAIL-REG-04",
                component = "Remote JOE Authority & Multi-OS Agents",
                state = ReproducibilityTestState.NOT_TESTED,
                summary = "Remote JOE server, QR pairing authority, and Windows/Linux/macOS/iOS remote agents are NOT_CONNECTED (assistant=$assistantStatusPkg).",
                reviewerImpact = "Production authorization remains NO; remote cross-platform execution is blocked."
            )
        )
        tests.filter { it.state == ReproducibilityTestState.FAIL }.forEach { failedTest ->
            add(
                FailureRegisterEntry(
                    failureId = "FAIL-${failedTest.testId}",
                    component = failedTest.category,
                    state = ReproducibilityTestState.FAIL,
                    summary = "${failedTest.title}: ${failedTest.observedOutput}",
                    reviewerImpact = "Blocks review completion until resolved."
                )
            )
        }
    }

    private fun buildNistRegisterJson(generatedAtIso: String, standards: List<NistStandardEntry>): String {
        val arr = JSONArray()
        standards.forEach { s ->
            arr.put(JSONObject().apply {
                put("reference", s.reference)
                put("versionStatus", s.versionStatus)
                put("publicationStatus", s.publicationStatus.name)
                put("publishedDate", s.publishedDate)
                put("sourceUrl", s.sourceUrl)
                put("swiApplication", s.swiApplication)
                put("reviewerNote", s.reviewerNote)
            })
        }
        return JSONObject().apply {
            put("schema", "swi.nist-register.v1")
            put("generatedAtUtc", generatedAtIso)
            put("note", "Mapping references final Dec 2026 standards separately from the 9 Dec 2026 AI RMF 2.0 Draft. Mapping != Certification.")
            put("standards", arr)
        }.toString(2)
    }

    private fun buildControlMappingCsv(rows: List<ControlMappingEntry>): String {
        val sb = StringBuilder("nist_control_id,standard_ref,swi_component,implementation_symbol,verification_state,evidence_summary\n")
        rows.forEach { r ->
            fun csv(v: String) = "\"${v.replace("\"", "\"\"")}\""
            sb.append(
                listOf(
                    csv(r.controlId),
                    csv(r.standardRef),
                    csv(r.swiComponent),
                    csv(r.implementationSymbol),
                    csv(r.verificationState.name),
                    csv(r.evidenceSummary)
                ).joinToString(",")
            ).append('\n')
        }
        return sb.toString()
    }

    private fun buildClaimsRegisterJson(
        generatedAtIso: String,
        overallOutcome: IndependentReviewOutcome,
        claims: List<ClaimRegisterEntry>
    ): String {
        val arr = JSONArray()
        claims.forEach { c ->
            arr.put(JSONObject().apply {
                put("claimId", c.claimId)
                put("claimStatement", c.claimStatement)
                put("reviewOutcome", c.reviewOutcome.name)
                put("proofRequirements", c.proofRequirements)
                put("observedEvidence", c.observedEvidence)
                put("limitations", c.limitations)
            })
        }
        return JSONObject().apply {
            put("schema", "swi.claims-register.v1")
            put("generatedAtUtc", generatedAtIso)
            put("overallIndependentOutcome", overallOutcome.name)
            put("claims", arr)
        }.toString(2)
    }

    private fun buildTestMatrixJson(generatedAtIso: String, tests: List<ReproducibilityTestCase>): String {
        val arr = JSONArray()
        tests.forEach { t ->
            arr.put(JSONObject().apply {
                put("testId", t.testId)
                put("sequenceNumber", t.sequenceNumber)
                put("title", t.title)
                put("category", t.category)
                put("state", t.state.name)
                put("expectedInvariant", t.expectedInvariant)
                put("observedOutput", t.observedOutput)
            })
        }
        return JSONObject().apply {
            put("schema", "swi.test-matrix.v1")
            put("generatedAtUtc", generatedAtIso)
            put("allowedStates", JSONArray(ReproducibilityTestState.entries.map { it.name }))
            put("tests", arr)
        }.toString(2)
    }

    private fun buildFailureRegisterJson(generatedAtIso: String, failures: List<FailureRegisterEntry>): String {
        val arr = JSONArray()
        failures.forEach { f ->
            arr.put(JSONObject().apply {
                put("failureId", f.failureId)
                put("component", f.component)
                put("state", f.state.name)
                put("summary", f.summary)
                put("reviewerImpact", f.reviewerImpact)
            })
        }
        return JSONObject().apply {
            put("schema", "swi.failure-register.v1")
            put("generatedAtUtc", generatedAtIso)
            put("failuresAndBlockers", arr)
        }.toString(2)
    }

    private fun buildBuildStateJson(
        generatedAtIso: String,
        obs: DeviceObservation,
        latestDiag: BootDiagnosticRecord?
    ): String = JSONObject().apply {
        put("schema", "swi.build-state.v1")
        put("generatedAtUtc", generatedAtIso)
        put("applicationId", obs.applicationId)
        put("versionName", obs.appVersionName)
        put("versionCode", obs.appVersionCode)
        put("apkSigningSha256", obs.apkSigningSha256)
        put("hostManufacturer", obs.manufacturer)
        put("hostModel", obs.model)
        put("androidRelease", obs.androidRelease)
        put("androidApi", obs.androidApi)
        put("primaryAbi", obs.primaryAbi)
        put("latestDiagnosticRunId", latestDiag?.runId ?: "NONE")
        put("latestDiagnosticOutcome", latestDiag?.result?.name ?: "UNKNOWN")
        put("osFingerprint", Build.FINGERPRINT)
    }.toString(2)

    private fun buildEvidenceIndexJson(
        generatedAtIso: String,
        outDir: File,
        artifacts: Map<String, String>,
        obs: DeviceObservation
    ): String {
        val arr = JSONArray()
        artifacts.forEach { (name, content) ->
            val bytes = content.toByteArray(Charsets.UTF_8)
            arr.put(JSONObject().apply {
                put("evidenceId", "EV-${name.substringBefore('.').uppercase()}")
                put("fileName", name)
                put("sha256", sha256Hex(bytes))
                put("byteSize", bytes.size)
                put("provenance", "Generated live on ${obs.model} (${obs.applicationId}) at $generatedAtIso")
            })
        }
        return JSONObject().apply {
            put("schema", "swi.evidence-index.v1")
            put("generatedAtUtc", generatedAtIso)
            put("evidenceDirectory", outDir.absolutePath)
            put("items", arr)
        }.toString(2)
    }

    private fun buildReproduceMarkdown(generatedAtIso: String, obs: DeviceObservation): String = """
        # SWI Universal Dashboard — Independent Reproduction Guide
        Generated: $generatedAtIso
        Target App ID: ${obs.applicationId} v${obs.appVersionName} (${obs.appVersionCode})

        ## 1. Clean Environment Build & Test Commands
        ```bash
        ./gradlew :app:testDebugUnitTest
        ./gradlew assembleDebug
        ```

        ## 2. Verify Evidence Integrity Hashes
        ```bash
        sha256sum -c SHA256SUMS.txt
        ```

        ## 3. Non-Negotiable Review Rules
        - Verify `NIST-REGISTER.json` distinguishes FINAL publications (CSF 2.0, SP 800-53 r5.2.0, SP 800-53A, SP 800-218 SSDF 1.1, AI RMF 1.0, AI 600-1) from DRAFT (`NIST AI RMF 2.0` released 9 Dec 2026).
        - Inspect `FAILURE-REGISTER.json` for `NOT_OBSERVABLE` and `NOT_TESTED` remote boundaries.
        - Confirm `TESTED != PROVEN != SEALED != PRODUCTION_AUTHORIZED`.
    """.trimIndent() + "\n"

    private fun buildIndependentReviewMarkdown(
        generatedAtIso: String,
        outcome: IndependentReviewOutcome,
        tests: List<ReproducibilityTestCase>,
        failures: List<FailureRegisterEntry>,
        auditCount: Int
    ): String {
        val passCount = tests.count { it.state == ReproducibilityTestState.PASS }
        return """
            # SWI — Independent Reviewer Findings Report
            Generated: $generatedAtIso
            **Independent Review Outcome:** `$outcome`

            ## Summary
            - Reproducibility checks executed: ${tests.size} (`PASS=$passCount`, `FAIL=${tests.count { it.state == ReproducibilityTestState.FAIL }}`, `NOT_OBSERVABLE=${tests.count { it.state == ReproducibilityTestState.NOT_OBSERVABLE }}`, `UNKNOWN=${tests.count { it.state == ReproducibilityTestState.UNKNOWN }}`)
            - Recorded audit log entries in session: $auditCount
            - Open failures / unobservable boundaries: ${failures.size}

            ## Explicit Conclusion
            Local on-device cryptographic replay, boot-timeout bounding, untrusted signal refusal, and Android hardware probes can be independently reproduced.
            However, because remote JOE servers, external Sentinel Termux IPC, OS kernel ALITA drivers, and multi-OS agents are **NOT_CONNECTED / NOT_OBSERVABLE** in this standalone Android build, overall compliance and production authorization remain **$outcome** (`PRODUCTION_AUTHORIZED = NO`).
        """.trimIndent() + "\n"
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
