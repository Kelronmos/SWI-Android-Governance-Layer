package com.example.swi.security

import android.app.Presentation
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.print.PrintHelper
import java.io.File
import java.io.FileOutputStream

data class ExternalDisplayInfo(
    val displayId: Int,
    val name: String,
    val widthPx: Int,
    val heightPx: Int,
    val isPresentationDisplay: Boolean
)

data class TransportActionResult(
    val success: Boolean,
    val channel: String,
    val detail: String,
    val contentUri: Uri? = null
)

/**
 * Handles real Android multi-device QR & 1200 DPI Binding JPG transport:
 * 1. Write & Share PNG/JPG via FileProvider across Quick Share, Nearby Share, Bluetooth, Wi-Fi Direct, Email, or installed platforms.
 * 2. Export 1200 DPI JPG directly to Pictures/SWI-Universal via MediaStore (zero storage permissions on API 29+).
 * 3. Print high-contrast QR or 1200 DPI binding sheet via Android PrintHelper / Print Spooler.
 * 4. Cast live QR presentation onto connected wireless/wired external displays via DisplayManager + Presentation.
 */
object QrTransportManager {

    private const val SHARED_QR_DIR = "shared_qr"

    fun writeShareableQrPng(
        context: Context,
        challenge: QrChallenge,
        payload: String
    ): Pair<File, Uri> {
        val dir = File(context.cacheDir, SHARED_QR_DIR).apply { mkdirs() }
        val file = File(dir, "swi_qr_${challenge.challengeId}.png")
        val bitmap = QrCodeBitmapGenerator.generatePrintableCertificateBitmap(challenge, payload)
        FileOutputStream(file).use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)
        return file to contentUri
    }

    fun write1200DpiBindingJpg(
        context: Context,
        spec: MachineBindingJpgSpec,
        widthPx: Int = 2400
    ): Pair<BindingJpgArtifact, Uri> {
        val encoded = QrCodeBitmapGenerator.generate1200DpiBindingJpg(spec, widthPx = widthPx)
        val dir = File(context.cacheDir, SHARED_QR_DIR).apply { mkdirs() }
        val fileName = "swi_binding_1200dpi_${spec.challenge.challengeId}.jpg"
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            out.write(encoded.jpegBytes)
        }
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)

        val artifact = BindingJpgArtifact(
            challengeId = spec.challenge.challengeId,
            fileName = fileName,
            filePath = file.absolutePath,
            dpiX = encoded.dpiX,
            dpiY = encoded.dpiY,
            widthPx = encoded.widthPx,
            heightPx = encoded.heightPx,
            byteCount = encoded.jpegBytes.size,
            bindingDigestSha256 = encoded.bindingDigestSha256,
            generatedAtEpochMs = spec.generatedAtEpochMs,
            loggedInOperator = "${spec.loggedInOperator} (${spec.operatorRole})",
            machineLabel = "${spec.deviceObservation.manufacturer} ${spec.deviceObservation.model}",
            humanSummary = spec.humanVerification.summaryBadge()
        )
        return artifact to contentUri
    }

    fun exportJpgToGallery(
        context: Context,
        sourceFile: File
    ): TransportActionResult {
        if (!sourceFile.exists()) {
            return TransportActionResult(false, "MEDIASTORE_EXPORT", "Generate a 1200 DPI JPG first.")
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return TransportActionResult(
                success = false,
                channel = "MEDIASTORE_EXPORT",
                detail = "Direct MediaStore Downloads/Pictures export without storage permissions requires Android 10+; use Share JPG instead."
            )
        }
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SWI-Universal")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore insert returned null")
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            TransportActionResult(
                success = true,
                channel = "MEDIASTORE_EXPORT",
                detail = "Saved 1200 DPI JPG to Pictures/SWI-Universal/${sourceFile.name}",
                contentUri = uri
            )
        }.getOrElse { err ->
            TransportActionResult(
                success = false,
                channel = "MEDIASTORE_EXPORT",
                detail = "Gallery export failed: ${err.message ?: err.javaClass.simpleName}"
            )
        }
    }

    fun shareFileViaChooser(
        context: Context,
        file: File,
        mimeType: String,
        subject: String,
        textBody: String,
        chooserTitle: String
    ): TransportActionResult {
        return runCatching {
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, file)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, textBody)
                clipData = ClipData.newUri(context.contentResolver, subject, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            TransportActionResult(
                success = true,
                channel = "ANDROID_SHARE_SHEET",
                detail = "Opened Android Sharesheet ($mimeType) for Quick Share, Bluetooth, Wi-Fi Direct, or platform apps.",
                contentUri = uri
            )
        }.getOrElse { err ->
            TransportActionResult(
                success = false,
                channel = "ANDROID_SHARE_SHEET",
                detail = "Share failed: ${err.message ?: err.javaClass.simpleName}"
            )
        }
    }

    fun shareQrImageAcrossPlatforms(
        context: Context,
        challenge: QrChallenge,
        payload: String
    ): TransportActionResult {
        return runCatching {
            val (file, _) = writeShareableQrPng(context, challenge, payload)
            shareFileViaChooser(
                context = context,
                file = file,
                mimeType = "image/png",
                subject = "SWI Enrolment QR ${challenge.challengeId}",
                textBody = "SWI Universal Enrolment Challenge ${challenge.challengeId}\n" +
                    "Bound Device: ${challenge.targetDeviceId}\n" +
                    "Payload: $payload\n" +
                    "Note: QR scan alone never grants production authority.",
                chooserTitle = "Share SWI QR via Available Platform / Connectivity"
            )
        }.getOrElse { err ->
            TransportActionResult(false, "ANDROID_SHARE_SHEET", "Share failed: ${err.message}")
        }
    }

    fun shareQrTextPayload(
        context: Context,
        challenge: QrChallenge,
        payload: String
    ): TransportActionResult {
        return runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "SWI QR Payload ${challenge.challengeId}")
                putExtra(Intent.EXTRA_TEXT, payload)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Share SWI QR Payload Link").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            TransportActionResult(
                success = true,
                channel = "SHARE_TEXT_LINK",
                detail = "Opened share chooser with SWI enrolment URI for ${challenge.challengeId}."
            )
        }.getOrElse { err ->
            TransportActionResult(
                success = false,
                channel = "SHARE_TEXT_LINK",
                detail = "Text share failed: ${err.message ?: err.javaClass.simpleName}"
            )
        }
    }

    fun copyQrPayloadToClipboard(
        context: Context,
        challenge: QrChallenge,
        payload: String
    ): TransportActionResult {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return TransportActionResult(false, "CLIPBOARD", "ClipboardManager unavailable.")
        clipboard.setPrimaryClip(ClipData.newPlainText("SWI QR ${challenge.challengeId}", payload))
        return TransportActionResult(
            success = true,
            channel = "CLIPBOARD",
            detail = "Copied SWI QR payload (${challenge.challengeId}) to clipboard."
        )
    }

    fun printQrChallenge(
        context: Context,
        challenge: QrChallenge,
        payload: String
    ): TransportActionResult {
        if (!PrintHelper.systemSupportsPrint()) {
            return TransportActionResult(
                success = false,
                channel = "ANDROID_PRINT",
                detail = "Android Print subsystem is not supported on this device."
            )
        }
        return runCatching {
            val bitmap = QrCodeBitmapGenerator.generatePrintableCertificateBitmap(challenge, payload)
            val printHelper = PrintHelper(context).apply {
                scaleMode = PrintHelper.SCALE_MODE_FIT
                colorMode = PrintHelper.COLOR_MODE_COLOR
            }
            printHelper.printBitmap("SWI_QR_${challenge.challengeId}", bitmap)
            TransportActionResult(
                success = true,
                channel = "ANDROID_PRINT",
                detail = "Launched Android Print Spooler for SWI_QR_${challenge.challengeId} (supports printers & Save as PDF)."
            )
        }.getOrElse { err ->
            TransportActionResult(
                success = false,
                channel = "ANDROID_PRINT",
                detail = "Print failed: ${err.message ?: err.javaClass.simpleName}"
            )
        }
    }

    fun printJpgFile(
        context: Context,
        jpgFile: File
    ): TransportActionResult {
        if (!PrintHelper.systemSupportsPrint()) {
            return TransportActionResult(false, "ANDROID_PRINT", "Android Print subsystem unsupported.")
        }
        if (!jpgFile.exists()) {
            return TransportActionResult(false, "ANDROID_PRINT", "1200 DPI JPG file not found.")
        }
        return runCatching {
            val bitmap = BitmapFactory.decodeFile(jpgFile.absolutePath)
                ?: error("Unable to decode ${jpgFile.name}")
            PrintHelper(context).apply {
                scaleMode = PrintHelper.SCALE_MODE_FIT
                colorMode = PrintHelper.COLOR_MODE_COLOR
            }.printBitmap(jpgFile.nameWithoutExtension, bitmap)
            TransportActionResult(
                success = true,
                channel = "ANDROID_PRINT",
                detail = "Launched Android Print Spooler for 1200 DPI sheet ${jpgFile.name}."
            )
        }.getOrElse { err ->
            TransportActionResult(false, "ANDROID_PRINT", "Print failed: ${err.message}")
        }
    }

    fun discoverExternalDisplays(context: Context): List<ExternalDisplayInfo> {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return emptyList()
        val presentationIds = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .map { it.displayId }
            .toSet()

        return dm.displays
            .filter { it.displayId != Display.DEFAULT_DISPLAY }
            .map { display ->
                @Suppress("DEPRECATION")
                val mode = display.mode
                ExternalDisplayInfo(
                    displayId = display.displayId,
                    name = display.name ?: "Display ${display.displayId}",
                    widthPx = mode?.physicalWidth ?: 0,
                    heightPx = mode?.physicalHeight ?: 0,
                    isPresentationDisplay = display.displayId in presentationIds
                )
            }
    }

    fun findDisplayById(context: Context, displayId: Int): Display? {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return null
        return dm.getDisplay(displayId)
    }

    fun openSystemCastSettings(context: Context): TransportActionResult {
        val candidateActions = listOf(
            Settings.ACTION_CAST_SETTINGS,
            "android.settings.WIFI_DISPLAY_SETTINGS",
            Settings.ACTION_DISPLAY_SETTINGS
        )
        for (action in candidateActions) {
            val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) {
                return TransportActionResult(
                    success = true,
                    channel = "SYSTEM_CAST_SETTINGS",
                    detail = "Opened system display/cast settings ($action). Connect a screen or Miracast/Smart View receiver, then tap Cast Display."
                )
            }
        }
        return TransportActionResult(
            success = false,
            channel = "SYSTEM_CAST_SETTINGS",
            detail = "No system Cast/Wireless Display settings activity responded; use Share QR Image to send to another device."
        )
    }
}

