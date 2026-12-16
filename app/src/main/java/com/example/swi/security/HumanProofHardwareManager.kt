package com.example.swi.security

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

data class LiveProximitySnapshot(
    val sensorAvailable: Boolean,
    val sensorName: String,
    val distanceCm: Float?,
    val maxRangeCm: Float?,
    val nearDetected: Boolean
)

/**
 * Observes Android's hardware Sensor.TYPE_PROXIMITY non-destructively for human proximity + touch verification.
 */
class ProximitySensorMonitor(context: Context) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val proximitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private var listener: SensorEventListener? = null

    fun initialSnapshot(): LiveProximitySnapshot = LiveProximitySnapshot(
        sensorAvailable = proximitySensor != null,
        sensorName = proximitySensor?.name ?: "NO_HARDWARE_PROXIMITY_SENSOR",
        distanceCm = null,
        maxRangeCm = proximitySensor?.maximumRange,
        nearDetected = false
    )

    fun start(onUpdate: (LiveProximitySnapshot) -> Unit) {
        val sensor = proximitySensor
        val sm = sensorManager
        if (sensor == null || sm == null) {
            onUpdate(initialSnapshot())
            return
        }
        val eventListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val cm = event.values.firstOrNull()
                val maxCm = sensor.maximumRange
                val isNear = cm != null && cm < maxCm
                onUpdate(
                    LiveProximitySnapshot(
                        sensorAvailable = true,
                        sensorName = sensor.name,
                        distanceCm = cm,
                        maxRangeCm = maxCm,
                        nearDetected = isNear
                    )
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listener = eventListener
        sm.registerListener(eventListener, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        val sm = sensorManager ?: return
        listener?.let { sm.unregisterListener(it) }
        listener = null
    }
}

/**
 * Real Android BiometricPrompt / Fingerprint authenticator for human presence proof.
 * Never fabricates a PASS when biometric hardware is absent or un-enrolled.
 */
object FingerprintHumanVerifier {

    private const val STRONG_OR_CREDENTIAL =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private const val BIOMETRIC_ONLY =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK

    fun probeStatus(context: Context): Pair<String, Boolean> {
        val manager = BiometricManager.from(context)
        return when (manager.canAuthenticate(BIOMETRIC_ONLY)) {
            BiometricManager.BIOMETRIC_SUCCESS -> "BIOMETRIC_FINGERPRINT_READY" to true
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                val credResult = manager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                if (credResult == BiometricManager.BIOMETRIC_SUCCESS) {
                    "NO_FINGERPRINT_ENROLLED_DEVICE_CREDENTIAL_READY" to true
                } else {
                    "BIOMETRIC_NONE_ENROLLED" to false
                }
            }
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> {
                val credResult = manager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                if (credResult == BiometricManager.BIOMETRIC_SUCCESS) {
                    "NO_BIOMETRIC_HW_DEVICE_CREDENTIAL_READY" to true
                } else {
                    "NO_BIOMETRIC_HARDWARE" to false
                }
            }
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "BIOMETRIC_HW_UNAVAILABLE" to false
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "SECURITY_UPDATE_REQUIRED" to false
            else -> "UNKNOWN" to false
        }
    }

    fun authenticate(
        activity: FragmentActivity,
        onResult: (FingerprintCheckState) -> Unit
    ) {
        val (statusLabel, canRun) = probeStatus(activity)
        if (!canRun) {
            onResult(
                FingerprintCheckState(
                    verified = false,
                    authenticatorMethod = "UNAVAILABLE",
                    hardwareStatus = statusLabel,
                    detail = "Biometric/Fingerprint unavailable: $statusLabel. Enroll fingerprint or PIN in Android Settings.",
                    capturedAtEpochMs = System.currentTimeMillis()
                )
            )
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authMethod = when (result.authenticationType) {
                        BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC -> "FINGERPRINT_OR_BIOMETRIC"
                        BiometricPrompt.AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL -> "DEVICE_CREDENTIAL"
                        else -> "BIOMETRIC_VERIFIED"
                    }
                    onResult(
                        FingerprintCheckState(
                            verified = true,
                            authenticatorMethod = authMethod,
                            hardwareStatus = statusLabel,
                            detail = "Human presence verified via $authMethod ($statusLabel).",
                            capturedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(
                        FingerprintCheckState(
                            verified = false,
                            authenticatorMethod = "ERROR_$errorCode",
                            hardwareStatus = statusLabel,
                            detail = "Biometric prompt failed/cancelled: $errString",
                            capturedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }

                override fun onAuthenticationFailed() {
                    onResult(
                        FingerprintCheckState(
                            verified = false,
                            authenticatorMethod = "REJECTED",
                            hardwareStatus = statusLabel,
                            detail = "Fingerprint/biometric did not match enrolled credential.",
                            capturedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("SWI Human Fingerprint Verification")
            .setSubtitle("Confirm human operator identity for machine binding proof")
            .setAllowedAuthenticators(STRONG_OR_CREDENTIAL)
            .build()

        prompt.authenticate(promptInfo)
    }
}
