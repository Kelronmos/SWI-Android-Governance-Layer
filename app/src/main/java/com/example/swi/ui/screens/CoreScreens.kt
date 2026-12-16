package com.example.swi.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.swi.core.SwiInvariants
import com.example.swi.security.AccountabilityAcceptanceState
import com.example.swi.ui.SwiUiState
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiNavActionCard
import com.example.swi.ui.components.SwiSectionCard
import com.example.swi.ui.components.SwiStatusBadge
import com.example.swi.ui.components.SwiSubScreenTopBar
import com.example.ui.theme.SwiBlue
import com.example.ui.theme.SwiOrange

object SwiRoutes {
    const val WELCOME = "welcome"
    const val DASHBOARD = "dashboard"
    const val REGISTRY = "registry"
    const val DEVICE_INFO = "device_info"
    const val DIAGNOSTICS = "diagnostics"
    const val SECURITY_STATUS = "security_status"
    const val SENTINEL_EVIDENCE = "sentinel_evidence"
    const val JOE_AUTHORITY = "joe_authority"
    const val INSTALL_MANAGER = "install_manager"
    const val UPDATE_MANAGER = "update_manager"
    const val ROLLBACK_MANAGER = "rollback_manager"
    const val UNINSTALL_MANAGER = "uninstall_manager"
    const val QR_ENROLMENT = "qr_enrolment"
    const val AUDIT_HISTORY = "audit_history"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val MODULES_HUB = "modules_hub"
    const val NIST_EVIDENCE = "nist_evidence"
}

@Composable
fun WelcomeEnrolmentScreen(
    state: SwiUiState,
    agreementText: String,
    safeguards: List<String>,
    onAcceptAccountability: () -> Unit,
    onDeclineAccountability: () -> Unit,
    onContinueToDashboard: () -> Unit,
    onOpenQrEnrolment: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Welcome & Enrolment", onBack = onBack) }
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
                    title = "Trusts Motion / SWI Universal",
                    badge = state.accountabilityState.name
                ) {
                    Text(
                        text = "Proof Before Power: This Android client performs bounded local observations and displays real integration boundaries. No observation or boot event grants execution authority.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(10.dp))
                    SwiFactRow("Application ID", state.deviceObservation.applicationId, monospace = true)
                    SwiFactRow("Version", state.deviceObservation.appVersionName, monospace = true)
                    SwiFactRow("Pairing Authority", state.pairingAuthorityStatus.name, monospace = true)
                    SwiFactRow("Production Mode", if (state.productionFeaturesEnabled) "ENABLED (ALL FEATURES)" else "DISABLED", monospace = true)
                    SwiFactRow("Camera Gate", if (state.cameraVerificationPassed) "CAMERA_VERIFIED (TRUE)" else "CAM_VERIFICATION_REQUIRED", monospace = true)
                }
            }

            item {
                SwiSectionCard(title = "Voluntary Accountability Agreement") {
                    Text(
                        text = agreementText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    safeguards.forEach { safeguard ->
                        Text(
                            text = "• $safeguard",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onAcceptAccountability,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("accept_accountability_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                        ) {
                            Text("Accept -> Cam Verify")
                        }
                        OutlinedButton(
                            onClick = onDeclineAccountability,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("decline_accountability_button")
                        ) {
                            Text("Decline")
                        }
                    }
                    if (state.accountabilityState == AccountabilityAcceptanceState.DECLINED) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Declined: Your device remains fully under your control with no lockout or hidden surveillance.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SwiBlue
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onContinueToDashboard,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("enter_dashboard_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
                    ) {
                        Text("Open Dashboard")
                    }
                    OutlinedButton(
                        onClick = onOpenQrEnrolment,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("welcome_qr_button")
                    ) {
                        Text("QR Enrolment")
                    }
                }
            }
        }
    }
}

