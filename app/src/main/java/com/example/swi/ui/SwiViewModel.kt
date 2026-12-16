package com.example.swi.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.example.swi.SwiServiceLocator
import com.example.swi.audit.AuditLogEntry
import com.example.swi.boot.BootDiagnosticRecord
import com.example.swi.boot.DeviceObservation
import com.example.swi.core.AiProviderState
import com.example.swi.core.AuthorityGrant
import com.example.swi.core.AuthorityRequest
import com.example.swi.core.AuthorityResult
import com.example.swi.core.AuthoritySource
import com.example.swi.core.CheckStatus
import com.example.swi.core.CoreComponentBoundary
import com.example.swi.core.IntegrationStatus
import com.example.swi.core.KernelEnforcementDecision
import com.example.swi.lifecycle.LifecycleOperationOutcome
import com.example.swi.lifecycle.UninstallOption
import com.example.swi.nist.NistFrameworkRunResult
import com.example.swi.notifications.BootNotificationManager
import com.example.swi.registry.KelronmosRepoCheckReport
import com.example.swi.registry.PlatformAdapterInfo
import com.example.swi.registry.PlatformTarget
import com.example.swi.registry.RegistryCapability
import com.example.swi.security.AccountabilityAcceptanceState
import com.example.swi.security.AlitaHardwareReport
import com.example.swi.security.AndroidLinuxKernelInfo
import com.example.swi.security.AssistantGovernanceMode
import com.example.swi.security.AssistantGovernedEvent
import com.example.swi.security.AssistantProposedAction
import com.example.swi.security.BindingJpgArtifact
import com.example.swi.security.DeviceAssistantStatus
import com.example.swi.security.ExternalDisplayInfo
import com.example.swi.security.FacePresenceObservation
import com.example.swi.security.FingerprintCheckState
import com.example.swi.security.FireflyRouteSnapshot
import com.example.swi.security.HumanVerificationBundle
import com.example.swi.security.LiveProximitySnapshot
import com.example.swi.security.MachineBindingJpgSpec
import com.example.swi.security.ProximityTouchCheckState
import com.example.swi.security.QrCastPresentation
import com.example.swi.security.QrChallenge
import com.example.swi.security.QrEnrolmentModule
import com.example.swi.security.QrRedemptionResult
import com.example.swi.security.QrTransportManager
import com.example.swi.security.ScannerCameraMode
import com.example.swi.security.SwiNoseCheckState
import com.example.swi.security.TransportActionResult
import com.example.swi.sentinel.CekReconciliationReport
import com.example.swi.sentinel.SentinelVerificationReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.swi.universal.BootReceiver
import org.swi.universal.StartupDiagnosticWorker
import java.io.File
import java.util.UUID

data class SwiUiState(
    val deviceObservation: DeviceObservation,
    val sentinelReport: SentinelVerificationReport,
    val cekReconciliations: List<CekReconciliationReport>,
    val coreBoundaries: List<CoreComponentBoundary>,
    val registryCapabilities: List<RegistryCapability>,
    val platformAdapters: List<PlatformAdapterInfo>,
    val latestDiagnostic: BootDiagnosticRecord?,
    val diagnosticHistory: List<BootDiagnosticRecord>,
    val auditEntries: List<AuditLogEntry>,
    val bootDiagnosticsEnabled: Boolean,
    val bootWorkerState: String,
    val accountabilityState: AccountabilityAcceptanceState,
    val qrChallenges: List<QrChallenge>,
    val lastQrRedemption: QrRedemptionResult?,
    val lastScannedQrRaw: String? = null,
    val scannerActive: Boolean = false,
    val scannerMode: ScannerCameraMode = ScannerCameraMode.BACK_QR_SCAN,
    val latestFaceObservation: FacePresenceObservation? = null,
    val humanVerification: HumanVerificationBundle = HumanVerificationBundle(),
    val externalDisplays: List<ExternalDisplayInfo> = emptyList(),
    val castActiveDisplayName: String? = null,
    val lastTransportNotice: String? = null,
    val latestBindingJpg: BindingJpgArtifact? = null,
    val isGeneratingBindingJpg: Boolean = false,
    val loggedInOperator: String = "operator@trustsmotion",
    val loggedInRole: String = "OPERATOR",
    val deviceAssistantStatus: DeviceAssistantStatus? = null,
    val governedAssistantEvents: List<AssistantGovernedEvent> = emptyList(),
    val alitaReport: AlitaHardwareReport? = null,
    val fireflySnapshot: FireflyRouteSnapshot? = null,
    val linuxKernelInfo: AndroidLinuxKernelInfo? = null,
    val latestNistRun: NistFrameworkRunResult? = null,
    val kelronmosRepoReport: KelronmosRepoCheckReport? = null,
    val isCheckingKelronmosRepo: Boolean = false,
    val activeJoeGrants: List<AuthorityGrant>,
    val lastJoeGrant: AuthorityGrant?,
    val lastKernelDecision: KernelEnforcementDecision?,
    val lastInstallOutcome: LifecycleOperationOutcome?,
    val lastUpdateOutcome: LifecycleOperationOutcome?,
    val lastRollbackOutcome: LifecycleOperationOutcome?,
    val lastUninstallNotice: String?,
    val isDiagnosticRunning: Boolean,
    val aiProviderState: AiProviderState = AiProviderState.AI_PROVIDER_NOT_CONNECTED,
    val qrStatus: IntegrationStatus = IntegrationStatus.CONNECTED,
    val pairingAuthorityStatus: IntegrationStatus = IntegrationStatus.CONNECTED,
    val productionFeaturesEnabled: Boolean = true,
    val cameraVerificationPassed: Boolean = false,
    val productionAuthorization: Boolean = false
)

class SwiDashboardViewModel(application: Application) : AndroidViewModel(application) {
    private val container = SwiServiceLocator.getInstance(application)
    private var activeCastPresentation: QrCastPresentation? = null

