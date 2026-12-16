package com.example.swi.security

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.swi.ui.components.SwiFactRow
import com.example.swi.ui.components.SwiSectionCard
import com.example.ui.theme.SwiBlue
import com.example.ui.theme.SwiOrange
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.util.concurrent.Executors
import kotlin.math.hypot

enum class ScannerCameraMode {
    BACK_QR_SCAN,
    FRONT_FACE_NOSE
}

@OptIn(ExperimentalGetImage::class)
@Composable
fun CameraDualScannerCard(
    activeMode: ScannerCameraMode,
    scannerActive: Boolean,
    lastScannedQrRaw: String?,
    latestFaceObservation: FacePresenceObservation?,
    onToggleScanner: (Boolean) -> Unit,
    onSwitchMode: (ScannerCameraMode) -> Unit,
    onQrDecoded: (String) -> Unit,
    onFaceTelemetry: (FacePresenceObservation) -> Unit,
    onConfirmSwiNose: (FacePresenceObservation, Float) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            onToggleScanner(true)
        }
    }

    var cameraError by remember { mutableStateOf<String?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var lastDecodedValue by remember { mutableStateOf<String?>(null) }
    var lastDecodedAtMs by remember { mutableLongStateOf(0L) }
    var anchorNoseX by remember { mutableStateOf<Float?>(null) }
    var anchorNoseY by remember { mutableStateOf<Float?>(null) }
    var maxNoseDeltaPx by remember { mutableFloatStateOf(0f) }

    SwiSectionCard(
        title = "CameraX Live Scanner (Back QR + Front Face/SWI Nose)",
        badge = if (scannerActive && hasCameraPermission) "CONNECTED" else "IDLE"
    ) {
        Text(
            text = "Back camera scans single-use QR codes with ML Kit. Front camera detects face presence & SWI Nose landmark (NOSE_BASE) strictly on-device.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    onSwitchMode(ScannerCameraMode.BACK_QR_SCAN)
                    if (!hasCameraPermission) {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    } else {
                        onToggleScanner(true)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("open_back_cam_qr_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (activeMode == ScannerCameraMode.BACK_QR_SCAN && scannerActive) SwiOrange else SwiBlue
                )
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Back Cam QR")
            }

            Button(
                onClick = {
                    onSwitchMode(ScannerCameraMode.FRONT_FACE_NOSE)
                    if (!hasCameraPermission) {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    } else {
                        onToggleScanner(true)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("open_front_cam_face_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (activeMode == ScannerCameraMode.FRONT_FACE_NOSE && scannerActive) SwiOrange else SwiBlue
                )
            ) {
                Icon(Icons.Default.Face, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Front Cam Face")
            }
        }

        if (!hasCameraPermission) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("grant_camera_permission_button")
            ) {
                Text("Grant CAMERA Permission to Connect")
            }
        }

        if (scannerActive && hasCameraPermission) {
            Spacer(Modifier.height(12.dp))
            val previewView = remember { PreviewView(context) }

            DisposableEffect(activeMode, scannerActive, lifecycleOwner) {
                val executor = Executors.newSingleThreadExecutor()
                val barcodeScanner = BarcodeScanning.getClient(
                    BarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                        .build()
                )
                val faceDetector = FaceDetection.getClient(
                    FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                        .enableTracking()
                        .build()
                )
                var cameraProviderRef: ProcessCameraProvider? = null
                val providerFuture = ProcessCameraProvider.getInstance(context)

                providerFuture.addListener(
                    {
                        runCatching {
                            val provider = providerFuture.get()
                            cameraProviderRef = provider
                            val selector = if (activeMode == ScannerCameraMode.BACK_QR_SCAN) {
                                CameraSelector.DEFAULT_BACK_CAMERA
                            } else {
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            }

                            if (!provider.hasCamera(selector)) {
                                cameraError = if (activeMode == ScannerCameraMode.BACK_QR_SCAN) {
                                    "Back camera hardware unavailable on this device."
                                } else {
                                    "Front camera hardware unavailable on this device."
                                }
                                return@runCatching
                            }
                            cameraError = null

                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            analysis.setAnalyzer(executor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if (mediaImage == null) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val inputImage = InputImage.fromMediaImage(
                                    mediaImage,
                                    imageProxy.imageInfo.rotationDegrees
                                )

                                if (activeMode == ScannerCameraMode.BACK_QR_SCAN) {
                                    barcodeScanner.process(inputImage)
                                        .addOnSuccessListener { barcodes ->
                                            val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                            if (raw != null) {
                                                val now = System.currentTimeMillis()
                                                if (raw != lastDecodedValue || now - lastDecodedAtMs > 2500L) {
                                                    lastDecodedValue = raw
                                                    lastDecodedAtMs = now
                                                    onQrDecoded(raw)
                                                }
                                            }
                                        }
                                        .addOnCompleteListener { imageProxy.close() }
                                } else {
                                    faceDetector.process(inputImage)
                                        .addOnSuccessListener { faces ->
                                            val primary = faces.firstOrNull()
                                            val nose = primary?.getLandmark(FaceLandmark.NOSE_BASE)?.position
                                            if (nose != null) {
                                                val ax = anchorNoseX ?: nose.x.also { anchorNoseX = it }
                                                val ay = anchorNoseY ?: nose.y.also { anchorNoseY = it }
                                                val delta = hypot((nose.x - ax).toDouble(), (nose.y - ay).toDouble()).toFloat()
                                                if (delta > maxNoseDeltaPx) {
                                                    maxNoseDeltaPx = delta
                                                }
                                            }
                                            val obs = FacePresenceObservation(
                                                capturedAtEpochMs = System.currentTimeMillis(),
                                                faceCount = faces.size,
                                                trackingId = primary?.trackingId,
                                                noseBaseX = nose?.x,
                                                noseBaseY = nose?.y,
                                                leftEyeOpenProb = primary?.leftEyeOpenProbability,
                                                rightEyeOpenProb = primary?.rightEyeOpenProbability,
                                                smilingProb = primary?.smilingProbability,
                                                headEulerAngleY = primary?.headEulerAngleY,
                                                headEulerAngleZ = primary?.headEulerAngleZ,
                                                statusLabel = if (faces.isNotEmpty() && nose != null) {
                                                    "FACE_AND_NOSE_DETECTED"
                                                } else if (faces.isNotEmpty()) {
                                                    "FACE_DETECTED"
                                                } else {
                                                    "NO_FACE_IN_FRAME"
                                                },
                                                livenessNote = if (nose != null) {
                                                    "NOSE_BASE=(${nose.x.toInt()},${nose.y.toInt()}) Δ=${maxNoseDeltaPx.toInt()}px"
                                                } else {
                                                    "Center face in front camera frame to lock SWI Nose landmark"
                                                }
                                            )
                                            onFaceTelemetry(obs)
                                        }
                                        .addOnCompleteListener { imageProxy.close() }
                                }
                            }

                            provider.unbindAll()
                            val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                            boundCamera = cam
                            torchEnabled = false
                        }.onFailure { err ->
                            cameraError = "Camera bind error: ${err.message ?: err.javaClass.simpleName}"
                        }
                    },
                    ContextCompat.getMainExecutor(context)
                )

                onDispose {
                    runCatching { cameraProviderRef?.unbindAll() }
                    boundCamera = null
                    runCatching { barcodeScanner.close() }
                    runCatching { faceDetector.close() }
                    executor.shutdown()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(270.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
                    .border(2.dp, if (activeMode == ScannerCameraMode.BACK_QR_SCAN) SwiBlue else SwiOrange, RoundedCornerShape(12.dp))
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Targeting frame overlay
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .align(Alignment.Center)
                        .border(
                            BorderStroke(
                                2.dp,
                                if (activeMode == ScannerCameraMode.BACK_QR_SCAN) SwiOrange else SwiBlue
                            ),
                            RoundedCornerShape(14.dp)
                        )
                )

                // Top HUD badge & actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color(0xCC0B0D10),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (activeMode == ScannerCameraMode.BACK_QR_SCAN) {
                                "BACK CAM • QR SCAN"
                            } else {
                                "FRONT CAM • FACE & SWI NOSE"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (activeMode == ScannerCameraMode.BACK_QR_SCAN && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                            IconButton(
                                onClick = {
                                    val next = !torchEnabled
                                    torchEnabled = next
                                    boundCamera?.cameraControl?.enableTorch(next)
                                }
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                                    contentDescription = "Toggle Camera Torch",
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val next = if (activeMode == ScannerCameraMode.BACK_QR_SCAN) {
                                    ScannerCameraMode.FRONT_FACE_NOSE
                                } else {
                                    ScannerCameraMode.BACK_QR_SCAN
                                }
                                onSwitchMode(next)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cameraswitch,
                                contentDescription = "Switch Front/Back Camera",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            if (cameraError != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = cameraError!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (activeMode == ScannerCameraMode.FRONT_FACE_NOSE && latestFaceObservation != null) {
                Spacer(Modifier.height(8.dp))
                SwiFactRow("Face Count", "${latestFaceObservation.faceCount}", monospace = true)
                SwiFactRow(
                    "SWI Nose Base",
                    if (latestFaceObservation.noseBaseX != null && latestFaceObservation.noseBaseY != null) {
                        "(${latestFaceObservation.noseBaseX.toInt()}, ${latestFaceObservation.noseBaseY.toInt()}) Δ=${maxNoseDeltaPx.toInt()}px"
                    } else {
                        "NOT_LOCKED"
                    },
                    monospace = true
                )
                SwiFactRow(
                    "Eyes Open L/R",
                    "${latestFaceObservation.leftEyeOpenProb?.let { "%.2f".format(it) } ?: "?"} / ${latestFaceObservation.rightEyeOpenProb?.let { "%.2f".format(it) } ?: "?"}",
                    monospace = true
                )
                if (latestFaceObservation.faceCount > 0 && latestFaceObservation.noseBaseX != null) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onConfirmSwiNose(latestFaceObservation, maxNoseDeltaPx) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_swi_nose_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SwiOrange)
                    ) {
                        Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Lock SWI Nose Human Proof")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { onToggleScanner(false) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("close_camera_scanner_button")
            ) {
                Text("Disconnect Camera Preview")
            }
        }

        if (!lastScannedQrRaw.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            SwiFactRow("Last Scanned QR", lastScannedQrRaw.take(46) + if (lastScannedQrRaw.length > 46) "..." else "", monospace = true)
        }
    }
}