@Composable
fun MainDashboardScreen(
    state: SwiUiState,
    onNavigate: (String) -> Unit,
    onRunDiagnostic: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .testTag("dashboard_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SwiSectionCard(
                title = "Trusts Motion / SWI System State",
                badge = state.latestDiagnostic?.result?.name ?: "UNKNOWN"
            ) {
                Text(
                    text = "Core Principle: PROOF BEFORE POWER. External remote integrations remain NOT_CONNECTED until explicitly configured and verified.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                val activeLocalGrants = state.activeJoeGrants.count {
                    !it.revoked && System.currentTimeMillis() < it.expiresAtEpochMs
                }
                SwiFactRow("Target Host", "${state.deviceObservation.manufacturer} ${state.deviceObservation.model}", monospace = true)
                SwiFactRow("Android / ABI", "API ${state.deviceObservation.androidApi} (${state.deviceObservation.primaryAbi})", monospace = true)
                SwiFactRow("JOE Remote Authority", state.coreBoundaries.first { it.displayName == "JOE" }.status.name, monospace = true)
                SwiFactRow("Local JOE Grants", if (activeLocalGrants > 0) "$activeLocalGrants ACTIVE" else "NONE", monospace = true)
                SwiFactRow("Sentinel External", state.sentinelReport.integrationStatus.name, monospace = true)
                SwiFactRow("Production Features", if (state.productionFeaturesEnabled) "TRUE (ALL ENABLED)" else "FALSE", monospace = true)
                SwiFactRow("Camera Production Gate", if (state.cameraVerificationPassed) "VERIFIED -> TRUE" else "CAM_VERIFICATION_REQUIRED", monospace = true)
                SwiFactRow("Production Auth", if (state.productionAuthorization) "AUTHORIZED (TRUE)" else "AWAITING_CAM_VERIFICATION", monospace = true)

                if (!state.cameraVerificationPassed) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onNavigate(SwiRoutes.QR_ENROLMENT) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_cam_verify_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
                    ) {
                        Text("Verify Camera to Unlock Production")
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onRunDiagnostic,
                        enabled = !state.isDiagnosticRunning,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("run_bounded_diagnostic_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                    ) {
                        Text(if (state.isDiagnosticRunning) "Running (<9.4s)..." else "Run Diagnostic")
                    }
                    OutlinedButton(
                        onClick = { onNavigate(SwiRoutes.WELCOME) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_welcome_button")
                    ) {
                        Text("Enrolment")
                    }
                }
            }
        }

        item {
            SwiSectionCard(title = "Connected & Unconnected Integrations") {
                state.coreBoundaries.forEach { boundary ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = boundary.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = boundary.authorityScope,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        SwiStatusBadge(boundary.status)
                    }
                }
            }
        }

        item {
            Text(
                text = "Operational Modules",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item {
            SwiNavActionCard(
                title = "Boot & Runtime Diagnostics",
                subtitle = state.latestDiagnostic?.let {
                    "Last run ${it.runId}: ${it.durationMs}ms (target ${it.normalTargetMs}ms)"
                } ?: "No diagnostic run recorded in this session yet",
                statusBadge = state.latestDiagnostic?.result?.name ?: "UNKNOWN",
                icon = Icons.Default.Memory,
                testTag = "card_diagnostics",
                onClick = { onNavigate(SwiRoutes.DIAGNOSTICS) }
            )
        }

        item {
            SwiNavActionCard(
                title = "Sentinel Evidence & CEK",
                subtitle = "Read-only SHA-256 verification and external boundary inspection",
                statusBadge = state.sentinelReport.evidenceCheckStatus.name,
                icon = Icons.Default.VerifiedUser,
                testTag = "card_sentinel",
                onClick = { onNavigate(SwiRoutes.SENTINEL_EVIDENCE) }
            )
        }

        item {
            val activeGrantsCount = state.activeJoeGrants.count {
                !it.revoked && System.currentTimeMillis() < it.expiresAtEpochMs
            }
            SwiNavActionCard(
                title = "JOE Authority & Kernel",
                subtitle = if (activeGrantsCount > 0) {
                    "$activeGrantsCount active scoped local grant(s) • remote server NOT_CONNECTED"
                } else {
                    "Human authority evaluator, replay protection & invariant enforcement"
                },
                statusBadge = if (activeGrantsCount > 0) "AUTHORIZED" else "NOT_CONNECTED",
                icon = Icons.Default.Security,
                testTag = "card_joe",
                onClick = { onNavigate(SwiRoutes.JOE_AUTHORITY) }
            )
        }

        item {
            SwiNavActionCard(
                title = "Universal Component Registry",
                subtitle = "${state.registryCapabilities.size} canonical logical capabilities across 6 platform targets",
                statusBadge = "REGISTERED",
                icon = Icons.Default.Build,
                testTag = "card_registry",
                onClick = { onNavigate(SwiRoutes.REGISTRY) }
            )
        }

        item {
            SwiNavActionCard(
                title = "QR Single-Use Enrolment",
                subtitle = "5-minute TTL atomic challenge module (remote authority unconnected)",
                statusBadge = state.qrStatus.name,
                icon = Icons.Default.QrCode2,
                testTag = "card_qr",
                onClick = { onNavigate(SwiRoutes.QR_ENROLMENT) }
            )
        }

        item {
            SwiNavActionCard(
                title = "Device Information & Limitations",
                subtitle = "${state.deviceObservation.manufacturer} ${state.deviceObservation.model} • API ${state.deviceObservation.androidApi}",
                statusBadge = state.deviceObservation.checkStatus.name,
                icon = Icons.Default.CheckCircle,
                testTag = "card_device_info",
                onClick = { onNavigate(SwiRoutes.DEVICE_INFO) }
            )
        }

        item {
            SwiNavActionCard(
                title = "NIST Proof & Reproducibility",
                subtitle = state.latestNistRun?.let {
                    "11 reproducibility tests • outcome ${it.reviewOutcome.name}"
                } ?: "CSF 2.0, SP 800-53 r5.2.0, SSDF 1.1, AI RMF & SHA256SUMS",
                statusBadge = state.latestNistRun?.reviewOutcome?.name ?: "NOT_PROVEN",
                icon = Icons.Default.VerifiedUser,
                testTag = "card_nist",
                onClick = { onNavigate(SwiRoutes.NIST_EVIDENCE) }
            )
        }

        item {
            SwiNavActionCard(
                title = "All 17 SWI Screens & Lifecycle",
                subtitle = "Install, Update, Rollback, Uninstall, Security, NIST, Audit, Settings & Docs",
                statusBadge = "OPEN_HUB",
                icon = Icons.Default.Warning,
                testTag = "card_modules_hub",
                onClick = { onNavigate(SwiRoutes.MODULES_HUB) }
            )
        }
    }
}

