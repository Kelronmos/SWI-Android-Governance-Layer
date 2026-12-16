package com.example.swi.security

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.swi.core.IntegrationStatus
import java.security.KeyStore

data class AlitaHardwareReport(
    val status: IntegrationStatus,
    val androidKeyStoreAvailable: Boolean,
    val hardwareKeystoreFeature: Boolean,
    val strongBoxAvailable: Boolean,
    val deviceLockScreenSecure: Boolean,
    val biometricStrongReady: Boolean,
    val kernelGuardStatus: IntegrationStatus,
    val scopeSummary: String,
    val limitations: List<String>
)

/**
 * On-device ALITA hardware trust probe using real Android Keystore, PackageManager hardware features,
 * KeyguardManager, and BiometricManager checks.
 * Clearly distinguishes on-device Android security posture from kernel/HSM drivers (NOT_CONNECTED).
 */
class AlitaHardwareProbe(private val context: Context) {

    fun probe(): AlitaHardwareReport {
        val pm = context.packageManager
        val keyStoreOk = runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            true
        }.getOrDefault(false)

        val hwKeystore = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSystemFeature(PackageManager.FEATURE_HARDWARE_KEYSTORE)
        } else {
            keyStoreOk
        }
        val strongBox = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        } else {
            false
        }
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val lockSecure = km?.isDeviceSecure == true
        val (_, bioReady) = FingerprintHumanVerifier.probeStatus(context)

        val connected = keyStoreOk
        return AlitaHardwareReport(
            status = if (connected) IntegrationStatus.CONNECTED else IntegrationStatus.NOT_CONNECTED,
            androidKeyStoreAvailable = keyStoreOk,
            hardwareKeystoreFeature = hwKeystore,
            strongBoxAvailable = strongBox,
            deviceLockScreenSecure = lockSecure,
            biometricStrongReady = bioReady,
            kernelGuardStatus = IntegrationStatus.NOT_CONNECTED,
            scopeSummary = if (connected) {
                "AndroidKeyStore TEE probe CONNECTED (strongBox=$strongBox, lockSecure=$lockSecure); OS kernel guard NOT_CONNECTED"
            } else {
                "AndroidKeyStore unavailable; hardware guard NOT_CONNECTED"
            },
            limitations = listOf(
                "Android user-space KeyStore probe cannot enforce OS kernel or bootloader security.",
                "External hardware security module / kernel ALITA driver remains NOT_CONNECTED."
            )
        )
    }
}
