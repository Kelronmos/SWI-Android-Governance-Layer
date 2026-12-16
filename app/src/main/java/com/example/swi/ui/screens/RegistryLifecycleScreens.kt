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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.swi.lifecycle.LifecycleOperationOutcome
import com.example.swi.lifecycle.UninstallOption
import com.example.swi.registry.PlatformTarget
import com.example.swi.registry.RegistryCapability
import com.example.swi.ui.SwiUiState
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiSectionCard
import com.example.swi.ui.components.SwiStatusBadge
import com.example.swi.ui.components.SwiSubScreenTopBar
import com.example.ui.theme.SwiBlue
import com.example.ui.theme.SwiOrange

import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.swi.registry.KelronmosRepoVerifier

@Composable
fun ComponentRegistryScreen(
    state: SwiUiState,
    onCheckKelronmosRepo: (String?) -> Unit,
    onOpenInstall: () -> Unit,
    onOpenUpdate: () -> Unit,
    onBack: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    if (onBack != null) BackHandler(onBack = onBack)
    var optionalToken by remember { mutableStateOf("") }

    val listContent: @Composable (PaddingValues) -> Unit = { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val repoReport = state.kelronmosRepoReport
                SwiSectionCard(
                    title = "Kelronmos GitHub Repository Check",
                    badge = repoReport?.status?.name ?: "READY"
                ) {
                    Text(
                        text = "Queries https://api.github.com for owner 'Kelronmos' and target 'SWI-UNIVERSAL-DASHBOARD'. Supply an optional PAT in memory only if inspecting private repositories.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = optionalToken,
                        onValueChange = { optionalToken = it },
                        label = { Text("Optional GitHub PAT (in-memory only)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kelronmos_optional_token_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onCheckKelronmosRepo(optionalToken.ifBlank { null }) },
                        enabled = !state.isCheckingKelronmosRepo,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("check_kelronmos_repo_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
                    ) {
                        Text(if (state.isCheckingKelronmosRepo) "Checking GitHub API..." else "Check Kelronmos Repo Live")
                    }
                    if (repoReport != null) {
                        Spacer(Modifier.height(8.dp))
                        SwiFactRow("Target Dashboard Repo", repoReport.dashboardRepoStatus, monospace = true)
                        SwiFactRow("HTTP Status / Latency", "${repoReport.dashboardRepoHttpCode ?: "?"} / ${repoReport.latencyMs}ms", monospace = true)
                        SwiFactRow("Observed Public/Owned", "${repoReport.repositories.size} repo(s)", monospace = true)
                        Text(
                            text = repoReport.summaryNote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        repoReport.repositories.take(8).forEach { repo ->
                            SwiFactRow(
                                label = "${repo.name} (${repo.defaultBranch})",
                                value = "${repo.primaryLanguage} • ${if (repo.isPrivate) "PRIVATE" else "PUBLIC"}",
                                monospace = true
                            )
                        }
                    } else {
                        Spacer(Modifier.height(8.dp))
                        SwiFactRow(
                            "Catalog Reference",
                            "${KelronmosRepoVerifier.KNOWN_KELRONMOS_SWI_REPOS.size} Kelronmos SWI repos indexed",
                            monospace = true
                        )
                    }
                }
            }

            item {
                SwiSectionCard(title = "Universal Registry (ONE_CAPABILITY = ONE_IDENTITY)") {
                    Text(
                        text = "Platform installers (APK, MSIX, DEB, AppImage, PKG, IPA) are descriptors of one canonical logical component—never duplicate logical tools.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenInstall,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                        ) {
                            Text("Install Manager")
                        }
                        OutlinedButton(
                            onClick = onOpenUpdate,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Update Manager")
                        }
                    }
                }
            }

            items(state.registryCapabilities, key = { it.canonicalId }) { cap ->
                SwiSectionCard(title = cap.displayName, badge = cap.registryState.name) {
                    SwiFactRow("Canonical ID", cap.canonicalId, monospace = true)
                    SwiFactRow("Lifecycle", cap.lifecycleState.name, monospace = true)
                    SwiFactRow("Version", "${cap.version} (${cap.releaseChannel})", monospace = true)
                    SwiFactRow("Source Owner", cap.sourceOwner)
                    SwiFactRow("Provenance", cap.provenance)
                    Spacer(Modifier.height(6.dp))
                    Text("Platform Packages:", style = MaterialTheme.typography.titleMedium)
                    cap.platformPackages.forEach { pkg ->
                        SwiFactRow(
                            label = "${pkg.platform.displayName} (${pkg.packageFormat})",
                            value = pkg.signatureStatus.name,
                            monospace = true
                        )
                    }
                }
            }

            item {
                SwiSectionCard(title = "Cross-Platform Adapter Boundaries") {
                    state.platformAdapters.forEach { adapter ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${adapter.target.displayName} (${adapter.supportedFormats.joinToString()})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    adapter.privilegeBoundary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            SwiStatusBadge(adapter.connectionStatus)
                        }
                    }
                }
            }
        }
    }

    if (onBack != null) {
        Scaffold(
            topBar = { SwiSubScreenTopBar(title = "Component Registry", onBack = onBack) },
            content = listContent
        )
    } else {
        listContent(contentPadding)
    }
}

