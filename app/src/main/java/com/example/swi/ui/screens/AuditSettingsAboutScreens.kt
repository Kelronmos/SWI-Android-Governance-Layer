package com.example.swi.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.swi.ui.SwiUiState
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiNavActionCard
import com.example.swi.ui.components.SwiSectionCard
import com.example.swi.ui.components.SwiStatusBadge
import com.example.swi.ui.components.SwiSubScreenTopBar
import com.example.ui.theme.SwiOrange
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ModulesHubScreen(
    state: SwiUiState,
    onNavigate: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "All SWI Modules & Screens",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Every card opens an implemented operational or inspection screen.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            SwiNavActionCard("1. Welcome & Enrolment", "Voluntary accountability contract & enrolment status", state.accountabilityState.name, Icons.Default.VerifiedUser, "hub_welcome", { onNavigate(SwiRoutes.WELCOME) })
        }
        item {
            SwiNavActionCard("3. Component Registry", "Canonical IDs & 6 cross-platform adapter contracts", "REGISTERED", Icons.Default.Memory, "hub_registry", { onNavigate(SwiRoutes.REGISTRY) })
        }
        item {
            SwiNavActionCard("4. Device Information", "SM-A127F / Android 13 metadata & verification limits", state.deviceObservation.checkStatus.name, Icons.Default.Info, "hub_device", { onNavigate(SwiRoutes.DEVICE_INFO) })
        }
        item {
            SwiNavActionCard("5. Boot & Runtime Diagnostics", "4.7s target / 9.4s hard deadline & state machine", state.latestDiagnostic?.result?.name ?: "UNKNOWN", Icons.Default.Memory, "hub_diagnostics", { onNavigate(SwiRoutes.DIAGNOSTICS) })
        }
        item {
            SwiNavActionCard(
                "6. Security Status",
                "Kernel invariants, ALITA/Firefly/AI boundaries",
                if (state.productionAuthorization) "AUTHORIZED" else "CAM_VERIFICATION_REQUIRED",
                Icons.Default.Security,
                "hub_security",
                { onNavigate(SwiRoutes.SECURITY_STATUS) }
            )
        }
        item {
            SwiNavActionCard("7. Sentinel Evidence", "Local SHA-256 chain check & CEK reconciliation", state.sentinelReport.evidenceCheckStatus.name, Icons.Default.VerifiedUser, "hub_sentinel", { onNavigate(SwiRoutes.SENTINEL_EVIDENCE) })
        }
        item {
            SwiNavActionCard("8. JOE Authority & Assistant", "Human grants, Device Assistant governance, nonce & replay checks", "CONNECTED", Icons.Default.Security, "hub_joe", { onNavigate(SwiRoutes.JOE_AUTHORITY) })
        }
        item {
            SwiNavActionCard("9. Installation Manager", "13-step controlled verification & JOE gate", "HOLD", Icons.Default.Download, "hub_install", { onNavigate(SwiRoutes.INSTALL_MANAGER) })
        }
        item {
            SwiNavActionCard("10. Update Manager", "Manifest diff, downgrade prevention & integrity", "HOLD", Icons.Default.SystemUpdate, "hub_update", { onNavigate(SwiRoutes.UPDATE_MANAGER) })
        }
        item {
            SwiNavActionCard("11. Rollback Manager", "Prior trusted version check without silent data loss", "HOLD", Icons.Default.Restore, "hub_rollback", { onNavigate(SwiRoutes.ROLLBACK_MANAGER) })
        }
        item {
            SwiNavActionCard("12. Uninstall Manager", "5 explicit user-controlled removal options", "AVAILABLE", Icons.Default.DeleteOutline, "hub_uninstall", { onNavigate(SwiRoutes.UNINSTALL_MANAGER) })
        }
        item {
            SwiNavActionCard("13. QR, Camera & 1200 DPI Proof", "Back Cam QR, Front Cam SWI Nose, Cast/Share/Print & 1200 DPI JPG", state.qrStatus.name, Icons.Default.QrCode2, "hub_qr", { onNavigate(SwiRoutes.QR_ENROLMENT) })
        }
        item {
            SwiNavActionCard("14. Audit History", "${state.auditEntries.size} local chronological audit entries", "OBSERVED", Icons.Default.History, "hub_audit", { onNavigate(SwiRoutes.AUDIT_HISTORY) })
        }
        item {
            SwiNavActionCard("15. Settings", "Boot receiver toggle & Android 13 notification permissions", if (state.bootDiagnosticsEnabled) "ENABLED" else "DISABLED", Icons.Default.Settings, "hub_settings", { onNavigate(SwiRoutes.SETTINGS) })
        }
        item {
            SwiNavActionCard("16. About & Documentation", "Implemented vs planned inventory & recovery guide", "v0.2.0", Icons.AutoMirrored.Filled.HelpOutline, "hub_about", { onNavigate(SwiRoutes.ABOUT) })
        }
        item {
            SwiNavActionCard("17. NIST Proof Framework", "Versioned NIST register, 11 repro checks & SHA256SUMS", state.latestNistRun?.reviewOutcome?.name ?: "NOT_PROVEN", Icons.Default.VerifiedUser, "hub_nist", { onNavigate(SwiRoutes.NIST_EVIDENCE) })
        }
    }
}

