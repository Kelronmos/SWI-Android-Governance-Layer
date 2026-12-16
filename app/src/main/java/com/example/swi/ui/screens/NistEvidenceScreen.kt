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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.swi.nist.PublicationStatus
import com.example.swi.ui.SwiUiState
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiSectionCard
import com.example.swi.ui.components.SwiStatusBadge
import com.example.swi.ui.components.SwiSubScreenTopBar
import com.example.ui.theme.SwiBlue
import com.example.ui.theme.SwiOrange

@Composable
fun NistEvidenceScreen(
    state: SwiUiState,
    onRunNistPackage: () -> Unit,
    onShareNistManifest: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val nist = state.latestNistRun

    Scaffold(
        topBar = { SwiSubScreenTopBar(title = "NIST Proof & Reproducibility", onBack = onBack) }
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
                    title = "Independent Review Boundary",
                    badge = nist?.reviewOutcome?.name ?: "NOT_PROVEN"
                ) {
                    Text(
                        text = "Evidence must establish the claim. A NIST mapping is NOT NIST certification, and local test passes never establish remote authorization. Remote components remain NOT_OBSERVABLE / NOT_TESTED.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRunNistPackage,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("run_nist_repro_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                    ) {
                        Text("Run 11 Reproducibility Tests & Freeze 10 Artifacts")
                    }
                    if (nist != null) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onShareNistManifest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("share_nist_manifest_button")
                        ) {
                            Text("Share SHA256SUMS.txt Manifest")
                        }
                        Spacer(Modifier.height(8.dp))
                        SwiFactRow("Generated (UTC)", nist.generatedAtIso, monospace = true)
                        SwiFactRow("Review Outcome", nist.reviewOutcome.name, monospace = true)
                        SwiFactRow("Output Directory", nist.outputDirectoryPath, monospace = true)
                    }
                }
            }

            if (nist != null) {
                item {
                    SwiSectionCard(title = "December 2026 NIST Standards Register (${nist.standards.size})") {
                        nist.standards.forEach { std ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(std.reference, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${std.versionStatus} — ${std.reviewerNote}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                SwiStatusBadge(
                                    if (std.publicationStatus == PublicationStatus.DRAFT) "DRAFT" else "FINAL"
                                )
                            }
                        }
                    }
                }

                item {
                    SwiSectionCard(title = "Reproducibility & Adversarial Matrix (${nist.testMatrix.size})") {
                        nist.testMatrix.forEach { tc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${tc.testId}: ${tc.title}", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        tc.observedOutput,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                SwiStatusBadge(tc.state.name)
                            }
                        }
                    }
                }

                item {
                    SwiSectionCard(title = "Failure & Unobservable Register (${nist.failures.size})") {
                        nist.failures.forEach { f ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${f.failureId} • ${f.component}", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        f.summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                SwiStatusBadge(f.state.name)
                            }
                        }
                    }
                }

                items(nist.artifacts, key = { it.fileName }) { art ->
                    SwiSectionCard(title = art.fileName, badge = "${art.byteSize} B") {
                        SwiFactRow("SHA-256", art.sha256, monospace = true)
                        SwiFactRow("Path", art.path, monospace = true)
                    }
                }
            } else {
                item {
                    SwiSectionCard(title = "Package Not Frozen Yet", badge = "NOT_TESTED") {
                        Text(
                            text = "Tap the button above to run all 11 deterministic and adversarial tests, audit claims vs proof, and write all 10 SHA-256 verified NIST evidence artifacts.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