    private val initialDevice = container.deviceObserver.observe()
    private val initialSentinel = container.sentinelVerifier.verify()

    private val _uiState = MutableStateFlow(
        SwiUiState(
            deviceObservation = initialDevice,
            sentinelReport = initialSentinel,
            cekReconciliations = container.sentinelVerifier.reconcileWithCek(initialSentinel),
            coreBoundaries = container.getCoreComponentBoundaries(),
            registryCapabilities = container.universalRegistry.listAll(),
            platformAdapters = container.platformAdapters.allAdapters().map { it.inspectCapability() },
            latestDiagnostic = container.auditRepository.diagnosticRecords.value.firstOrNull(),
            diagnosticHistory = container.auditRepository.diagnosticRecords.value,
            auditEntries = container.auditRepository.entries.value,
            bootDiagnosticsEnabled = true,
            bootWorkerState = "IDLE",
            accountabilityState = AccountabilityAcceptanceState.NOT_REVIEWED,
            qrChallenges = container.qrEnrolment.listChallenges(),
            lastQrRedemption = null,
            externalDisplays = QrTransportManager.discoverExternalDisplays(application),
            deviceAssistantStatus = container.assistantGovernor.inspectDeviceAssistant(application),
            governedAssistantEvents = container.assistantGovernor.listGovernedEvents(),
            alitaReport = container.alitaProbe.probe(),
            fireflySnapshot = container.fireflyRouter.inspectRoutes(),
            linuxKernelInfo = container.observeConnectedKernelMesh(),
            activeJoeGrants = container.joeEngine.listGrants(),
            lastJoeGrant = null,
            lastKernelDecision = null,
            lastInstallOutcome = null,
            lastUpdateOutcome = null,
            lastRollbackOutcome = null,
            lastUninstallNotice = null,
            isDiagnosticRunning = false,
            qrStatus = container.qrEnrolment.qrStatus
        )
    )
    val uiState: StateFlow<SwiUiState> = _uiState.asStateFlow()

    val agreementText: String = container.accountabilityManager.agreementText
    val fairReviewSafeguards: List<String> = container.accountabilityManager.fairReviewSafeguards

    init {
        viewModelScope.launch {
            combine(
                combine(
                    container.bootDiagnosticsEnabledFlow,
                    container.accountabilityStateFlow,
                    container.cameraVerifiedFlow
                ) { bootEnabled, accountability, camVerified ->
                    Triple(bootEnabled, accountability, camVerified)
                },
                container.auditRepository.entries,
                container.auditRepository.diagnosticRecords
            ) { (bootEnabled, accountability, camVerified), entries, records ->
                Triple(Triple(bootEnabled, accountability, camVerified), entries, records)
            }.collect { (flags, entries, records) ->
                val (bootEnabled, accountability, camVerified) = flags
                _uiState.update { state ->
                    state.copy(
                        bootDiagnosticsEnabled = bootEnabled,
                        accountabilityState = accountability,
                        cameraVerificationPassed = camVerified,
                        productionAuthorization = camVerified,
                        auditEntries = entries,
                        diagnosticHistory = records,
                        latestDiagnostic = records.firstOrNull() ?: state.latestDiagnostic
                    )
                }
            }
        }

        runCatching {
            WorkManager.getInstance(application)
                .getWorkInfosForUniqueWorkFlow(StartupDiagnosticWorker.UNIQUE_WORK_NAME)
        }.onSuccess { flow ->
            viewModelScope.launch {
                flow.collect { infos ->
                    val label = infos.firstOrNull()?.let { info ->
                        "${info.state.name} (${info.id.toString().take(8)})"
                    } ?: "IDLE"
                    _uiState.update { it.copy(bootWorkerState = label) }
                }
            }
        }
    }

    override fun onCleared() {
        runCatching { activeCastPresentation?.dismiss() }
        activeCastPresentation = null
        super.onCleared()
    }