@Composable
fun InstallManagerScreen(
    state: SwiUiState,
    onEvaluateInstall: (String, PlatformTarget) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Installation Manager", onBack = onBack) }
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
                    title = "13-Step Controlled Install Gate",
                    badge = if (state.productionAuthorization) "AUTHORIZED" else "CAM_VERIFICATION_REQUIRED"
                ) {
                    Text(
                        text = "No installation proceeds without signed manifest verification, SHA-256 check, compatibility verification, and an active JOE authorization grant.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onEvaluateInstall("org.swi.sentinel", PlatformTarget.ANDROID) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("eval_install_android_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                        ) {
                            Text("Evaluate Android")
                        }
                        OutlinedButton(
                            onClick = { onEvaluateInstall("org.swi.universal.dashboard", PlatformTarget.WINDOWS) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("eval_install_windows_button")
                        ) {
                            Text("Evaluate Windows")
                        }
                    }
                }
            }

            state.lastInstallOutcome?.let { outcome ->
                item { LifecycleOutcomeCard("Installation Evaluation", outcome) }
            }
        }
    }
}

@Composable
fun UpdateManagerScreen(
    state: SwiUiState,
    onEvaluateUpdate: (RegistryCapability, String, Int) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val primaryCap = state.registryCapabilities.first()
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Update Manager", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SwiSectionCard(title = "Controlled Update Verification", badge = primaryCap.lifecycleState.name) {
                    SwiFactRow("Current Component", primaryCap.canonicalId, monospace = true)
                    SwiFactRow("Installed Version", "${primaryCap.version} (code ${primaryCap.versionCode})", monospace = true)
                    SwiFactRow("Update Policy", primaryCap.updatePolicy)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onEvaluateUpdate(primaryCap, "0.3.0", 3) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("eval_update_forward_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
                        ) {
                            Text("Check 0.3.0 Upgrade")
                        }
                        OutlinedButton(
                            onClick = { onEvaluateUpdate(primaryCap, "0.1.0", 1) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("eval_update_downgrade_button")
                        ) {
                            Text("Test Downgrade Block")
                        }
                    }
                }
            }

            state.lastUpdateOutcome?.let { outcome ->
                item { LifecycleOutcomeCard("Update Evaluation", outcome) }
            }
        }
    }
}

@Composable
fun RollbackManagerScreen(
    state: SwiUiState,
    onEvaluateRollback: (RegistryCapability) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val primaryCap = state.registryCapabilities.first()
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Rollback Manager", onBack = onBack) }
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
                    title = "Trusted Rollback Snapshot",
                    badge = if (state.productionAuthorization) "PRODUCTION_ACTIVE" else "CAM_VERIFICATION_REQUIRED"
                ) {
                    SwiFactRow("Target Component", primaryCap.canonicalId, monospace = true)
                    SwiFactRow("Prior Trusted Version", primaryCap.priorTrustedVersion ?: "NONE", monospace = true)
                    SwiFactRow("Prior Digest", primaryCap.priorTrustedSha256 ?: "UNKNOWN (not cached)", monospace = true)
                    Text(
                        text = primaryCap.rollbackInstructions,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onEvaluateRollback(primaryCap) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("eval_rollback_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                    ) {
                        Text("Evaluate Rollback Eligibility")
                    }
                }
            }

            state.lastRollbackOutcome?.let { outcome ->
                item { LifecycleOutcomeCard("Rollback Evaluation", outcome) }
            }
        }
    }
}

@Composable
fun UninstallManagerScreen(
    state: SwiUiState,
    onSelectOption: (UninstallOption, String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "Uninstall & Removal Manager", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SwiSectionCard(title = "User Control Guarantee") {
                    Text(
                        text = "SWI preserves your ability to control, disable boot integration, or uninstall at any time. No user data is deleted silently.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.lastUninstallNotice != null) {
                item {
                    SwiSectionCard(title = "Action Outcome", badge = "OBSERVED") {
                        Text(
                            text = state.lastUninstallNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            items(UninstallOption.entries) { option ->
                SwiSectionCard(title = option.label) {
                    Text(
                        text = option.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { onSelectOption(option, "org.swi.sentinel") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("uninstall_option_${option.name.lowercase()}")
                    ) {
                        Text(option.label)
                    }
                }
            }
        }
    }
}

@Composable
private fun LifecycleOutcomeCard(
    title: String,
    outcome: LifecycleOperationOutcome
) {
    SwiSectionCard(title = title, badge = outcome.outcome.name) {
        Text(
            text = outcome.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        outcome.steps.forEach { step ->
            SwiFactRow(
                label = "${step.stepNumber}. ${step.title}",
                value = if (step.passed) "PASS — ${step.detail}" else "BLOCKED — ${step.detail}"
            )
        }
    }
}
