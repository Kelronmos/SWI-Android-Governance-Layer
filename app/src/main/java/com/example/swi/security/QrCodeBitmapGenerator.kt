package com.example.swi.security

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.swi.audit.AuditLogEntry
import com.example.swi.boot.BootDiagnosticRecord
import com.example.swi.boot.DeviceObservation
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MachineBindingJpgSpec(
    val loggedInOperator: String,
    val operatorRole: String,
    val activeLocalGrantsCount: Int,
    val deviceObservation: DeviceObservation,
    val challenge: QrChallenge,
    val qrPayload: String,
    val humanVerification: HumanVerificationBundle,
    val latestDiagnostic: BootDiagnosticRecord?,
    val recentAuditEntries: List<AuditLogEntry>,
    val generatedAtEpochMs: Long = System.currentTimeMillis()
)

data class Encoded1200DpiJpg(
    val jpegBytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    val dpiX: Int,
    val dpiY: Int,
    val bindingDigestSha256: String
)

/**
 * Generates crisp high-contrast QR bitmaps, printable certificates, and authentic
 * JFIF 1200x1200 DPI JPEG machine-binding proof cards using ZXing core.
 */
object QrCodeBitmapGenerator {

    const val TARGET_DPI = 1200

    fun generateQrMatrixBitmap(
        payload: String,
        sizePx: Int = 560,
        quietZoneModules: Int = 2
    ): Bitmap {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to quietZoneModules,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        val dark = Color.rgb(11, 13, 16)
        val light = Color.WHITE
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (matrix[x, y]) dark else light
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    fun generatePrintableCertificateBitmap(
        challenge: QrChallenge,
        payload: String,
        widthPx: Int = 1080
    ): Bitmap {
        val heightPx = (widthPx * 1.32f).toInt()
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(11, 13, 16) }
        val orangePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 107, 26) }
        val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(41, 121, 255) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(210, 216, 224)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }

        canvas.drawRect(24f, 24f, widthPx - 24f, heightPx - 24f, borderPaint)
        val headerBottom = 178f
        canvas.drawRect(24f, 24f, widthPx - 24f, headerBottom, darkPaint)
        canvas.drawRect(24f, headerBottom - 10f, widthPx - 24f, headerBottom, orangePaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textSize = 26f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        canvas.drawText("SWI UNIVERSAL • ENROLMENT QR", 60f, 92f, titlePaint)
        canvas.drawText("TRUSTS MOTION // PROOF BEFORE POWER", 60f, 138f, subtitlePaint)

        val qrSize = (widthPx * 0.66f).toInt()
        val qrBitmap = generateQrMatrixBitmap(payload = payload, sizePx = qrSize)
        val qrLeft = (widthPx - qrSize) / 2f
        val qrTop = headerBottom + 56f
        canvas.drawRoundRect(
            RectF(qrLeft - 18f, qrTop - 18f, qrLeft + qrSize + 18f, qrTop + qrSize + 18f),
            20f,
            20f,
            borderPaint
        )
        canvas.drawBitmap(qrBitmap, qrLeft, qrTop, null)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 26f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 30f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
        var textY = qrTop + qrSize + 84f
        canvas.drawText("CHALLENGE ID: ${challenge.challengeId}", 64f, textY, valuePaint)
        textY += 46f
        canvas.drawText("BOUND DEVICE: ${challenge.targetDeviceId}", 64f, textY, valuePaint)
        textY += 46f
        canvas.drawText("STATE: ${challenge.state.name} (SINGLE-USE 5m TTL)", 64f, textY, labelPaint)
        textY += 42f
        canvas.drawText("EXPIRES: ${formatter.format(Date(challenge.expiresAtEpochMs))}", 64f, textY, labelPaint)
        textY += 56f
        canvas.drawLine(64f, textY - 22f, widthPx - 64f, textY - 22f, bluePaint)
        val warningPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(180, 58, 0)
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            "NOTICE: QR SCAN ALONE DOES NOT GRANT SWI AUTHORITY OR EXECUTION.",
            64f,
            textY + 18f,
            warningPaint
        )
        return bitmap
    }

    /**
     * Generates a high-resolution JPEG with explicit JFIF APP0 1200x1200 DPI headers,
     * binding the current logged-in operator, target hardware machine, human verification
     * attestations (SWI Nose, Proximity Touch, Fingerprint), recent logs, and QR code.
     */
    fun generate1200DpiBindingJpg(
        spec: MachineBindingJpgSpec,
        widthPx: Int = 2400
    ): Encoded1200DpiJpg {
        val heightPx = (widthPx * 1.25f).toInt()
        val scale = widthPx / 1200f
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val digestInput = buildString {
            append(spec.loggedInOperator).append('|')
            append(spec.operatorRole).append('|')
            append(spec.deviceObservation.manufacturer).append('|')
            append(spec.deviceObservation.model).append('|')
            append(spec.deviceObservation.apkSigningSha256).append('|')
            append(spec.challenge.challengeId).append('|')
            append(spec.latestDiagnostic?.runId ?: "NO_DIAG").append('|')
            append(spec.humanVerification.summaryBadge()).append('|')
            append(spec.generatedAtEpochMs)
        }
        val bindingDigest = sha256Hex(digestInput.toByteArray(Charsets.UTF_8))

        val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(11, 13, 16) }
        val orangePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 107, 26) }
        val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(41, 121, 255) }
        val passPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(21, 128, 61) }
        val warnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(180, 58, 0) }
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(244, 247, 251) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 3f * scale
        }

        val pad = 36f * scale
        canvas.drawRect(pad, pad, widthPx - pad, heightPx - pad, borderPaint)

        // Header
        val headerH = 156f * scale
        canvas.drawRect(pad, pad, widthPx - pad, pad + headerH, darkPaint)
        canvas.drawRect(pad, pad + headerH - 8f * scale, widthPx - pad, pad + headerH, orangePaint)

        val hTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val hSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textSize = 20f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val dpiBadge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 107, 26)
            textSize = 24f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText("SWI MACHINE BINDING PROOF SHEET", 64f * scale, 96f * scale, hTitle)
        canvas.drawText(
            "TRUSTS MOTION // 1200x1200 DPI JFIF // PROOF BEFORE POWER",
            64f * scale,
            134f * scale,
            hSub
        )
        canvas.drawText("1200 DPI", widthPx - 210f * scale, 96f * scale, dpiBadge)

        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
        val sectionTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 22f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 18f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val monoSmallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 16f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }

        // Top row: Left = Logged-In Operator & Machine Binding, Right = High-Res QR Matrix
        val topSectionY = pad + headerH + 28f * scale
        val qrSize = (460f * scale).toInt()
        val qrLeft = widthPx - pad - qrSize - 24f * scale
        val qrBitmap = generateQrMatrixBitmap(spec.qrPayload, sizePx = qrSize)
        canvas.drawRoundRect(
            RectF(qrLeft - 12f * scale, topSectionY - 12f * scale, qrLeft + qrSize + 12f * scale, topSectionY + qrSize + 12f * scale),
            12f * scale,
            12f * scale,
            borderPaint
        )
        canvas.drawBitmap(qrBitmap, qrLeft, topSectionY, null)

        val leftMaxX = qrLeft - 28f * scale
        canvas.drawRoundRect(
            RectF(64f * scale, topSectionY - 12f * scale, leftMaxX, topSectionY + qrSize + 12f * scale),
            12f * scale,
            12f * scale,
            cardPaint
        )

        var y = topSectionY + 26f * scale
        val x0 = 84f * scale
        canvas.drawText("CURRENT LOGIN & MACHINE BINDING", x0, y, sectionTitlePaint)
        y += 34f * scale
        canvas.drawText("Operator : ${spec.loggedInOperator} (${spec.operatorRole})", x0, y, monoPaint)
        y += 28f * scale
        canvas.drawText("Grants   : ${spec.activeLocalGrantsCount} active local scoped grant(s)", x0, y, monoPaint)
        y += 28f * scale
        canvas.drawText("Host     : ${spec.deviceObservation.manufacturer} ${spec.deviceObservation.model}", x0, y, monoPaint)
        y += 28f * scale
        canvas.drawText("OS / ABI : Android ${spec.deviceObservation.androidRelease} API ${spec.deviceObservation.androidApi} (${spec.deviceObservation.primaryAbi})", x0, y, monoPaint)
        y += 28f * scale
        canvas.drawText("App ID   : ${spec.deviceObservation.applicationId} v${spec.deviceObservation.appVersionName}", x0, y, monoPaint)
        y += 28f * scale
        canvas.drawText("APK Cert : ${spec.deviceObservation.apkSigningSha256.take(32)}...", x0, y, monoSmallPaint)
        y += 28f * scale
        canvas.drawText("QR ID    : ${spec.challenge.challengeId} [${spec.challenge.state.name}]", x0, y, monoPaint)
        y += 28f * scale
        canvas.drawText("BindHash : ${bindingDigest.take(36)}...", x0, y, monoSmallPaint)
        y += 28f * scale
        canvas.drawText("Generated: ${formatter.format(Date(spec.generatedAtEpochMs))}", x0, y, monoSmallPaint)

        // Middle section: 3-Factor Human Verification (SWI Nose, Proximity Touch, Fingerprint)
        val humanBoxTop = topSectionY + qrSize + 36f * scale
        val humanBoxBottom = humanBoxTop + 230f * scale
        canvas.drawRoundRect(
            RectF(64f * scale, humanBoxTop, widthPx - 64f * scale, humanBoxBottom),
            12f * scale,
            12f * scale,
            cardPaint
        )
        canvas.drawRoundRect(
            RectF(64f * scale, humanBoxTop, widthPx - 64f * scale, humanBoxBottom),
            12f * scale,
            12f * scale,
            borderPaint
        )
        y = humanBoxTop + 36f * scale
        canvas.drawText(
            "HUMAN VERIFICATION ATTESTATION (${spec.humanVerification.summaryBadge()})",
            x0,
            y,
            sectionTitlePaint
        )

        fun drawHumanLine(label: String, verified: Boolean, detail: String, posY: Float) {
            val badgePaint = if (verified) passPaint else warnPaint
            val statusWord = if (verified) "[PASS]" else "[UNVERIFIED]"
            canvas.drawText("$statusWord $label: $detail", x0, posY, Paint(monoPaint).apply {
                color = badgePaint.color
            })
        }

        val hv = spec.humanVerification
        drawHumanLine("1. SWI NOSE (Front Cam)", hv.nose.verified, hv.nose.detail.take(78), y + 40f * scale)
        drawHumanLine("2. PROXIMITY TOUCH", hv.proximityTouch.verified, hv.proximityTouch.detail.take(78), y + 82f * scale)
        drawHumanLine("3. FINGERPRINT / BIOMETRIC", hv.fingerprint.verified, hv.fingerprint.detail.take(78), y + 124f * scale)
        canvas.drawText(
            "Note: Local human checks confirm operator presence; remote JOE authority remains NOT_CONNECTED.",
            x0,
            y + 170f * scale,
            monoSmallPaint
        )

        // Bottom section: Current Diagnostic & Audit Logs
        val logBoxTop = humanBoxBottom + 26f * scale
        val logBoxBottom = heightPx - pad - 76f * scale
        canvas.drawRoundRect(
            RectF(64f * scale, logBoxTop, widthPx - 64f * scale, logBoxBottom),
            12f * scale,
            12f * scale,
            borderPaint
        )
        y = logBoxTop + 34f * scale
        canvas.drawText("CURRENT LOGGING SNAPSHOT", x0, y, sectionTitlePaint)
        y += 32f * scale
        val diagLine = spec.latestDiagnostic?.let {
            "Latest Diagnostic: ${it.runId} [${it.trigger}] -> ${it.result.name} in ${it.durationMs}ms (auth=${it.authorization})"
        } ?: "Latest Diagnostic: NONE RECORDED IN CURRENT SESSION"
        canvas.drawText(diagLine.take(96), x0, y, monoPaint)
        y += 28f * scale
        val logsToShow = spec.recentAuditEntries.take(6)
        if (logsToShow.isEmpty()) {
            canvas.drawText("No audit entries recorded yet.", x0, y, monoSmallPaint)
        } else {
            logsToShow.forEach { entry ->
                val ts = formatter.format(Date(entry.timestampEpochMs)).substring(11, 19)
                val line = "[$ts] ${entry.category} -> ${entry.outcome}: ${entry.summary}".take(96)
                canvas.drawText(line, x0, y, monoSmallPaint)
                y += 24f * scale
            }
        }

        // Footer bar
        canvas.drawLine(64f * scale, heightPx - pad - 54f * scale, widthPx - 64f * scale, heightPx - pad - 54f * scale, bluePaint)
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(180, 58, 0)
            textSize = 19f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            "PROOF BEFORE POWER • SWI UNIVERSAL v${spec.deviceObservation.appVersionName} • 1200 DPI MACHINE BINDING",
            64f * scale,
            heightPx - pad - 24f * scale,
            footerPaint
        )

        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 96, baos)
        val rawJpeg = baos.toByteArray()
        val patchedJpeg = patchJpeg1200DpiMetadata(rawJpeg, TARGET_DPI, TARGET_DPI)
        bitmap.recycle()

        return Encoded1200DpiJpg(
            jpegBytes = patchedJpeg,
            widthPx = widthPx,
            heightPx = heightPx,
            dpiX = TARGET_DPI,
            dpiY = TARGET_DPI,
            bindingDigestSha256 = bindingDigest
        )
    }

    /**
     * Patches the JPEG JFIF APP0 segment to declare exact DPI density units (1 = dots per inch)
     * and X/Y density = 1200x1200 DPI, inserting a canonical APP0 JFIF header if missing.
     */
    fun patchJpeg1200DpiMetadata(jpegBytes: ByteArray, dpiX: Int = 1200, dpiY: Int = 1200): ByteArray {
        if (jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
            return jpegBytes
        }

        // Check for existing APP0 JFIF marker at offset 2
        val hasApp0Jfif = jpegBytes.size >= 18 &&
            jpegBytes[2] == 0xFF.toByte() &&
            jpegBytes[3] == 0xE0.toByte() &&
            jpegBytes[6] == 'J'.code.toByte() &&
            jpegBytes[7] == 'F'.code.toByte() &&
            jpegBytes[8] == 'I'.code.toByte() &&
            jpegBytes[9] == 'F'.code.toByte() &&
            jpegBytes[10] == 0x00.toByte()

        if (hasApp0Jfif) {
            val copy = jpegBytes.copyOf()
            copy[13] = 0x01 // units = dots per inch
            copy[14] = ((dpiX ushr 8) and 0xFF).toByte()
            copy[15] = (dpiX and 0xFF).toByte()
            copy[16] = ((dpiY ushr 8) and 0xFF).toByte()
            copy[17] = (dpiY and 0xFF).toByte()
            return copy
        }

        // Insert fresh 18-byte JFIF APP0 segment immediately after SOI (0xFF 0xD8)
        val app0 = byteArrayOf(
            0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10,
            'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0x00,
            0x01, 0x01,
            0x01, // units = DPI
            ((dpiX ushr 8) and 0xFF).toByte(), (dpiX and 0xFF).toByte(),
            ((dpiY ushr 8) and 0xFF).toByte(), (dpiY and 0xFF).toByte(),
            0x00, 0x00
        )
        val out = ByteArray(jpegBytes.size + app0.size)
        out[0] = jpegBytes[0]
        out[1] = jpegBytes[1]
        System.arraycopy(app0, 0, out, 2, app0.size)
        System.arraycopy(jpegBytes, 2, out, 2 + app0.size, jpegBytes.size - 2)
        return out
    }

    /**
     * Reads (dpiX, dpiY) from the JFIF APP0 header if density units == 1 (DPI).
     */
    fun readJpegDpi(jpegBytes: ByteArray): Pair<Int, Int>? {
        if (jpegBytes.size < 18) return null
        if (jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) return null
        if (jpegBytes[2] != 0xFF.toByte() || jpegBytes[3] != 0xE0.toByte()) return null
        if (jpegBytes[6] != 'J'.code.toByte() || jpegBytes[7] != 'F'.code.toByte() ||
            jpegBytes[8] != 'I'.code.toByte() || jpegBytes[9] != 'F'.code.toByte()
        ) {
            return null
        }
        val units = jpegBytes[13].toInt() and 0xFF
        if (units != 1) return null
        val x = ((jpegBytes[14].toInt() and 0xFF) shl 8) or (jpegBytes[15].toInt() and 0xFF)
        val y = ((jpegBytes[16].toInt() and 0xFF) shl 8) or (jpegBytes[17].toInt() and 0xFF)
        return x to y
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
