package com.example.swi.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.swi.security.ExternalDisplayInfo
import com.example.swi.security.FingerprintCheckState
import com.example.swi.security.FingerprintHumanVerifier
import com.example.swi.security.LiveProximitySnapshot
import com.example.swi.security.ProximitySensorMonitor
import com.example.swi.security.QrChallenge
import com.example.swi.security.QrCodeBitmapGenerator
import com.example.swi.security.QrEnrolmentModule
import com.example.swi.ui.SwiUiState
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiSectionCard
import com.example.ui.theme.SwiBlue
import com.example.ui.theme.SwiOrange
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ActiveQrTransportCard(
    challenge: QrChallenge,
    externalDisplays: List<ExternalDisplayInfo>,
    castActiveDisplayName: String?,
    onCastQr: (QrChallenge, ExternalDisplayInfo?) -> Unit,
    onStopCast: () -> Unit,
    onRefreshDisplays: () -> Unit,
    onShareQrImage: (QrChallenge) -> Unit,
    onShareQrLink: (QrChallenge) -> Unit,
    onCopyQrPayload: (QrChallenge) -> Unit,
    onPrintQr: (QrChallenge) -> Unit
) {
    val payload = remember(challenge.challengeId, challenge.randomToken) {
        QrEnrolmentModule.encodePayload(challenge)
    }
    val qrBitmap = remember(payload) {
        QrCodeBitmapGenerator.generateQrMatrixBitmap(payload, sizePx = 520)
    }

    SwiSectionCard(
        title = "Active QR Code (${challenge.challengeId})",
        badge = challenge.state.name
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = qrBitmap.asImageBitmap(),
                contentDescription = "Scannable SWI Enrolment QR for ${challenge.challengeId}",
                modifier = Modifier
                    .size(210.dp)
                    .testTag("active_qr_bitmap_image")
            )
        }
        Spacer(Modifier.height(10.dp))
        SwiFactRow("Bound Device", challenge.targetDeviceId, monospace = true)
        SwiFactRow("Payload URI", "${payload.take(40)}...", monospace = true)
        SwiFactRow(
            "External Displays",
            if (externalDisplays.isEmpty()) "0 attached (tap Cast to open Wireless Display)"
            else externalDisplays.joinToString { "${it.name} (#${it.displayId})" },
            monospace = true
        )
        if (castActiveDisplayName != null) {
            SwiFactRow("Active Cast", "PROJECTING ON $castActiveDisplayName", monospace = true)
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onCastQr(challenge, null) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("cast_qr_button"),
                colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
            ) {
                Icon(Icons.Default.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(if (externalDisplays.isEmpty()) "Cast / Display" else "Cast Screen")
            }
            Button(
                onClick = { onShareQrImage(challenge) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("share_qr_image_button"),
                colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Share QR")
            }
            OutlinedButton(
                onClick = { onPrintQr(challenge) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("print_qr_button")
            ) {
                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Print")
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onShareQrLink(challenge) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("share_qr_link_button")
            ) {
                Text("Share Link")
            }
            OutlinedButton(
                onClick = { onCopyQrPayload(challenge) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("copy_qr_payload_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Copy URI")
            }
            OutlinedButton(
                onClick = if (castActiveDisplayName != null) onStopCast else onRefreshDisplays,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (castActiveDisplayName != null) "Stop Cast" else "Scan Displays")
            }
        }
    }
}