@Composable
fun DeviceInfoScreen(
    state: SwiUiState,
    onRefresh: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val obs = state.deviceObservation
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Device Information", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SwiSectionCard(title = "Observed Android Hardware & OS", badge = obs.checkStatus.name) {
                    SwiFactRow("Manufacturer", obs.manufacturer, monospace = true)
                    SwiFactRow("Model", obs.model, monospace = true)
                    SwiFactRow("Android Release", "${obs.androidRelease} (API ${obs.androidApi})", monospace = true)
                    SwiFactRow("Supported ABIs", obs.supportedAbis.joinToString(), monospace = true)
                    SwiFactRow("Application ID", obs.applicationId, monospace = true)
                    SwiFactRow("App Version", "${obs.appVersionName} (${obs.appVersionCode})", monospace = true)
                    SwiFactRow("APK Signing SHA-256", "${obs.apkSigningSha256.take(24)}...", monospace = true)
                    SwiFactRow("Notification Perm", if (obs.notificationPermissionGranted) "GRANTED" else "DENIED", monospace = true)
                    SwiFactRow("System Notifications", if (obs.notificationsEnabledInSystem) "ENABLED" else "DISABLED", monospace = true)
                    SwiFactRow("Background Restricted", if (obs.backgroundRestricted) "YES" else "NO", monospace = true)
                    SwiFactRow("Battery Unoptimized", if (obs.ignoringBatteryOptimizations) "YES" else "NO", monospace = true)
                    SwiFactRow("Connectivity", obs.networkStateLabel, monospace = true)
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("refresh_device_info_button")
                    ) {
                        Text("Refresh Observations")
                    }
                }
            }

            item {
                SwiSectionCard(title = "Verification Limitations", badge = "UNKNOWN") {
                    obs.limitations.forEach { limitation ->
                        Text(
                            text = "• $limitation",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DiagnosticsScreen(
    state: SwiUiState,
    onRunDiagnostic: () -> Unit,
    onScheduleWorkManager: () -> Unit,
    onSimulateBootBroadcast: () -> Unit,
    onShareJson: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val record = state.latestDiagnostic
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Startup & Runtime Diagnostics", onBack = onBack) }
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
                    title = "Bounded Diagnostic Runner",
                    badge = record?.result?.name ?: "UNKNOWN"
                ) {
                    Text(
                        text = "Normal target: ${SwiInvariants.NORMAL_TARGET_MS} ms • Hard execution deadline: ${SwiInvariants.ABSOLUTE_DEADLINE_MS} ms (monotonic clock). Diagnostic PASS never grants production authorization.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    SwiFactRow("WorkManager State", state.bootWorkerState, monospace = true)
                    SwiFactRow("Persisted Runs", "${state.diagnosticHistory.size}", monospace = true)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onRunDiagnostic,
                        enabled = !state.isDiagnosticRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("diagnostics_run_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                    ) {
                        Text(if (state.isDiagnosticRunning) "Running Bounded Check..." else "Run Bounded Diagnostic Now")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onScheduleWorkManager,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("schedule_worker_button")
                        ) {
                            Text("Run Worker")
                        }
                        OutlinedButton(
                            onClick = onSimulateBootBroadcast,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("simulate_boot_receiver_button")
                        ) {
                            Text("Test BootReceiver")
                        }
                    }
                    if (record != null) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onShareJson,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("share_diagnostic_json_button")
                        ) {
                            Text("Export Diagnostic JSON")
                        }
                    }
                }
            }

            if (record != null) {
                item {
                    SwiSectionCard(title = "Latest Diagnostic Summary", badge = record.result.name) {
                        SwiFactRow("Run ID", record.runId, monospace = true)
                        SwiFactRow("Trigger", record.trigger, monospace = true)
                        SwiFactRow("Elapsed (Monotonic)", "${record.durationMs} ms", monospace = true)
                        SwiFactRow("Device Observation", record.deviceObservationStatus.name, monospace = true)
                        SwiFactRow("Sentinel Integration", record.sentinelIntegrationStatus.name, monospace = true)
                        SwiFactRow("Evidence Integrity", record.evidenceIntegrityStatus.name, monospace = true)
                        SwiFactRow("Component Registry", record.componentRegistryStatus.name, monospace = true)
                        SwiFactRow("Notification", if (record.notificationPublished) "PUBLISHED" else "UNAVAILABLE", monospace = true)
                        SwiFactRow("Authorization", record.authorization, monospace = true)
                        if (record.limitations.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("Explicit Limitations / Incomplete Checks:", style = MaterialTheme.typography.titleMedium)
                            record.limitations.forEach {
                                Text(
                                    text = "• $it",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    SwiSectionCard(title = "Stage Budget Telemetry") {
                        record.stageTimings.forEach { stage ->
                            SwiFactRow(
                                label = "${stage.stageName} (budget ${stage.targetBudgetMs}ms)",
                                value = "${stage.actualDurationMs} ms",
                                monospace = true
                            )
                        }
                    }
                }

                item {
                    SwiSectionCard(title = "State Machine Transitions (${record.stateTransitions.size})") {
                        record.stateTransitions.forEach { tr ->
                            Text(
                                text = "${tr.sourceState} -> ${tr.destinationState} [${tr.outcome}]",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${tr.transitionCondition} (t=${tr.monotonicTimestampMs}ms)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                    }
                }

                item {
                    SwiSectionCard(title = "JSON Evidence Schema (${record.schema})") {
                        Text(
                            text = record.toJsonString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                item {
                    SwiSectionCard(title = "No Session Diagnostic Yet", badge = "UNKNOWN") {
                        Text(
                            text = "Tap 'Run Bounded Diagnostic Now' to execute a bounded check or wait for a permitted BOOT_COMPLETED event.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
