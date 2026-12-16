package com.example.swi.security

import com.example.swi.core.IntegrationStatus
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID

enum class QrChallengeState {
    ACTIVE,
    CONSUMED,
    EXPIRED,
    CANCELLED
}

data class QrChallenge(
    val challengeId: String,
    val randomToken: String,
    val targetDeviceId: String,
    val createdAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val state: QrChallengeState
)

data class ParsedQrPayload(
    val challengeId: String,
    val token: String,
    val targetDeviceId: String,
    val expiresAtEpochMs: Long?,
    val rawPayload: String
)

data class QrRedemptionResult(
    val accepted: Boolean,
    val state: QrChallengeState,
    val reason: String,
    val requiresHumanJoeApproval: Boolean = true
)

data class FacePresenceObservation(
    val capturedAtEpochMs: Long,
    val faceCount: Int,
    val trackingId: Int?,
    val noseBaseX: Float?,
    val noseBaseY: Float?,
    val leftEyeOpenProb: Float?,
    val rightEyeOpenProb: Float?,
    val smilingProb: Float?,
    val headEulerAngleY: Float?,
    val headEulerAngleZ: Float?,
    val statusLabel: String,
    val livenessNote: String
)

data class SwiNoseCheckState(
    val verified: Boolean = false,
    val noseBaseX: Float? = null,
    val noseBaseY: Float? = null,
    val leftEyeOpenProb: Float? = null,
    val rightEyeOpenProb: Float? = null,
    val trackingId: Int? = null,
    val noseMovementDeltaPx: Float = 0f,
    val detail: String = "Front-cam SWI Nose landmark check not yet completed.",
    val capturedAtEpochMs: Long? = null
)

data class ProximityTouchCheckState(
    val verified: Boolean = false,
    val hardwareSensorAvailable: Boolean = false,
    val hardwareSensorName: String = "UNKNOWN",
    val distanceCm: Float? = null,
    val maxRangeCm: Float? = null,
    val nearTriggered: Boolean = false,
    val touchHoldDurationMs: Long = 0L,
    val detail: String = "Proximity sensor + hold touch check not yet completed.",
    val capturedAtEpochMs: Long? = null
)

data class FingerprintCheckState(
    val verified: Boolean = false,
    val authenticatorMethod: String = "NONE",
    val hardwareStatus: String = "UNKNOWN",
    val detail: String = "BiometricPrompt fingerprint check not yet completed.",
    val capturedAtEpochMs: Long? = null
)

data class HumanVerificationBundle(
    val nose: SwiNoseCheckState = SwiNoseCheckState(),
    val proximityTouch: ProximityTouchCheckState = ProximityTouchCheckState(),
    val fingerprint: FingerprintCheckState = FingerprintCheckState()
) {
    val verifiedCount: Int
        get() = listOf(nose.verified, proximityTouch.verified, fingerprint.verified).count { it }

    val allThreeVerified: Boolean
        get() = nose.verified && proximityTouch.verified && fingerprint.verified

    fun summaryBadge(): String = when (verifiedCount) {
        3 -> "VERIFIED_3_OF_3"
        1, 2 -> "PARTIAL_${verifiedCount}_OF_3"
        else -> "UNVERIFIED"
    }
}

data class BindingJpgArtifact(
    val challengeId: String,
    val fileName: String,
    val filePath: String,
    val dpiX: Int,
    val dpiY: Int,
    val widthPx: Int,
    val heightPx: Int,
    val byteCount: Int,
    val bindingDigestSha256: String,
    val generatedAtEpochMs: Long,
    val loggedInOperator: String,
    val machineLabel: String,
    val humanSummary: String
)

/**
 * Single-use QR enrolment challenge manager.
 * - Cryptographically random token (SecureRandom)
 * - 5-minute (300,000 ms) expiry
 * - Atomic single-use redemption protected against concurrent replay
 * - Device-bound & explicitly cancellable
 * - Payload URI & JSON codec for CameraX + ML Kit scanning, sharing, casting, & printing
 * - Scanning (or local SWI Nose / Proximity Touch / Fingerprint presence) NEVER grants
 *   remote production authorization alone.
 */
class QrEnrolmentModule {
    private val lock = Any()
    private val secureRandom = SecureRandom()
    private val challenges = linkedMapOf<String, QrChallenge>()

    val qrStatus: IntegrationStatus = IntegrationStatus.CONNECTED
    val pairingAuthorityStatus: IntegrationStatus = IntegrationStatus.NOT_CONNECTED
    val productionAuthorization: Boolean = false

    fun generateChallenge(
        targetDeviceId: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): QrChallenge = synchronized(lock) {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        val challenge = QrChallenge(
            challengeId = "qr-${UUID.randomUUID().toString().take(8)}",
            randomToken = token,
            targetDeviceId = targetDeviceId,
            createdAtEpochMs = nowEpochMs,
            expiresAtEpochMs = nowEpochMs + CHALLENGE_TTL_MS,
            state = QrChallengeState.ACTIVE
        )
        challenges[challenge.challengeId] = challenge
        return challenge
    }