@Composable
fun HumanVerificationThreeFactorCard(
    state: SwiUiState,
    onOpenFrontCamNose: () -> Unit,
    onConfirmProximityTouch: (LiveProximitySnapshot, Long) -> Unit,
    onFingerprintResult: (FingerprintCheckState) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()

    val monitor = remember(context) { ProximitySensorMonitor(context) }
    var proximitySnapshot by remember { mutableStateOf(monitor.initialSnapshot()) }
    DisposableEffect(monitor) {
        monitor.start { snap -> proximitySnapshot = snap }
        onDispose { monitor.stop() }
    }

    var holdProgress by remember { mutableFloatStateOf(0f) }
    var isHoldingTouch by remember { mutableStateOf(false) }

    val hv = state.humanVerification
    val (bioStatusLabel, _) = remember(context) { FingerprintHumanVerifier.probeStatus(context) }

    SwiSectionCard(
        title = "Human Presence Proof (SWI Nose • Proximity Touch • Fingerprint)",
        badge = hv.summaryBadge()
    ) {
        Text(
            text = "Verify physical human presence locally on device using 3 hardware factors before binding into the 1200 DPI machine proof JPG.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))

        // Factor 1: SWI NOSE
        SwiFactRow("1. SWI Nose (Front Cam)", if (hv.nose.verified) "VERIFIED" else "PENDING", monospace = true)
        Text(
            text = hv.nose.detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = onOpenFrontCamNose,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("human_proof_swi_nose_button")
        ) {
            Text(if (hv.nose.verified) "Re-Verify SWI Nose (Front Camera)" else "Open Front Cam for SWI Nose")
        }

        Spacer(Modifier.height(12.dp))

        // Factor 2: PROXIMITY TOUCH
        SwiFactRow("2. Proximity Touch", if (hv.proximityTouch.verified) "VERIFIED" else "PENDING", monospace = true)
        SwiFactRow(
            "Proximity Sensor",
            if (proximitySnapshot.sensorAvailable) {
                "${proximitySnapshot.distanceCm ?: "?"} cm (near=${proximitySnapshot.nearDetected})"
            } else {
                "NO_HW_SENSOR (Touch-only fallback)"
            },
            monospace = true
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isHoldingTouch) SwiOrange.copy(alpha = 0.24f) else SwiBlue.copy(alpha = 0.14f))
                .border(
                    1.5.dp,
                    if (hv.proximityTouch.verified) SwiOrange else SwiBlue,
                    RoundedCornerShape(10.dp)
                )
                .pointerInput(proximitySnapshot) {
                    detectTapGestures(
                        onPress = {
                            isHoldingTouch = true
                            holdProgress = 0f
                            val startedAt = System.currentTimeMillis()
                            val ticker = scope.launch {
                                while (isHoldingTouch) {
                                    val elapsed = System.currentTimeMillis() - startedAt
                                    holdProgress = (elapsed / 600f).coerceIn(0f, 1f)
                                    if (elapsed >= 600L) {
                                        onConfirmProximityTouch(proximitySnapshot, elapsed)
                                        isHoldingTouch = false
                                        break
                                    }
                                    delay(40L)
                                }
                            }
                            tryAwaitRelease()
                            isHoldingTouch = false
                            ticker.cancel()
                            val elapsed = System.currentTimeMillis() - startedAt
                            if (elapsed < 600L && holdProgress < 1f) {
                                holdProgress = 0f
                            }
                        }
                    )
                }
                .testTag("proximity_touch_hold_pad"),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Sensors, contentDescription = null, tint = SwiOrange, modifier = Modifier.size(20.dp))
                Icon(Icons.Default.TouchApp, contentDescription = null, tint = SwiBlue, modifier = Modifier.size(20.dp))
                Text(
                    text = if (isHoldingTouch) "Hold Steady... ${(holdProgress * 100).toInt()}%"
                    else if (hv.proximityTouch.verified) "Proximity + Touch Verified (Hold to Re-Check)"
                    else "Press & Hold 0.6s Near Proximity Sensor",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        if (isHoldingTouch) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { holdProgress }, modifier = Modifier.fillMaxWidth())
        }

        Spacer(Modifier.height(12.dp))

        // Factor 3: FINGERPRINT
        SwiFactRow("3. Fingerprint", if (hv.fingerprint.verified) "VERIFIED" else "PENDING", monospace = true)
        SwiFactRow("Biometric HW", bioStatusLabel, monospace = true)
        Text(
            text = hv.fingerprint.detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = {
                if (activity != null) {
                    FingerprintHumanVerifier.authenticate(activity, onFingerprintResult)
                } else {
                    onFingerprintResult(
                        FingerprintCheckState(
                            verified = false,
                            authenticatorMethod = "NO_FRAGMENT_ACTIVITY",
                            hardwareStatus = bioStatusLabel,
                            detail = "Host context is not a FragmentActivity; cannot show BiometricPrompt.",
                            capturedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("verify_fingerprint_button"),
            colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
        ) {
            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Verify Human Fingerprint (BiometricPrompt)")
        }
    }
}

@Composable
fun Binding1200DpiJpgCard(
    state: SwiUiState,
    onUpdateOperator: (String, String) -> Unit,
    onGenerate1200DpiJpg: () -> Unit,
    onShareJpg: () -> Unit,
    onSaveJpgToPictures: () -> Unit,
    onPrintJpg: () -> Unit
) {
    var operatorInput by remember(state.loggedInOperator) { mutableStateOf(state.loggedInOperator) }
    var roleInput by remember(state.loggedInRole) { mutableStateOf(state.loggedInRole) }

    SwiSectionCard(
        title = "1200 DPI Machine Binding JPG",
        badge = if (state.latestBindingJpg != null) "1200_DPI_READY" else "IDLE"
    ) {
        Text(
            text = "Renders a JFIF 1200x1200 DPI JPEG binding the active logged-in operator, hardware device, APK certificate, audit/diagnostic logs, QR code, and human checks (SWI Nose, Proximity Touch, Fingerprint).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = operatorInput,
                onValueChange = {
                    operatorInput = it
                    onUpdateOperator(it, roleInput)
                },
                label = { Text("Current Login") },
                singleLine = true,
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("binding_operator_input")
            )
            OutlinedTextField(
                value = roleInput,
                onValueChange = {
                    roleInput = it
                    onUpdateOperator(operatorInput, it)
                },
                label = { Text("Role") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("binding_role_input")
            )
        }
        Spacer(Modifier.height(8.dp))
        SwiFactRow("Bound Machine", "${state.deviceObservation.manufacturer} ${state.deviceObservation.model}", monospace = true)
        SwiFactRow("Latest Log Run", state.latestDiagnostic?.runId ?: "NONE", monospace = true)
        SwiFactRow("Human Factors", state.humanVerification.summaryBadge(), monospace = true)

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onGenerate1200DpiJpg,
            enabled = !state.isGeneratingBindingJpg,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("generate_1200dpi_jpg_button"),
            colors = ButtonDefaults.buttonColors(containerColor = SwiBlue)
        ) {
            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(if (state.isGeneratingBindingJpg) "Rendering 1200 DPI JPG..." else "Generate 1200 DPI Binding JPG")
        }

        val artifact = state.latestBindingJpg
        if (artifact != null) {
            Spacer(Modifier.height(10.dp))
            SwiFactRow("File / Size", "${artifact.fileName} (${artifact.byteCount / 1024} KB)", monospace = true)
            SwiFactRow("Resolution / DPI", "${artifact.widthPx}x${artifact.heightPx} px @ ${artifact.dpiX}x${artifact.dpiY} DPI", monospace = true)
            SwiFactRow("Bind SHA-256", "${artifact.bindingDigestSha256.take(28)}...", monospace = true)

            val previewBitmap = remember(artifact.filePath, artifact.generatedAtEpochMs) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    BitmapFactory.decodeFile(artifact.filePath, opts)
                }.getOrNull()
            }
            if (previewBitmap != null) {
                Spacer(Modifier.height(8.dp))
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "Preview of generated 1200 DPI SWI machine binding JPG",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onShareJpg,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("share_1200dpi_jpg_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Share")
                }
                OutlinedButton(
                    onClick = onSaveJpgToPictures,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_1200dpi_jpg_button")
                ) {
                    Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Save JPG")
                }
                OutlinedButton(
                    onClick = onPrintJpg,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("print_1200dpi_jpg_button")
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Print")
                }
            }
        }
    }
}
