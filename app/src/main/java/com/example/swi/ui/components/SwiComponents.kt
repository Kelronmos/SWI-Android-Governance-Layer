package com.example.swi.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.swi.core.AuthorityOutcome
import com.example.swi.core.CheckStatus
import com.example.swi.core.DiagnosticOutcome
import com.example.swi.core.EvidenceState
import com.example.swi.core.IntegrationStatus
import com.example.swi.registry.RegistryState
import com.example.ui.theme.StatusDegradedAmber
import com.example.ui.theme.StatusFailedRed
import com.example.ui.theme.StatusNotConnectedBlue
import com.example.ui.theme.StatusUnknownSlate
import com.example.ui.theme.StatusVerifiedGreen
import com.example.ui.theme.SwiOrange

/**
 * Resolves status colors strictly so UNKNOWN / NOT_CONNECTED / NOT_IMPLEMENTED
 * NEVER appear as green success indicators.
 */
fun statusColorFor(label: String): Color = when (label.uppercase()) {
    "READY", "PASS", "VERIFIED", "PERMIT", "CONNECTED", "AUTHORIZED", "INSTALLED", "PROVEN", "FINAL" -> StatusVerifiedGreen
    "DEGRADED", "HOLD", "PENDING", "VERIFICATION_PENDING", "UPDATE_AVAILABLE", "DRAFT", "NOT_PROVEN" -> StatusDegradedAmber
    "NOT_CONNECTED", "NOT_IMPLEMENTED", "UNSUPPORTED", "NOT_OBSERVABLE", "NOT_TESTED" -> StatusNotConnectedBlue
    "FAIL", "FAILED", "REFUSE", "ERROR", "REVOKED", "INCOMPATIBLE", "NOT_AUTHORIZED" -> StatusFailedRed
    else -> StatusUnknownSlate
}

@Composable
fun SwiStatusBadge(
    status: String,
    modifier: Modifier = Modifier
) {
    val color = statusColorFor(status)
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = status,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SwiStatusBadge(outcome: DiagnosticOutcome, modifier: Modifier = Modifier) =
    SwiStatusBadge(outcome.name, modifier)

@Composable
fun SwiStatusBadge(status: CheckStatus, modifier: Modifier = Modifier) =
    SwiStatusBadge(status.name, modifier)

@Composable
fun SwiStatusBadge(status: IntegrationStatus, modifier: Modifier = Modifier) =
    SwiStatusBadge(status.name, modifier)

@Composable
fun SwiStatusBadge(state: EvidenceState, modifier: Modifier = Modifier) =
    SwiStatusBadge(state.name, modifier)

@Composable
fun SwiStatusBadge(state: RegistryState, modifier: Modifier = Modifier) =
    SwiStatusBadge(state.name, modifier)

@Composable
fun SwiStatusBadge(outcome: AuthorityOutcome, modifier: Modifier = Modifier) =
    SwiStatusBadge(outcome.name, modifier)

@Composable
fun SwiSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    SwiStatusBadge(status = badge)
                }
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
fun SwiFactRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = if (monospace) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f)
        )
    }
}

@Composable
fun SwiNavActionCard(
    title: String,
    subtitle: String,
    statusBadge: String,
    icon: ImageVector,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(testTag),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        SwiOrange.copy(alpha = 0.14f),
                        RoundedCornerShape(10.dp)
                    )
                    .border(1.dp, SwiOrange.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = SwiOrange,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                SwiStatusBadge(status = statusBadge)
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwiSubScreenTopBar(
    title: String,
    onBack: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back"
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground
        )
    )
}
