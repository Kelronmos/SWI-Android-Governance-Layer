package com.example.swi.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.swi.core.AuthoritySource
import com.example.swi.core.SwiInvariants
import com.example.swi.security.AssistantGovernanceMode
import com.example.swi.security.AssistantProposedAction
import com.example.swi.security.CameraDualScannerCard
import com.example.swi.security.ExternalDisplayInfo
import com.example.swi.security.FacePresenceObservation
import com.example.swi.security.FingerprintCheckState
import com.example.swi.security.LiveProximitySnapshot
import com.example.swi.security.QrChallenge
import com.example.swi.security.ScannerCameraMode
import com.example.swi.ui.SwiUiState
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiSectionCard
import com.example.swi.ui.components.SwiStatusBadge
import com.example.swi.ui.components.SwiSubScreenTopBar
import com.example.ui.theme.SwiBlue
import com.example.ui.theme.SwiOrange

@Composable
fun SecurityStatusScreen(
    state: SwiUiState,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Security Status & Invariants", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val alita = state.alitaReport
                val firefly = state.fireflySnapshot
                val linux = state.linuxKernelInfo
                SwiSectionCard(title = "Connected Kernels & Protection Boundaries", badge = "LOCAL_CONNECTED") {
                    SwiFactRow("Linux Kernel (uname)", linux?.let { "${it.sysname} ${it.release} (${it.machineArch}, ${it.cpuCores} cores)" } ?: "UNKNOWN", monospace = true)
                    SwiFactRow("RAM Total / Avail", linux?.let { "${it.totalRamMb}MB / ${it.availableRamMb}MB" } ?: "UNKNOWN", monospace = true)
                    SwiFactRow("SWI Kernel Mesh", "${linux?.kernelMeshConnected?.size ?: 0} engines connected", monospace = true)
                    SwiFactRow("ALITA Hardware Probe", alita?.scopeSummary ?: "NOT_CONNECTED", monospace = true)
                    SwiFactRow("Firefly Local Router", firefly?.scopeSummary ?: "NOT_CONNECTED", monospace = true)
                    SwiFactRow("Remote JOE / AI Cloud", "NOT_CONNECTED (local scoped & on-device Assist active)", monospace = true)
                    SwiFactRow("Production Features", if (state.productionFeaturesEnabled) "TRUE (ALL ENABLED)" else "FALSE", monospace = true)
                    SwiFactRow("Camera Gate", if (state.cameraVerificationPassed) "VERIFIED (TRUE)" else "CAM_VERIFICATION_REQUIRED", monospace = true)
                    SwiFactRow("Production Auth", if (state.productionAuthorization) "YES (CAMERA VERIFIED)" else "NO (VERIFY CAMERA)", monospace = true)
                    SwiFactRow("Root Access Requested", "NO (prohibited)", monospace = true)
                    SwiFactRow("Secrets in APK", "NONE (zero API keys bundled)", monospace = true)
                }
            }

            item {
                SwiSectionCard(title = "Mandatory Kernel Invariants") {
                    SwiInvariants.MANDATORY_DISTINCTIONS.forEach { invariant ->
                        Text(
                            text = invariant,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SentinelEvidenceScreen(
    state: SwiUiState,
    onRefresh: () -> Unit,
    onCreateTestFixture: () -> Unit,
    onSimulateTamper: () -> Unit,
    onClearFixture: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val report = state.sentinelReport
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Sentinel Evidence & CEK", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SwiSectionCard(
                    title = "Sentinel Integration Boundary",
                    badge = report.integrationStatus.name
                ) {
                    SwiFactRow("External Sentinel", report.integrationStatus.name, monospace = true)
                    SwiFactRow("Local Evidence Check", report.evidenceCheckStatus.name, monospace = true)
                    SwiFactRow("Termux Package Present", if (report.termuxInstalled) "OBSERVED" else "NOT_INSTALLED", monospace = true)
                    SwiFactRow("Evidence Directory", report.evidenceDirectoryPath, monospace = true)
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("refresh_sentinel_button")
                    ) {
                        Text("Re-Verify Local Evidence (Read-Only)")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "On-Device Verification Test Fixture (app-private):",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onCreateTestFixture,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("create_evidence_fixture_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
                        ) {
                            Text("Create SHA-256")
                        }
                        OutlinedButton(
                            onClick = onSimulateTamper,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tamper_evidence_fixture_button")
                        ) {
                            Text("Tamper")
                        }
                        OutlinedButton(
                            onClick = onClearFixture,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("clear_evidence_fixture_button")
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            item {
                SwiSectionCard(title = "CEK Reconciliation (Claimed vs Established)") {
                    state.cekReconciliations.forEach { cek ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cek.claimedState, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    cek.discrepancySummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            SwiStatusBadge(cek.establishedState)
                        }
                    }
                }
            }

            item {
                SwiSectionCard(title = "Verification Limitations") {
                    report.limitations.forEach { note ->
                        Text(
                            text = "• $note",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }

            if (report.evidenceItems.isNotEmpty()) {
                items(report.evidenceItems) { item ->
                    SwiSectionCard(title = item.fileName, badge = item.state.name) {
                        SwiFactRow("Recorded SHA-256", item.recordedSha256 ?: "NONE", monospace = true)
                        SwiFactRow("Computed SHA-256", item.computedSha256 ?: "NONE", monospace = true)
                        Text(item.note, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun JoeAuthorityScreen(
    state: SwiUiState,
    onTestJoeEvaluation: (String, String, String, String, AuthoritySource, Boolean) -> Unit,
    onAuthorizeFullLocalSwi: (String, String, Boolean) -> Unit,
    onRevokeGrant: (String) -> Unit,
    onRevokeAllGrants: () -> Unit,
    onSetGovernanceMode: (AssistantGovernanceMode) -> Unit,
    onToggleAssistRedact: (Boolean) -> Unit,
    onBuildAssistRoleIntent: () -> Intent?,
    onOpenAssistantSettings: () -> Unit,
    onLaunchSystemAssistant: () -> Unit,
    onRefreshAssistant: () -> Unit,
    onTestGovernedAssistantAction: (AssistantProposedAction) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var humanIdentity by remember { mutableStateOf(state.loggedInOperator) }
    var role by remember { mutableStateOf(state.loggedInRole) }
    var action by remember { mutableStateOf("VERIFY_LOCAL_BOUNDARY") }
    var scope by remember { mutableStateOf("local:policy-test") }

    val credentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onAuthorizeFullLocalSwi(humanIdentity, role, true)
        }
    }

    val activeGrants = state.activeJoeGrants.filter {
        !it.revoked && System.currentTimeMillis() < it.expiresAtEpochMs
    }

    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "JOE Human Authority Status", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                JoeAssistantGovernanceCard(
                    state = state,
                    onSetGovernanceMode = onSetGovernanceMode,
                    onToggleRedactContent = onToggleAssistRedact,
                    onBuildAssistRoleIntent = onBuildAssistRoleIntent,
                    onOpenAssistantSettings = onOpenAssistantSettings,
                    onLaunchSystemAssistant = onLaunchSystemAssistant,
                    onRefreshAssistant = onRefreshAssistant,
                    onTestGovernedAction = onTestGovernedAssistantAction
                )
            }
            item {
                SwiSectionCard(
                    title = "Local Scoped Human Authorization",
                    badge = if (activeGrants.isNotEmpty()) "AUTHORIZED" else "NOT_AUTHORIZED"
                ) {
                    SwiFactRow("Remote JOE Server", "NOT_CONNECTED", monospace = true)
                    SwiFactRow("Production Auth", if (state.productionAuthorization) "YES" else "NO", monospace = true)
                    SwiFactRow("Active Local Grants", "${activeGrants.size} (15-min TTL, revocable)", monospace = true)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Authorize local SWI operation workflows (Diagnostic Inspection, Install, Update, Rollback) with individual bound nonces and 15-minute expiry. Uses Android lock-screen presence confirmation when a device PIN/biometric is configured.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                            @Suppress("DEPRECATION")
                            val confirmIntent = if (km?.isDeviceSecure == true) {
                                km.createConfirmDeviceCredentialIntent(
                                    "SWI JOE Human Authority",
                                    "Confirm human presence to issue scoped 15-minute local SWI operation grants."
                                )
                            } else {
                                null
                            }
                            if (confirmIntent != null) {
                                credentialLauncher.launch(confirmIntent)
                            } else {
                                onAuthorizeFullLocalSwi(humanIdentity, role, false)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("authorize_full_local_swi_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                    ) {
                        Text("Authorize Full Local SWI Operations")
                    }
                    if (activeGrants.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onRevokeAllGrants,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("revoke_all_joe_grants_button")
                        ) {
                            Text("Revoke All Active Grants (${activeGrants.size})")
                        }
                    }
                }
            }

            item {
                SwiSectionCard(title = "Interactive JOE Policy Tester", badge = "NOT_CONNECTED") {
                    Text(
                        text = "Edit fields below to test JOE binding, non-human rejection, and SWI Kernel enforcement live on device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = humanIdentity,
                        onValueChange = { humanIdentity = it },
                        label = { Text("Human Identity") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = role,
                            onValueChange = { role = it },
                            label = { Text("Role") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = action,
                            onValueChange = { action = it },
                            label = { Text("Action") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = scope,
                        onValueChange = { scope = it },
                        label = { Text("Scope") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { onTestJoeEvaluation(humanIdentity, role, action, scope, AuthoritySource.HUMAN_JOE, true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_joe_valid_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
                    ) {
                        Text("Evaluate Bound Human Request")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onTestJoeEvaluation(humanIdentity, role, action, scope, AuthoritySource.AI_RECOMMENDATION, true) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_joe_ai_reject_button")
                        ) {
                            Text("Reject AI Claim")
                        }
                        OutlinedButton(
                            onClick = { onTestJoeEvaluation(humanIdentity, role, action, scope, AuthoritySource.FIREFLY_DISCOVERY, true) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_joe_firefly_reject_button")
                        ) {
                            Text("Reject Firefly")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onTestJoeEvaluation(humanIdentity, role, action, scope, AuthoritySource.BOOT_BROADCAST, false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_joe_boot_reject_button")
                    ) {
                        Text("Reject Boot Broadcast Authority")
                    }
                }
            }

            if (state.lastKernelDecision != null && state.lastJoeGrant != null) {
                item {
                    SwiSectionCard(
                        title = "Latest Kernel Enforcement Result",
                        badge = state.lastKernelDecision.outcome.name
                    ) {
                        SwiFactRow("JOE Result", state.lastJoeGrant.result.name, monospace = true)
                        SwiFactRow("Kernel Permitted", state.lastKernelDecision.permitted.toString(), monospace = true)
                        SwiFactRow("Grant ID", state.lastJoeGrant.grantId, monospace = true)
                        SwiFactRow("Nonce", state.lastJoeGrant.nonce, monospace = true)
                        Text(
                            text = state.lastKernelDecision.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            items(state.activeJoeGrants, key = { it.grantId }) { grant ->
                val isRevokedOrExpired = grant.revoked || System.currentTimeMillis() >= grant.expiresAtEpochMs
                SwiSectionCard(
                    title = "${grant.workflow}: ${grant.componentId}",
                    badge = if (isRevokedOrExpired) "REVOKED" else grant.outcome.name
                ) {
                    SwiFactRow("Grant ID", grant.grantId, monospace = true)
                    SwiFactRow("Human / Role", "${grant.humanIdentity} (${grant.assignedRole})", monospace = true)
                    SwiFactRow("Action / Scope", "${grant.action} • ${grant.scope}", monospace = true)
                    SwiFactRow("Nonce", grant.nonce, monospace = true)
                    if (!isRevokedOrExpired) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onRevokeGrant(grant.grantId) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Revoke This Grant")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QrEnrolmentScreen(
    state: SwiUiState,
    onGenerateChallenge: () -> Unit,
    onRedeemChallenge: (QrChallenge, String?) -> Unit,
    onQrPayloadScanned: (String, String) -> Unit,
    onCancelChallenge: (String) -> Unit,
    onToggleScanner: (Boolean) -> Unit,
    onSwitchScannerMode: (ScannerCameraMode) -> Unit,
    onFaceTelemetry: (FacePresenceObservation) -> Unit,
    onConfirmSwiNose: (FacePresenceObservation, Float) -> Unit,
    onConfirmProximityTouch: (LiveProximitySnapshot, Long) -> Unit,
    onFingerprintResult: (FingerprintCheckState) -> Unit,
    onCastQr: (QrChallenge, ExternalDisplayInfo?) -> Unit,
    onStopCast: () -> Unit,
    onRefreshDisplays: () -> Unit,
    onShareQrImage: (QrChallenge) -> Unit,
    onShareQrLink: (QrChallenge) -> Unit,
    onCopyQrPayload: (QrChallenge) -> Unit,
    onPrintQr: (QrChallenge) -> Unit,
    onUpdateOperator: (String, String) -> Unit,
    onGenerate1200DpiJpg: () -> Unit,
    onShareJpg: () -> Unit,
    onSaveJpgToPictures: () -> Unit,
    onPrintJpg: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var manualPayloadInput by remember { mutableStateOf("") }
    val activeChallenge = state.qrChallenges.firstOrNull {
        it.state == com.example.swi.security.QrChallengeState.ACTIVE
    } ?: state.qrChallenges.firstOrNull()

    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "QR, Camera & 1200 DPI Proof", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SwiSectionCard(title = "QR Enrolment & Transport Boundary", badge = state.qrStatus.name) {
                    SwiFactRow("QR_LOCAL_ENGINE", state.qrStatus.name, monospace = true)
                    SwiFactRow("PRODUCTION_FEATURES", if (state.productionFeaturesEnabled) "TRUE" else "FALSE", monospace = true)
                    SwiFactRow("CAMERA_VERIFIED_GATE", if (state.cameraVerificationPassed) "PASSED" else "REQUIRED", monospace = true)
                    SwiFactRow("PRODUCTION_AUTHORIZATION", if (state.productionAuthorization) "TRUE (CAM VERIFIED)" else "FALSE (VERIFY CAM BELOW)", monospace = true)
                    if (!state.lastTransportNotice.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        SwiFactRow("Transport Status", state.lastTransportNotice, monospace = false)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onGenerateChallenge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("generate_qr_challenge_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
                    ) {
                        Text("Generate Scannable Single-Use QR Challenge")
                    }
                }
            }

            if (activeChallenge != null) {
                item {
                    ActiveQrTransportCard(
                        challenge = activeChallenge,
                        externalDisplays = state.externalDisplays,
                        castActiveDisplayName = state.castActiveDisplayName,
                        onCastQr = onCastQr,
                        onStopCast = onStopCast,
                        onRefreshDisplays = onRefreshDisplays,
                        onShareQrImage = onShareQrImage,
                        onShareQrLink = onShareQrLink,
                        onCopyQrPayload = onCopyQrPayload,
                        onPrintQr = onPrintQr
                    )
                }
            }

            item {
                CameraDualScannerCard(
                    activeMode = state.scannerMode,
                    scannerActive = state.scannerActive,
                    lastScannedQrRaw = state.lastScannedQrRaw,
                    latestFaceObservation = state.latestFaceObservation,
                    onToggleScanner = onToggleScanner,
                    onSwitchMode = onSwitchScannerMode,
                    onQrDecoded = { raw -> onQrPayloadScanned(raw, "BACK_CAM_MLKIT") },
                    onFaceTelemetry = onFaceTelemetry,
                    onConfirmSwiNose = onConfirmSwiNose
                )
            }

            item {
                SwiSectionCard(title = "Manual QR Payload Decode / Emulator Fallback") {
                    OutlinedTextField(
                        value = manualPayloadInput,
                        onValueChange = { manualPayloadInput = it },
                        label = { Text("Paste swi://enrol?... or JSON payload") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_qr_payload_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onQrPayloadScanned(manualPayloadInput, "MANUAL_URI_INPUT") },
                        enabled = manualPayloadInput.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("decode_manual_qr_button")
                    ) {
                        Text("Decode & Redeem Scanned Payload")
                    }
                }
            }

            item {
                HumanVerificationThreeFactorCard(
                    state = state,
                    onOpenFrontCamNose = {
                        onSwitchScannerMode(ScannerCameraMode.FRONT_FACE_NOSE)
                        onToggleScanner(true)
                    },
                    onConfirmProximityTouch = onConfirmProximityTouch,
                    onFingerprintResult = onFingerprintResult
                )
            }

            item {
                Binding1200DpiJpgCard(
                    state = state,
                    onUpdateOperator = onUpdateOperator,
                    onGenerate1200DpiJpg = onGenerate1200DpiJpg,
                    onShareJpg = onShareJpg,
                    onSaveJpgToPictures = onSaveJpgToPictures,
                    onPrintJpg = onPrintJpg
                )
            }

            if (state.lastQrRedemption != null) {
                item {
                    SwiSectionCard(
                        title = "Last Redemption Result",
                        badge = state.lastQrRedemption.state.name
                    ) {
                        SwiFactRow("Accepted", state.lastQrRedemption.accepted.toString(), monospace = true)
                        SwiFactRow("Requires JOE Approval", state.lastQrRedemption.requiresHumanJoeApproval.toString(), monospace = true)
                        Text(
                            text = state.lastQrRedemption.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(state.qrChallenges, key = { it.challengeId }) { challenge ->
                SwiSectionCard(title = challenge.challengeId, badge = challenge.state.name) {
                    SwiFactRow("Bound Device", challenge.targetDeviceId, monospace = true)
                    SwiFactRow("Token Prefix", "${challenge.randomToken.take(16)}...", monospace = true)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onRedeemChallenge(challenge, null) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                        ) {
                            Text("Redeem (1x)")
                        }
                        OutlinedButton(
                            onClick = { onRedeemChallenge(challenge, "UNKNOWN-OTHER-DEVICE") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Wrong Device")
                        }
                        OutlinedButton(
                            onClick = { onCancelChallenge(challenge.challengeId) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }
    }
}