    fun refreshObservations() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val device = container.deviceObserver.observe()
            val sentinel = container.sentinelVerifier.verify()
            val cek = container.sentinelVerifier.reconcileWithCek(sentinel)
            _uiState.update {
                it.copy(
                    deviceObservation = device,
                    sentinelReport = sentinel,
                    cekReconciliations = cek,
                    coreBoundaries = container.getCoreComponentBoundaries(),
                    registryCapabilities = container.universalRegistry.listAll(),
                    platformAdapters = container.platformAdapters.allAdapters().map { a -> a.inspectCapability() },
                    activeJoeGrants = container.joeEngine.listGrants(),
                    externalDisplays = QrTransportManager.discoverExternalDisplays(ctx),
                    deviceAssistantStatus = container.assistantGovernor.inspectDeviceAssistant(ctx),
                    governedAssistantEvents = container.assistantGovernor.listGovernedEvents(),
                    alitaReport = container.alitaProbe.probe(),
                    fireflySnapshot = container.fireflyRouter.inspectRoutes(),
                    linuxKernelInfo = container.observeConnectedKernelMesh()
                )
            }
        }
    }

    fun runBoundedDiagnosticNow() {
        if (_uiState.value.isDiagnosticRunning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDiagnosticRunning = true) }
            val record = container.bootCoordinator.runDiagnostic(trigger = "MANUAL_ON_DEMAND")
            _uiState.update { state ->
                state.copy(
                    isDiagnosticRunning = false,
                    latestDiagnostic = record ?: state.latestDiagnostic,
                    deviceObservation = container.deviceObserver.observe(),
                    sentinelReport = container.sentinelVerifier.verify()
                )
            }
        }
    }

    fun scheduleWorkManagerDiagnostic() {
        val ctx = getApplication<Application>()
        runCatching {
            StartupDiagnosticWorker.enqueue(
                context = ctx,
                trigger = "WORKMANAGER_ON_DEVICE_TEST",
                replaceExisting = true
            )
        }.onFailure { err ->
            container.auditRepository.recordEvent(
                category = "STARTUP_WORKER",
                summary = "Failed to enqueue StartupDiagnosticWorker: ${err.message}",
                outcome = "FAILED"
            )
        }
    }

    fun simulateBootBroadcastOnDevice() {
        val ctx = getApplication<Application>()
        BootReceiver().onReceive(ctx, Intent(Intent.ACTION_BOOT_COMPLETED))
    }

    fun shareLatestDiagnosticJson() {
        val record = _uiState.value.latestDiagnostic ?: return
        val ctx = getApplication<Application>()
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "SWI Diagnostic Record ${record.runId}")
            putExtra(Intent.EXTRA_TEXT, record.toJsonString())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(shareIntent, "Export SWI Diagnostic JSON").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(chooser) }
    }

    fun createLocalEvidenceFixture() {
        viewModelScope.launch(Dispatchers.IO) {
            val obs = container.deviceObserver.observe()
            container.sentinelVerifier.createLocalTestEvidenceSnapshot(obs.model, obs.androidApi)
            container.auditRepository.recordEvent(
                category = "SENTINEL_FIXTURE",
                summary = "Created local test snapshot + manifest.sha256 in app-private sentinel_evidence.",
                outcome = "OBSERVED"
            )
            refreshObservations()
        }
    }

    fun simulateEvidenceTamper() {
        viewModelScope.launch(Dispatchers.IO) {
            val tampered = container.sentinelVerifier.simulateLocalTamperForTest()
            container.auditRepository.recordEvent(
                category = "SENTINEL_FIXTURE",
                summary = if (tampered) "Appended tamper bytes to local_device_snapshot.json for SHA-256 verification test." else "No local test snapshot present to tamper.",
                outcome = if (tampered) "OBSERVED" else "NOT_RUN"
            )
            refreshObservations()
        }
    }

    fun clearLocalEvidenceFixture() {
        viewModelScope.launch(Dispatchers.IO) {
            container.sentinelVerifier.clearLocalTestEvidence()
            container.auditRepository.recordEvent(
                category = "SENTINEL_FIXTURE",
                summary = "Cleared local test fixture directory.",
                outcome = "OBSERVED"
            )
            refreshObservations()
        }
    }

    fun openAndroidAppSettings() {
        val ctx = getApplication<Application>()
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", ctx.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(intent) }
    }

    fun openNotificationChannelSettings() {
        val ctx = getApplication<Application>()
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, BootNotificationManager.CHANNEL_BOOT_SUMMARY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", ctx.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { ctx.startActivity(intent) }
    }

    fun setBootDiagnosticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.setBootDiagnosticsEnabled(enabled)
            if (!enabled) {
                container.notificationManager.clearBootSummaryNotification()
            }
        }
    }

    fun setAccountabilityState(state: AccountabilityAcceptanceState) {
        viewModelScope.launch {
            container.setAccountabilityState(state)
        }
    }

    fun updateOperatorLogin(identity: String, role: String) {
        _uiState.update {
            it.copy(
                loggedInOperator = identity.ifBlank { "operator@trustsmotion" },
                loggedInRole = role.ifBlank { "OPERATOR" }
            )
        }
    }

    fun evaluateJoePolicyCheck(
        humanIdentity: String,
        role: String,
        workflow: String,
        action: String,
        scope: String,
        source: AuthoritySource,
        evidenceVerified: Boolean,
        componentId: String = "org.swi.universal.dashboard",
        biometricConfirmed: Boolean = false
    ) {
        if (source == AuthoritySource.HUMAN_JOE && humanIdentity.isNotBlank()) {
            updateOperatorLogin(humanIdentity, role)
        }
        val deviceId = _uiState.value.deviceObservation.model
        val now = System.currentTimeMillis()
        val request = AuthorityRequest(
            humanIdentity = humanIdentity,
            assignedRole = role,
            deviceId = deviceId,
            componentId = componentId,
            workflow = workflow,
            action = action,
            scope = scope,
            nonce = "nonce-${UUID.randomUUID().toString().take(8)}",
            issuedAtEpochMs = now,
            expiresAtEpochMs = now + 15 * 60_000L,
            evidenceSet = if (evidenceVerified) listOf("local:device-observed", "local:apk-cert-${_uiState.value.deviceObservation.apkSigningSha256.take(12)}") else emptyList(),
            source = source,
            biometricPresenceConfirmed = biometricConfirmed
        )
        val grant = container.joeEngine.evaluate(
            request = request,
            expectedDeviceId = deviceId,
            expectedComponentId = componentId,
            expectedWorkflow = workflow,
            expectedAction = action,
            expectedScope = scope,
            nowEpochMs = now
        )
        val kernelDecision = container.swiKernel.enforceExecution(
            grant = grant,
            requiredDeviceId = deviceId,
            requiredComponentId = componentId,
            requiredWorkflow = workflow,
            requiredAction = action,
            requiredScope = scope,
            evidenceVerified = evidenceVerified,
            sourceClaim = source,
            nowEpochMs = now
        )
        container.auditRepository.recordEvent(
            category = "JOE_POLICY",
            summary = "Evaluated $source for $componentId [$workflow/$action] -> ${kernelDecision.outcome}",
            outcome = kernelDecision.outcome.name
        )
        _uiState.update {
            it.copy(
                activeJoeGrants = container.joeEngine.listGrants(),
                lastJoeGrant = grant,
                lastKernelDecision = kernelDecision
            )
        }
    }

    fun authorizeFullLocalSwiOperations(
        humanIdentity: String,
        role: String,
        presenceConfirmed: Boolean
    ) {
        updateOperatorLogin(humanIdentity, role)
        val obs = _uiState.value.deviceObservation
        val evidenceOk = obs.checkStatus == CheckStatus.PASS && obs.apkSigningSha256 != "UNKNOWN"
        val scopedSpecs = listOf(
            Quad("org.swi.universal.dashboard", "DIAGNOSTIC_INSPECTION", "VERIFY_LOCAL_BOUNDARY", "local:policy-test"),
            Quad("org.swi.universal.dashboard", "UPDATE", "EXECUTE_UPDATE", "version:0.3.0"),
            Quad("org.swi.universal.dashboard", "ROLLBACK", "EXECUTE_ROLLBACK", "target:0.1.0"),
            Quad("org.swi.sentinel", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID"),
            Quad("org.swi.universal.dashboard", "INSTALL", "EXECUTE_INSTALL", "platform:ANDROID")
        )
        for ((compId, workflow, action, scope) in scopedSpecs) {
            evaluateJoePolicyCheck(
                humanIdentity = humanIdentity,
                role = role,
                workflow = workflow,
                action = action,
                scope = scope,
                source = AuthoritySource.HUMAN_JOE,
                evidenceVerified = evidenceOk,
                componentId = compId,
                biometricConfirmed = presenceConfirmed
            )
        }
    }

    fun revokeJoeGrant(grantId: String) {
        container.joeEngine.revokeGrant(grantId)
        container.auditRepository.recordEvent(
            category = "JOE_POLICY",
            summary = "Human operator revoked JOE grant $grantId.",
            outcome = "REVOKED"
        )
        _uiState.update { it.copy(activeJoeGrants = container.joeEngine.listGrants()) }
    }

    fun revokeAllJoeGrants() {
        container.joeEngine.revokeAllGrants()
        container.auditRepository.recordEvent(
            category = "JOE_POLICY",
            summary = "Human operator revoked all local scoped JOE grants.",
            outcome = "REVOKED"
        )
        _uiState.update { it.copy(activeJoeGrants = container.joeEngine.listGrants()) }
    }

    // --- JOE <-> DEVICE ASSISTANT ON-DEVICE API GOVERNANCE ---

    fun refreshAssistantStatus() {
        val ctx = getApplication<Application>()
        _uiState.update {
            it.copy(
                deviceAssistantStatus = container.assistantGovernor.inspectDeviceAssistant(ctx),
                governedAssistantEvents = container.assistantGovernor.listGovernedEvents()
            )
        }
    }

    fun setAssistantGovernanceMode(mode: AssistantGovernanceMode) {
        val ctx = getApplication<Application>()
        container.assistantGovernor.setGovernanceMode(mode)
        container.auditRepository.recordEvent(
            category = "JOE_ASSISTANT_GOVERNOR",
            summary = "Human operator set Device Assistant governance mode to ${mode.name}.",
            outcome = "OBSERVED"
        )
        _uiState.update {
            it.copy(deviceAssistantStatus = container.assistantGovernor.inspectDeviceAssistant(ctx))
        }
    }

    fun setAssistContentRedaction(redact: Boolean) {
        val ctx = getApplication<Application>()
        container.assistantGovernor.setRedactSensitiveAssistContent(redact)
        container.auditRepository.recordEvent(
            category = "JOE_ASSISTANT_GOVERNOR",
            summary = "Set AssistContent sensitive redaction to $redact.",
            outcome = "OBSERVED"
        )
        _uiState.update {
            it.copy(deviceAssistantStatus = container.assistantGovernor.inspectDeviceAssistant(ctx))
        }
    }

    fun buildAssistRoleIntent(uiContext: Context): Intent? =
        container.assistantGovernor.buildAssistRoleRequestIntent(uiContext)

    fun openSystemAssistantSettings() {
        val ctx = getApplication<Application>()
        val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(intent) }
    }

    fun launchSystemDeviceAssistant(uiContext: Context) {
        val status = container.assistantGovernor.inspectDeviceAssistant(uiContext)
        container.auditRepository.recordEvent(
            category = "JOE_ASSISTANT_GOVERNOR",
            summary = "Operator invoked Android ACTION_ASSIST targeting ${status.resolvedAssistPackage} under mode ${status.governanceMode}.",
            outcome = "OBSERVED"
        )
        val assistIntent = Intent(Intent.ACTION_ASSIST).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { uiContext.startActivity(assistIntent) }
        refreshAssistantStatus()
    }

    fun governAssistantProposedAction(
        proposedAction: AssistantProposedAction,
        rawText: String = "Assistant requested ${proposedAction.actionName}",
        sourcePackage: String? = null
    ) {
        val obs = _uiState.value.deviceObservation
        val evidenceOk = obs.checkStatus == CheckStatus.PASS && obs.apkSigningSha256 != "UNKNOWN"
        val resolvedPkg = sourcePackage ?: _uiState.value.deviceAssistantStatus?.resolvedAssistPackage ?: "on-device.assistant"
        val event = container.assistantGovernor.governAssistantRequest(
            sourcePackage = resolvedPkg,
            rawActionText = rawText,
            proposedAction = proposedAction,
            targetDeviceId = obs.model,
            evidenceVerified = evidenceOk
        )
        container.auditRepository.recordEvent(
            category = "JOE_ASSISTANT_GOVERNOR",
            summary = "Governed ${proposedAction.actionName} from $resolvedPkg -> ${event.outcome} (${event.reason})",
            outcome = event.outcome.name
        )
        _uiState.update {
            it.copy(governedAssistantEvents = container.assistantGovernor.listGovernedEvents())
        }
    }

    fun receiveDeviceAssistIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        if (action != Intent.ACTION_ASSIST && action != Intent.ACTION_VOICE_COMMAND) return
        val query = intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.getStringExtra("query")
            ?: action
        governAssistantProposedAction(
            proposedAction = AssistantProposedAction.READ_DIAGNOSTIC_SUMMARY,
            rawText = "Incoming OS $action ($query)",
            sourcePackage = "android.assist.intent"
        )
    }

    fun buildAssistContentJson(): String {
        val state = _uiState.value
        val activeGrantsCount = state.activeJoeGrants.count {
            !it.revoked && System.currentTimeMillis() < it.expiresAtEpochMs
        }
        return container.assistantGovernor.buildSafeAssistStructuredJson(
            deviceModel = "${state.deviceObservation.manufacturer} ${state.deviceObservation.model}",
            diagnosticOutcome = state.latestDiagnostic?.result?.name ?: "UNKNOWN",
            activeGrantCount = activeGrantsCount,
            humanSummary = state.humanVerification.summaryBadge()
        )
    }

    // --- QR ENROLMENT, CAMERA, CAST, SHARE, PRINT, HUMAN PROOF, & 1200 DPI JPG ---

    fun generateQrChallenge() {
        val device = _uiState.value.deviceObservation.model
        val challenge = container.qrEnrolment.generateChallenge(targetDeviceId = device)
        container.auditRepository.recordEvent(
            category = "QR_ENROLMENT",
            summary = "Generated single-use local QR challenge ${challenge.challengeId} (bound to $device).",
            outcome = "OBSERVED"
        )
        _uiState.update { it.copy(qrChallenges = container.qrEnrolment.listChallenges()) }
    }

    fun redeemQrChallenge(challenge: QrChallenge, deviceOverride: String? = null) {
        val device = deviceOverride ?: challenge.targetDeviceId
        val result = container.qrEnrolment.redeemAtomically(
            challengeId = challenge.challengeId,
            presentedToken = challenge.randomToken,
            presentingDeviceId = device
        )
        container.auditRepository.recordEvent(
            category = "QR_ENROLMENT",
            summary = "Redemption attempt on ${challenge.challengeId} -> accepted=${result.accepted}: ${result.reason}",
            outcome = result.state.name
        )
        _uiState.update {
            it.copy(
                qrChallenges = container.qrEnrolment.listChallenges(),
                lastQrRedemption = result
            )
        }
    }

    fun onQrPayloadScanned(rawPayload: String, sourceLabel: String = "BACK_CAM_MLKIT") {
        val device = _uiState.value.deviceObservation.model
        val result = container.qrEnrolment.redeemScannedPayload(
            rawPayload = rawPayload,
            presentingDeviceId = device
        )
        val unlockByCam = result.accepted && sourceLabel == "BACK_CAM_MLKIT"
        if (unlockByCam) {
            viewModelScope.launch {
                container.setCameraVerified(true, "BACK_CAM_QR")
            }
        }
        container.auditRepository.recordEvent(
            category = "QR_SCAN",
            summary = "$sourceLabel decoded payload -> accepted=${result.accepted}: ${result.reason}",
            outcome = result.state.name
        )
        _uiState.update {
            val camVerifiedNow = it.cameraVerificationPassed || unlockByCam
            it.copy(
                lastScannedQrRaw = rawPayload,
                qrChallenges = container.qrEnrolment.listChallenges(),
                lastQrRedemption = result,
                scannerActive = if (result.accepted) false else it.scannerActive,
                cameraVerificationPassed = camVerifiedNow,
                productionAuthorization = camVerifiedNow
            )
        }
    }

    fun cancelQrChallenge(challengeId: String) {
        container.qrEnrolment.cancelChallenge(challengeId)
        container.auditRepository.recordEvent(
            category = "QR_ENROLMENT",
            summary = "Explicitly cancelled QR challenge $challengeId.",
            outcome = "CANCELLED"
        )
        _uiState.update { it.copy(qrChallenges = container.qrEnrolment.listChallenges()) }
    }

    fun setScannerActive(active: Boolean) {
        _uiState.update { it.copy(scannerActive = active) }
    }

    fun setScannerMode(mode: ScannerCameraMode) {
        _uiState.update { it.copy(scannerMode = mode) }
    }

    fun onFaceTelemetryUpdated(obs: FacePresenceObservation) {
        _uiState.update { it.copy(latestFaceObservation = obs) }
    }

    fun confirmSwiNoseHumanProof(obs: FacePresenceObservation, noseMovementDeltaPx: Float) {
        val noseVerified = obs.faceCount > 0 && obs.noseBaseX != null && obs.noseBaseY != null
        val noseState = SwiNoseCheckState(
            verified = noseVerified,
            noseBaseX = obs.noseBaseX,
            noseBaseY = obs.noseBaseY,
            leftEyeOpenProb = obs.leftEyeOpenProb,
            rightEyeOpenProb = obs.rightEyeOpenProb,
            trackingId = obs.trackingId,
            noseMovementDeltaPx = noseMovementDeltaPx,
            detail = "Front-cam NOSE_BASE=(${obs.noseBaseX?.toInt()},${obs.noseBaseY?.toInt()}), Δ=${noseMovementDeltaPx.toInt()}px, tracking=${obs.trackingId ?: "none"}",
            capturedAtEpochMs = System.currentTimeMillis()
        )
        if (noseVerified) {
            viewModelScope.launch {
                container.setCameraVerified(true, "FRONT_CAM_SWI_NOSE")
            }
        }
        container.auditRepository.recordEvent(
            category = "HUMAN_PROOF_NOSE",
            summary = "SWI Nose human presence confirmed: ${noseState.detail}",
            outcome = if (noseState.verified) "AUTHORIZED" else "FAIL"
        )
        _uiState.update {
            val camVerifiedNow = it.cameraVerificationPassed || noseVerified
            it.copy(
                humanVerification = it.humanVerification.copy(nose = noseState),
                scannerActive = false,
                cameraVerificationPassed = camVerifiedNow,
                productionAuthorization = camVerifiedNow,
                lastTransportNotice = if (noseVerified) {
                    "Camera Verification PASSED (Front Cam SWI Nose). All local production features AUTHORIZED."
                } else {
                    it.lastTransportNotice
                }
            )
        }
    }

    fun revokeCameraProductionGate() {
        viewModelScope.launch {
            container.setCameraVerified(false, "MANUAL_LOCK")
        }
        _uiState.update {
            it.copy(
                cameraVerificationPassed = false,
                productionAuthorization = false
            )
        }
    }

    fun confirmProximityTouchHumanProof(
        sensorSnapshot: LiveProximitySnapshot,
        touchHoldDurationMs: Long
    ) {
        val touchPassed = touchHoldDurationMs >= 550L
        val detail = if (sensorSnapshot.sensorAvailable) {
            "Touch hold ${touchHoldDurationMs}ms + ${sensorSnapshot.sensorName} " +
                "(dist=${sensorSnapshot.distanceCm ?: "?"}cm / max=${sensorSnapshot.maxRangeCm ?: "?"}cm, near=${sensorSnapshot.nearDetected})"
        } else {
            "Touch hold ${touchHoldDurationMs}ms confirmed; hardware TYPE_PROXIMITY sensor unavailable on host"
        }
        val state = ProximityTouchCheckState(
            verified = touchPassed,
            hardwareSensorAvailable = sensorSnapshot.sensorAvailable,
            hardwareSensorName = sensorSnapshot.sensorName,
            distanceCm = sensorSnapshot.distanceCm,
            maxRangeCm = sensorSnapshot.maxRangeCm,
            nearTriggered = sensorSnapshot.nearDetected,
            touchHoldDurationMs = touchHoldDurationMs,
            detail = detail,
            capturedAtEpochMs = System.currentTimeMillis()
        )
        container.auditRepository.recordEvent(
            category = "HUMAN_PROOF_PROXIMITY_TOUCH",
            summary = detail,
            outcome = if (touchPassed) "OBSERVED" else "FAIL"
        )
        _uiState.update { it.copy(humanVerification = it.humanVerification.copy(proximityTouch = state)) }
    }

    fun recordFingerprintCheckResult(result: FingerprintCheckState) {
        container.auditRepository.recordEvent(
            category = "HUMAN_PROOF_FINGERPRINT",
            summary = result.detail,
            outcome = if (result.verified) "OBSERVED" else "FAIL"
        )
        _uiState.update { it.copy(humanVerification = it.humanVerification.copy(fingerprint = result)) }
    }

    fun shareQrChallengeImage(challenge: QrChallenge) {
        val ctx = getApplication<Application>()
        val payload = QrEnrolmentModule.encodePayload(challenge)
        val result = QrTransportManager.shareQrImageAcrossPlatforms(ctx, challenge, payload)
        recordTransportResult("QR_SHARE", result)
    }

    fun shareQrChallengeLink(challenge: QrChallenge) {
        val ctx = getApplication<Application>()
        val payload = QrEnrolmentModule.encodePayload(challenge)
        val result = QrTransportManager.shareQrTextPayload(ctx, challenge, payload)
        recordTransportResult("QR_SHARE_LINK", result)
    }

    fun copyQrPayload(challenge: QrChallenge) {
        val ctx = getApplication<Application>()
        val payload = QrEnrolmentModule.encodePayload(challenge)
        val result = QrTransportManager.copyQrPayloadToClipboard(ctx, challenge, payload)
        recordTransportResult("QR_CLIPBOARD", result)
    }

    fun printQrChallenge(uiContext: Context, challenge: QrChallenge) {
        val payload = QrEnrolmentModule.encodePayload(challenge)
        val result = QrTransportManager.printQrChallenge(uiContext, challenge, payload)
        recordTransportResult("QR_PRINT", result)
    }

    fun refreshExternalDisplays() {
        val ctx = getApplication<Application>()
        _uiState.update { it.copy(externalDisplays = QrTransportManager.discoverExternalDisplays(ctx)) }
    }

    fun castQrToExternalDisplay(uiContext: Context, challenge: QrChallenge, displayInfo: ExternalDisplayInfo? = null) {
        val displays = QrTransportManager.discoverExternalDisplays(uiContext)
        _uiState.update { it.copy(externalDisplays = displays) }
        val targetInfo = displayInfo ?: displays.firstOrNull { it.isPresentationDisplay } ?: displays.firstOrNull()
        if (targetInfo == null) {
            val settingsResult = QrTransportManager.openSystemCastSettings(uiContext)
            recordTransportResult("QR_CAST", settingsResult)
            return
        }
        val display = QrTransportManager.findDisplayById(uiContext, targetInfo.displayId)
        if (display == null) {
            _uiState.update { it.copy(lastTransportNotice = "Display ${targetInfo.name} is no longer connected.") }
            return
        }
        runCatching {
            activeCastPresentation?.dismiss()
            val payload = QrEnrolmentModule.encodePayload(challenge)
            val presentation = QrCastPresentation(uiContext, display, challenge, payload)
            presentation.show()
            activeCastPresentation = presentation
            container.auditRepository.recordEvent(
                category = "QR_CAST",
                summary = "Casting QR ${challenge.challengeId} to external display '${targetInfo.name}' (id=${targetInfo.displayId}).",
                outcome = "OBSERVED"
            )
            _uiState.update {
                it.copy(
                    castActiveDisplayName = targetInfo.name,
                    lastTransportNotice = "Casting live QR ${challenge.challengeId} onto '${targetInfo.name}'."
                )
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(lastTransportNotice = "Cast Presentation failed: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    fun stopCastingQr() {
        runCatching { activeCastPresentation?.dismiss() }
        activeCastPresentation = null
        _uiState.update {
            it.copy(
                castActiveDisplayName = null,
                lastTransportNotice = "Stopped external display QR Presentation."
            )
        }
    }

    fun generate1200DpiMachineBindingJpg(challengeOverride: QrChallenge? = null) {
        if (_uiState.value.isGeneratingBindingJpg) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isGeneratingBindingJpg = true) }
            val stateSnapshot = _uiState.value
            val challenge = challengeOverride
                ?: stateSnapshot.qrChallenges.firstOrNull()
                ?: container.qrEnrolment.generateChallenge(stateSnapshot.deviceObservation.model)
            val payload = QrEnrolmentModule.encodePayload(challenge)
            val activeGrantsCount = container.joeEngine.listGrants().count {
                !it.revoked && System.currentTimeMillis() < it.expiresAtEpochMs
            }
            val spec = MachineBindingJpgSpec(
                loggedInOperator = stateSnapshot.loggedInOperator,
                operatorRole = stateSnapshot.loggedInRole,
                activeLocalGrantsCount = activeGrantsCount,
                deviceObservation = stateSnapshot.deviceObservation,
                challenge = challenge,
                qrPayload = payload,
                humanVerification = stateSnapshot.humanVerification,
                latestDiagnostic = stateSnapshot.latestDiagnostic,
                recentAuditEntries = stateSnapshot.auditEntries
            )
            val ctx = getApplication<Application>()
            runCatching {
                val (artifact, _) = QrTransportManager.write1200DpiBindingJpg(ctx, spec)
                container.auditRepository.recordEvent(
                    category = "BINDING_JPG_1200DPI",
                    summary = "Generated ${artifact.widthPx}x${artifact.heightPx} (${artifact.dpiX}x${artifact.dpiY} DPI) JPG ${artifact.fileName} bound to ${artifact.machineLabel} & ${artifact.loggedInOperator} [${artifact.humanSummary}]",
                    outcome = "OBSERVED"
                )
                _uiState.update {
                    it.copy(
                        isGeneratingBindingJpg = false,
                        qrChallenges = container.qrEnrolment.listChallenges(),
                        latestBindingJpg = artifact,
                        lastTransportNotice = "Generated 1200 DPI JPG (${artifact.byteCount / 1024} KB, hash=${artifact.bindingDigestSha256.take(12)}...)."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isGeneratingBindingJpg = false,
                        lastTransportNotice = "1200 DPI JPG error: ${err.message}"
                    )
                }
            }
        }
    }

    fun shareLatest1200DpiJpg() {
        val artifact = _uiState.value.latestBindingJpg ?: return
        val ctx = getApplication<Application>()
        val result = QrTransportManager.shareFileViaChooser(
            context = ctx,
            file = File(artifact.filePath),
            mimeType = "image/jpeg",
            subject = "SWI 1200 DPI Machine Binding (${artifact.challengeId})",
            textBody = "Operator: ${artifact.loggedInOperator}\nMachine: ${artifact.machineLabel}\n" +
                "Human Proof: ${artifact.humanSummary}\nDigest: ${artifact.bindingDigestSha256}",
            chooserTitle = "Share 1200 DPI Machine Binding JPG"
        )
        recordTransportResult("JPG_SHARE", result)
    }

    fun exportLatest1200DpiJpgToGallery() {
        val artifact = _uiState.value.latestBindingJpg ?: return
        val ctx = getApplication<Application>()
        val result = QrTransportManager.exportJpgToGallery(ctx, File(artifact.filePath))
        recordTransportResult("JPG_GALLERY_EXPORT", result)
    }

    fun printLatest1200DpiJpg(uiContext: Context) {
        val artifact = _uiState.value.latestBindingJpg ?: return
        val result = QrTransportManager.printJpgFile(uiContext, File(artifact.filePath))
        recordTransportResult("JPG_PRINT", result)
    }

    private fun recordTransportResult(category: String, result: TransportActionResult) {
        container.auditRepository.recordEvent(
            category = category,
            summary = result.detail,
            outcome = if (result.success) "OBSERVED" else "FAIL"
        )
        _uiState.update { it.copy(lastTransportNotice = result.detail) }
    }

    // --- NIST PROOF & REPRODUCIBILITY FRAMEWORK ---

    fun runNistReproPackage() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val obs = container.deviceObserver.observe()
            val sentinel = container.sentinelVerifier.verify()
            val alita = container.alitaProbe.probe()
            val firefly = container.fireflyRouter.inspectRoutes()
            val assistPkg = container.assistantGovernor.inspectDeviceAssistant(ctx).resolvedAssistPackage
            val run = container.nistFramework.runAndGenerateEvidencePackage(
                deviceObservation = obs,
                sentinelReport = sentinel,
                alitaReport = alita,
                fireflySnapshot = firefly,
                latestDiagnostic = _uiState.value.latestDiagnostic,
                auditEntries = container.auditRepository.entries.value,
                assistantStatusPkg = assistPkg
            )
            container.auditRepository.recordEvent(
                category = "NIST_REPRO_FRAMEWORK",
                summary = "Generated ${run.artifacts.size} NIST evidence artifacts -> overall outcome ${run.reviewOutcome.name}.",
                outcome = run.reviewOutcome.name
            )
            _uiState.update {
                it.copy(
                    latestNistRun = run,
                    alitaReport = alita,
                    fireflySnapshot = firefly,
                    linuxKernelInfo = container.observeConnectedKernelMesh()
                )
            }
        }
    }

    fun shareNistSha256Manifest() {
        val run = _uiState.value.latestNistRun ?: return
        val ctx = getApplication<Application>()
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SWI NIST Evidence SHA256SUMS (${run.generatedAtIso})")
            putExtra(Intent.EXTRA_TEXT, "Outcome: ${run.reviewOutcome.name}\n\n${run.sha256Manifest}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(shareIntent, "Share SWI NIST SHA256SUMS Manifest").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(chooser) }
    }

    // --- KELRONMOS GITHUB REPOSITORY LIVE CHECK ---

    fun checkKelronmosRepositories(runtimeToken: String? = null) {
        if (_uiState.value.isCheckingKelronmosRepo) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isCheckingKelronmosRepo = true) }
            val report = container.kelronmosRepoVerifier.checkLiveRepositories(runtimeToken)
            container.auditRepository.recordEvent(
                category = "KELRONMOS_REPO_CHECK",
                summary = report.summaryNote,
                outcome = report.status.name
            )
            _uiState.update {
                it.copy(
                    isCheckingKelronmosRepo = false,
                    kelronmosRepoReport = report
                )
            }
        }
    }

    // --- LIFECYCLE & UNINSTALL ---

    fun evaluateInstallFlow(canonicalId: String, platform: PlatformTarget) {
        val now = System.currentTimeMillis()
        val deviceId = _uiState.value.deviceObservation.model
        val matchingGrant = container.joeEngine.findValidGrantFor(
            deviceId = deviceId,
            componentId = canonicalId,
            workflow = "INSTALL",
            action = "EXECUTE_INSTALL",
            scope = "platform:${platform.name}",
            nowEpochMs = now
        )
        val outcome = container.lifecycleManager.evaluateInstall(
            canonicalId = canonicalId,
            targetPlatform = platform,
            targetDeviceId = deviceId,
            packageBytes = null,
            observedSha256 = null,
            missingDependencies = emptyList(),
            permissionsGranted = true,
            grant = matchingGrant,
            nowEpochMs = now
        )
        container.auditRepository.recordEvent(
            category = "LIFECYCLE_INSTALL",
            summary = "Install evaluation for $canonicalId on ${platform.displayName} (grant=${matchingGrant?.grantId ?: "NONE"}): ${outcome.outcome}",
            outcome = outcome.outcome.name
        )
        _uiState.update { it.copy(lastInstallOutcome = outcome) }
    }

    fun evaluateUpdateFlow(capability: RegistryCapability, proposedVersion: String, proposedCode: Int) {
        val now = System.currentTimeMillis()
        val deviceId = _uiState.value.deviceObservation.model
        val matchingGrant = container.joeEngine.findValidGrantFor(
            deviceId = deviceId,
            componentId = capability.canonicalId,
            workflow = "UPDATE",
            action = "EXECUTE_UPDATE",
            scope = "version:$proposedVersion",
            nowEpochMs = now
        )
        val manifestVerified = matchingGrant != null &&
            matchingGrant.result == AuthorityResult.PASS &&
            proposedCode > capability.versionCode &&
            _uiState.value.sentinelReport.evidenceCheckStatus == CheckStatus.PASS
        val outcome = container.lifecycleManager.evaluateUpdate(
            capability = capability,
            proposedVersion = proposedVersion,
            proposedVersionCode = proposedCode,
            manifestVerified = manifestVerified,
            interrupted = false,
            grant = matchingGrant,
            targetDeviceId = deviceId,
            nowEpochMs = now
        )
        container.auditRepository.recordEvent(
            category = "LIFECYCLE_UPDATE",
            summary = "Update evaluation for ${capability.canonicalId} -> $proposedVersion (grant=${matchingGrant?.grantId ?: "NONE"}): ${outcome.outcome}",
            outcome = outcome.outcome.name
        )
        _uiState.update { it.copy(lastUpdateOutcome = outcome) }
    }

    fun evaluateRollbackFlow(capability: RegistryCapability) {
        val now = System.currentTimeMillis()
        val deviceId = _uiState.value.deviceObservation.model
        val matchingGrant = container.joeEngine.findValidGrantFor(
            deviceId = deviceId,
            componentId = capability.canonicalId,
            workflow = "ROLLBACK",
            action = "EXECUTE_ROLLBACK",
            scope = "target:${capability.priorTrustedVersion ?: "none"}",
            nowEpochMs = now
        )
        val priorVerified = _uiState.value.sentinelReport.evidenceCheckStatus == CheckStatus.PASS
        val outcome = container.lifecycleManager.evaluateRollback(
            capability = capability,
            priorSha256Verified = priorVerified,
            compatible = true,
            grant = matchingGrant,
            targetDeviceId = deviceId,
            nowEpochMs = now
        )
        container.auditRepository.recordEvent(
            category = "LIFECYCLE_ROLLBACK",
            summary = "Rollback evaluation for ${capability.canonicalId} (grant=${matchingGrant?.grantId ?: "NONE"}): ${outcome.outcome}",
            outcome = outcome.outcome.name
        )
        _uiState.update { it.copy(lastRollbackOutcome = outcome) }
    }

    fun handleUninstallOption(option: UninstallOption, selectedComponentId: String) {
        when (option) {
            UninstallOption.REMOVE_BOOT_INTEGRATION -> {
                setBootDiagnosticsEnabled(false)
                _uiState.update {
                    it.copy(lastUninstallNotice = "Boot integration disabled and summary notifications cleared. Audit data preserved.")
                }
            }
            UninstallOption.REMOVE_DASHBOARD_ONLY -> {
                val ctx = getApplication<Application>()
                val deleteIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${ctx.packageName}")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = runCatching { ctx.startActivity(deleteIntent); true }.getOrDefault(false)
                container.auditRepository.recordEvent(
                    category = "UNINSTALL",
                    summary = "User triggered Android package uninstall prompt (launched=$launched).",
                    outcome = "OBSERVED"
                )
                _uiState.update {
                    it.copy(
                        lastUninstallNotice = if (launched) {
                            "Android uninstall confirmation launched for ${ctx.packageName}."
                        } else {
                            "Open Android Settings -> Apps -> SWI Universal to uninstall."
                        }
                    )
                }
            }
            UninstallOption.REMOVE_SELECTED_COMPONENT -> {
                val cap = container.universalRegistry.getById(selectedComponentId)
                val detail = if (cap != null) {
                    container.platformAdapters.get(PlatformTarget.ANDROID).handoffUninstall(cap).detail
                } else {
                    "No component selected."
                }
                container.auditRepository.recordEvent(
                    category = "UNINSTALL",
                    summary = "Removal evaluation for $selectedComponentId: $detail",
                    outcome = "HOLD"
                )
                _uiState.update { it.copy(lastUninstallNotice = detail) }
            }
            UninstallOption.REMOVE_ALL_SWI_COMPONENTS -> {
                setBootDiagnosticsEnabled(false)
                revokeAllJoeGrants()
                _uiState.update {
                    it.copy(lastUninstallNotice = "Boot integration disabled and all local JOE grants revoked. Remote platform components require connected platform agents; local app can be uninstalled anytime via Android Settings.")
                }
            }
            UninstallOption.CANCEL -> {
                _uiState.update { it.copy(lastUninstallNotice = "Uninstall cancelled. No changes applied.") }
            }
        }
    }

    fun clearLocalAudit() {
        container.auditRepository.clearLocalAuditHistory()
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
