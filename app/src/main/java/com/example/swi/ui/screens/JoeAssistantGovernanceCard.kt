package com.example.swi.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.swi.security.AssistantGovernanceMode
import com.example.swi.security.AssistantProposedAction
import com.example.swi.ui.SwiUiState
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiSectionCard
import com.example.swi.ui.components.SwiStatusBadge
import com.example.ui.theme.SwiBlue
import com.example.ui.theme.SwiOrange

@Composable
fun JoeAssistantGovernanceCard(
    state: SwiUiState,
    onSetGovernanceMode: (AssistantGovernanceMode) -> Unit,
    onToggleRedactContent: (Boolean) -> Unit,
    onBuildAssistRoleIntent: () -> Intent?,
    onOpenAssistantSettings: () -> Unit,
    onLaunchSystemAssistant: () -> Unit,
    onRefreshAssistant: () -> Unit,
    onTestGovernedAction: (AssistantProposedAction) -> Unit
) {
    val context = LocalContext.current
    val status = state.deviceAssistantStatus
    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _: androidx.activity.result.ActivityResult ->
        onRefreshAssistant()
    }

    SwiSectionCard(
        title = "Device Assistant On-Device API Governance",
        badge = status?.governanceMode?.name ?: "STRICT_JOE_GATED"
    ) {
        Text(
            text = "Connects JOE + SWI Kernel to Android's on-device Assist API (RoleManager.ROLE_ASSISTANT, ACTION_ASSIST, & AssistContent). Assistant recommendations or OS voice triggers can never bypass JOE human grants.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        SwiFactRow("Resolved Assistant", status?.resolvedAssistLabel ?: "UNKNOWN", monospace = true)
        SwiFactRow("Assist Package", status?.resolvedAssistPackage ?: "UNKNOWN", monospace = true)
        SwiFactRow(
            "SWI Assistant Role",
            when {
                status == null -> "UNKNOWN"
                status.swiHoldsAssistantRole -> "HELD_BY_SWI"
                status.assistantRoleAvailable -> "AVAILABLE_NOT_HELD"
                else -> "UNAVAILABLE_ON_HOST"
            },
            monospace = true
        )
        SwiFactRow(
            "Voice Command API",
            if (status?.voiceCommandAvailable == true) "AVAILABLE" else "UNAVAILABLE",
            monospace = true
        )

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Redact private tokens from AssistContent",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = status?.redactSensitiveAssistContent ?: true,
                onCheckedChange = onToggleRedactContent,
                modifier = Modifier.testTag("assist_redact_switch")
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "JOE Governance Mode:",
            style = MaterialTheme.typography.labelLarge
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val currentMode = status?.governanceMode ?: AssistantGovernanceMode.STRICT_JOE_GATED
            Button(
                onClick = { onSetGovernanceMode(AssistantGovernanceMode.STRICT_JOE_GATED) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_strict_joe_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (currentMode == AssistantGovernanceMode.STRICT_JOE_GATED) SwiOrange else SwiBlue
                )
            ) {
                Text("JOE Gated")
            }
            OutlinedButton(
                onClick = { onSetGovernanceMode(AssistantGovernanceMode.READ_ONLY_OBSERVE) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_read_only_button")
            ) {
                Text("Read-Only")
            }
            OutlinedButton(
                onClick = { onSetGovernanceMode(AssistantGovernanceMode.QUARANTINED_BLOCK_ALL) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_quarantine_button")
            ) {
                Text("Quarantine")
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    val intent = onBuildAssistRoleIntent()
                    if (intent != null) {
                        runCatching { roleLauncher.launch(intent) }
                            .onFailure { onOpenAssistantSettings() }
                    } else {
                        onOpenAssistantSettings()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("bind_assistant_role_button"),
                colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
            ) {
                Icon(Icons.Default.GppGood, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("Bind Assist Role")
            }
            Button(
                onClick = onLaunchSystemAssistant,
                modifier = Modifier
                    .weight(1f)
                    .testTag("launch_device_assistant_button"),
                colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
            ) {
                Icon(Icons.Default.Assistant, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("Invoke Assist")
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onTestGovernedAction(AssistantProposedAction.READ_DIAGNOSTIC_SUMMARY) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("test_assist_read_button")
            ) {
                Text("Test Safe Read")
            }
            OutlinedButton(
                onClick = { onTestGovernedAction(AssistantProposedAction.EXECUTE_INSTALL) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("test_assist_install_button")
            ) {
                Text("Govern Install")
            }
            OutlinedButton(
                onClick = { onTestGovernedAction(AssistantProposedAction.BYPASS_JOE_AUTHORITY) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("test_assist_bypass_button")
            ) {
                Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Refuse Bypass")
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onOpenAssistantSettings,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text("Open Android Default Digital Assistant Settings")
        }

        if (state.governedAssistantEvents.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Recent Governed Assistant Decisions (${state.governedAssistantEvents.size})",
                style = MaterialTheme.typography.titleMedium
            )
            state.governedAssistantEvents.take(4).forEach { ev ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${ev.mappedAction.actionName} (${ev.sourcePackage})",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = ev.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SwiStatusBadge(ev.outcome)
                }
            }
        }
    }
}