@Composable
fun AuditHistoryScreen(
    state: SwiUiState,
    onClearAudit: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Audit History", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                SwiSectionCard(title = "Local Audit Trail (${state.auditEntries.size})") {
                    Text(
                        text = "Note: A local audit store is an operational record and is not cryptographic proof against a privileged attacker who controls the device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onClearAudit,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Local Audit Log")
                    }
                }
            }

            if (state.auditEntries.isEmpty()) {
                item {
                    SwiSectionCard(title = "No Audit Entries", badge = "OBSERVED") {
                        Text(
                            text = "Run a bounded diagnostic, evaluate JOE policy, or generate a QR challenge to record local events.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(state.auditEntries, key = { it.entryId }) { entry ->
                    SwiSectionCard(title = entry.category, badge = entry.outcome) {
                        SwiFactRow("Entry ID", entry.entryId, monospace = true)
                        SwiFactRow("Timestamp", formatter.format(Date(entry.timestampEpochMs)), monospace = true)
                        Text(
                            text = entry.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    state: SwiUiState,
    onToggleBootDiagnostics: (Boolean) -> Unit,
    onRefreshPermissions: () -> Unit,
    onOpenChannelSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenUninstall: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Settings", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SwiSectionCard(title = "Startup Diagnostic Integration") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Run bounded check on BOOT_COMPLETED",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = state.bootDiagnosticsEnabled,
                            onCheckedChange = onToggleBootDiagnostics,
                            modifier = Modifier.testTag("boot_diagnostics_switch")
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Never blocks Android/Samsung startup and never auto-launches the dashboard.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Android App & Battery Settings")
                    }
                }
            }

            item {
                SwiSectionCard(
                    title = "Android 13+ Notification Reliability",
                    badge = if (state.deviceObservation.notificationPermissionGranted && state.deviceObservation.notificationsEnabledInSystem) {
                        "VERIFIED"
                    } else {
                        "DEGRADED"
                    }
                ) {
                    SwiFactRow("POST_NOTIFICATIONS", if (state.deviceObservation.notificationPermissionGranted) "GRANTED" else "DENIED", monospace = true)
                    SwiFactRow("System Channel Enabled", if (state.deviceObservation.notificationsEnabledInSystem) "YES" else "NO", monospace = true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !state.deviceObservation.notificationPermissionGranted) {
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("request_notification_permission_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                        ) {
                            Text("Request Notification Permission")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenChannelSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Notification Channel Settings")
                    }
                }
            }

            item {
                SwiSectionCard(title = "Control & Removal") {
                    OutlinedButton(
                        onClick = onOpenUninstall,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Uninstall Manager")
                    }
                }
            }
        }
    }
}

@Composable
fun AboutDocumentationScreen(
    state: SwiUiState,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "About & Documentation", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SwiSectionCard(title = "SWI Universal Dashboard (v0.2.0)", badge = "PROTOTYPE") {
                    SwiFactRow("Application ID", state.deviceObservation.applicationId, monospace = true)
                    SwiFactRow("Target Hardware", "Samsung SM-A127F (Android 13, arm64-v8a)")
                    SwiFactRow("Authority Model", "SWI Kernel + JOE")
                    SwiFactRow("Observation Model", "Sentinel + Firefly")
                    SwiFactRow("Core Principle", "PROOF BEFORE POWER")
                }
            }

            item {
                SwiSectionCard(title = "Implemented vs Planned Boundaries") {
                    val rows = listOf(
                        "Boot Receiver & Bounded Coordinator (4.7s/9.4s)" to "VERIFIED",
                        "Typed Boot State Machine" to "VERIFIED",
                        "Consolidated Low-Interruption Notification" to "VERIFIED",
                        "Local SHA-256 Evidence Verifier (Read-Only)" to "VERIFIED",
                        "In-Process SWI Kernel & JOE Policy Engine" to "VERIFIED",
                        "Canonical Multi-Platform Registry Schema" to "VERIFIED",
                        "CameraX Dual Scanner (Back QR + Front SWI Nose)" to "VERIFIED",
                        "1200 DPI Binding JPG + 3-Factor Human Proof" to "VERIFIED",
                        "QR Cast / FileProvider Share / PrintHelper" to "VERIFIED",
                        "JOE On-Device Assistant API Governor" to "VERIFIED",
                        "ALITA AndroidKeyStore & Linux uname Probes" to "VERIFIED",
                        "Firefly Local Display/Network/Share Router" to "VERIFIED",
                        "SWI NIST Proof & Reproducibility Framework" to "VERIFIED",
                        "Remote JOE Authority Server" to "NOT_CONNECTED",
                        "External Sentinel Termux IPC" to "NOT_CONNECTED",
                        "OS Kernel Root Driver / External HSM" to "NOT_CONNECTED",
                        "Remote Windows/Linux/macOS/iOS Agents" to "NOT_CONNECTED",
                        "AI Studio / Gemini Provider" to "NOT_CONNECTED"
                    )
                    rows.forEach { (feature, status) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = feature,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            SwiStatusBadge(status)
                        }
                    }
                }
            }

            item {
                SwiSectionCard(title = "Recovery Guide") {
                    Text(
                        text = "1. If startup notifications report DEGRADED or UNKNOWN, open Diagnostics to inspect the exact failed or incomplete stage.\n" +
                            "2. To disable startup checks without uninstalling, toggle off Boot Diagnostics in Settings or choose 'Remove boot integration' in Uninstall Manager.\n" +
                            "3. To remove SWI Universal completely, use Android Settings -> Apps -> SWI Universal -> Uninstall.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