    fun redeemAtomically(
        challengeId: String,
        presentedToken: String,
        presentingDeviceId: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): QrRedemptionResult = synchronized(lock) {
        val challenge = challenges[challengeId]
            ?: return QrRedemptionResult(
                accepted = false,
                state = QrChallengeState.CANCELLED,
                reason = "Unknown challenge ID."
            )

        if (challenge.state == QrChallengeState.CANCELLED) {
            return QrRedemptionResult(
                accepted = false,
                state = QrChallengeState.CANCELLED,
                reason = "Challenge was explicitly cancelled."
            )
        }

        if (challenge.state == QrChallengeState.CONSUMED) {
            return QrRedemptionResult(
                accepted = false,
                state = QrChallengeState.CONSUMED,
                reason = "Replay rejected: single-use QR challenge already consumed."
            )
        }

        if (nowEpochMs >= challenge.expiresAtEpochMs) {
            challenges[challengeId] = challenge.copy(state = QrChallengeState.EXPIRED)
            return QrRedemptionResult(
                accepted = false,
                state = QrChallengeState.EXPIRED,
                reason = "QR challenge expired (5-minute TTL exceeded)."
            )
        }

        if (challenge.targetDeviceId != presentingDeviceId) {
            return QrRedemptionResult(
                accepted = false,
                state = challenge.state,
                reason = "Cross-device mismatch: expected ${challenge.targetDeviceId}, got $presentingDeviceId."
            )
        }

        if (challenge.randomToken != presentedToken) {
            return QrRedemptionResult(
                accepted = false,
                state = challenge.state,
                reason = "Challenge token mismatch."
            )
        }

        // Atomic transition ACTIVE -> CONSUMED
        challenges[challengeId] = challenge.copy(state = QrChallengeState.CONSUMED)
        return QrRedemptionResult(
            accepted = true,
            state = QrChallengeState.CONSUMED,
            reason = "Challenge consumed atomically (1/1). Human authentication, accountability acceptance, and JOE submission still required.",
            requiresHumanJoeApproval = true
        )
    }

    fun redeemScannedPayload(
        rawPayload: String,
        presentingDeviceId: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): QrRedemptionResult {
        val parsed = parsePayload(rawPayload)
            ?: return QrRedemptionResult(
                accepted = false,
                state = QrChallengeState.CANCELLED,
                reason = "Scanned QR payload is not a valid SWI enrolment challenge URI/JSON.",
                requiresHumanJoeApproval = true
            )
        return redeemAtomically(
            challengeId = parsed.challengeId,
            presentedToken = parsed.token,
            presentingDeviceId = presentingDeviceId,
            nowEpochMs = nowEpochMs
        )
    }

    fun cancelChallenge(challengeId: String): QrChallenge? = synchronized(lock) {
        val existing = challenges[challengeId] ?: return null
        val updated = existing.copy(state = QrChallengeState.CANCELLED)
        challenges[challengeId] = updated
        return updated
    }

    fun listChallenges(): List<QrChallenge> = synchronized(lock) {
        challenges.values.toList().reversed()
    }

    companion object {
        const val CHALLENGE_TTL_MS = 5 * 60 * 1000L // 5 minutes

        fun encodePayload(challenge: QrChallenge): String {
            fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
            return "swi://enrol?id=${enc(challenge.challengeId)}" +
                "&token=${enc(challenge.randomToken)}" +
                "&device=${enc(challenge.targetDeviceId)}" +
                "&exp=${challenge.expiresAtEpochMs}"
        }

        fun parsePayload(raw: String): ParsedQrPayload? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            if (trimmed.startsWith("swi://enrol?", ignoreCase = true)) {
                val query = trimmed.substringAfter('?', "")
                val params = mutableMapOf<String, String>()
                query.split('&').forEach { pair ->
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                        val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                        params[k] = v
                    }
                }
                val id = params["id"].orEmpty()
                val token = params["token"].orEmpty()
                val device = params["device"].orEmpty()
                val exp = params["exp"]?.toLongOrNull()
                if (id.isNotBlank() && token.isNotBlank() && device.isNotBlank()) {
                    return ParsedQrPayload(
                        challengeId = id,
                        token = token,
                        targetDeviceId = device,
                        expiresAtEpochMs = exp,
                        rawPayload = trimmed
                    )
                }
                return null
            }

            if (trimmed.startsWith("{")) {
                val viaOrgJson = runCatching {
                    val obj = JSONObject(trimmed)
                    val id = obj.optString("challengeId").ifBlank { obj.optString("id") }
                    val token = obj.optString("token").ifBlank { obj.optString("randomToken") }
                    val device = obj.optString("device").ifBlank { obj.optString("targetDeviceId") }
                    val exp = if (obj.has("expiresAtEpochMs")) obj.optLong("expiresAtEpochMs") else null
                    if (id.isNotBlank() && token.isNotBlank() && device.isNotBlank()) {
                        ParsedQrPayload(id, token, device, exp, trimmed)
                    } else {
                        null
                    }
                }.getOrNull()
                if (viaOrgJson != null) return viaOrgJson

                // Pure-Kotlin fallback for non-Robolectric JVM environments where android.jar stubs org.json.JSONObject
                fun extractJsonString(key: String): String {
                    val regex = Regex(""""$key"\s*:\s*"([^"]*)"""")
                    return regex.find(trimmed)?.groupValues?.getOrNull(1).orEmpty()
                }
                fun extractJsonLong(key: String): Long? {
                    val regex = Regex(""""$key"\s*:\s*(\d+)""")
                    return regex.find(trimmed)?.groupValues?.getOrNull(1)?.toLongOrNull()
                }
                val id = extractJsonString("challengeId").ifBlank { extractJsonString("id") }
                val token = extractJsonString("token").ifBlank { extractJsonString("randomToken") }
                val device = extractJsonString("device").ifBlank { extractJsonString("targetDeviceId") }
                val exp = extractJsonLong("expiresAtEpochMs")
                if (id.isNotBlank() && token.isNotBlank() && device.isNotBlank()) {
                    return ParsedQrPayload(id, token, device, exp, trimmed)
                }
                return null
            }

            return null
        }
    }
}