/**
 * Secondary-display Presentation dialog that renders the SWI QR challenge fullscreen
 * on a connected external/wireless Cast monitor so another device's camera can scan it.
 */
class QrCastPresentation(
    outerContext: Context,
    display: Display,
    private val challenge: QrChallenge,
    private val payload: String
) : Presentation(outerContext, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(11, 13, 16))
            setPadding(48, 48, 48, 48)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val header = TextView(context).apply {
            text = "SWI UNIVERSAL • CAST ENROLMENT QR"
            setTextColor(Color.rgb(255, 107, 26))
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
        }

        val qrImage = ImageView(context).apply {
            setImageBitmap(QrCodeBitmapGenerator.generateQrMatrixBitmap(payload, sizePx = 720))
            setBackgroundColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            layoutParams = LinearLayout.LayoutParams(520, 520).apply {
                topMargin = 28
                bottomMargin = 28
            }
        }

        val details = TextView(context).apply {
            text = "Challenge: ${challenge.challengeId}  •  Device: ${challenge.targetDeviceId}\n" +
                "State: ${challenge.state.name}  •  Scanning alone does NOT grant execution authority."
            setTextColor(Color.rgb(248, 250, 252))
            textSize = 16f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            gravity = Gravity.CENTER
        }

        root.addView(header)
        root.addView(qrImage)
        root.addView(details)
        setContentView(root)
    }
}
