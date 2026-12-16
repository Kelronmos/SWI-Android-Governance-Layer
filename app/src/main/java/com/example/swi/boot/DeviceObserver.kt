package com.example.swi.boot

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.swi.core.CheckStatus
import com.example.swi.sentinel.SentinelVerifier

data class DeviceObservation(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val androidApi: Int,
    val supportedAbis: List<String>,
    val primaryAbi: String,
    val appVersionName: String,
    val appVersionCode: Long,
    val applicationId: String,
    val apkSigningSha256: String,
    val notificationPermissionGranted: Boolean,
    val notificationsEnabledInSystem: Boolean,
    val backgroundRestricted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val networkStateLabel: String,
    val checkStatus: CheckStatus,
    val limitations: List<String>
)

class DeviceObserver(private val context: Context) {

    fun observe(): DeviceObservation {
        val packageInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
            }
        }.getOrNull()

        val versionName = packageInfo?.versionName ?: "UNKNOWN"
        val versionCode = if (packageInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        } else {
            -1L
        }

        val signingSha256 = extractApkSigningSha256(packageInfo)

        val postNotificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val notificationsEnabled = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)

        val backgroundRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                am?.isBackgroundRestricted ?: false
            }.getOrDefault(false)
        } else {
            false
        }

        val ignoringBatteryOptimizations = runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        }.getOrDefault(false)

        val networkState = observeNetworkState()

        val limitations = buildList {
            add("Ordinary Android metadata only; hardware root-of-trust and Samsung Verified Boot are not verifiable from user space.")
            add("Absence of common root indicators does not prove device integrity.")
            add("Device model does not establish human identity or device ownership.")
            if (backgroundRestricted) {
                add("Android/OEM background restriction is active for this app; boot-time WorkManager execution may be deferred.")
            }
        }

        return DeviceObservation(
            manufacturer = Build.MANUFACTURER ?: "UNKNOWN",
            model = Build.MODEL ?: "UNKNOWN",
            androidRelease = Build.VERSION.RELEASE ?: "UNKNOWN",
            androidApi = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
            primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull() ?: "UNKNOWN",
            appVersionName = versionName,
            appVersionCode = versionCode,
            applicationId = context.packageName,
            apkSigningSha256 = signingSha256,
            notificationPermissionGranted = postNotificationsGranted,
            notificationsEnabledInSystem = notificationsEnabled,
            backgroundRestricted = backgroundRestricted,
            ignoringBatteryOptimizations = ignoringBatteryOptimizations,
            networkStateLabel = networkState,
            checkStatus = CheckStatus.PASS,
            limitations = limitations
        )
    }

    private fun extractApkSigningSha256(packageInfo: android.content.pm.PackageInfo?): String {
        if (packageInfo == null) return "UNKNOWN"
        return runCatching {
            val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = packageInfo.signingInfo
                val sig = signingInfo?.apkContentsSigners?.firstOrNull()
                    ?: signingInfo?.signingCertificateHistory?.firstOrNull()
                sig?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                packageInfo.signatures?.firstOrNull()?.toByteArray()
            }
            if (bytes != null) {
                SentinelVerifier.computeSha256Bytes(bytes)
            } else {
                "UNSIGNED_OR_UNAVAILABLE"
            }
        }.getOrDefault("UNKNOWN")
    }

    private fun observeNetworkState(): String {
        return runCatching {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_NETWORK_STATE
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPermission) {
                return "PERMISSION_MISSING"
            }
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "UNAVAILABLE"
            val network = cm.activeNetwork ?: return "OFFLINE"
            val caps = cm.getNetworkCapabilities(network) ?: return "OFFLINE"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI_CONNECTED"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR_CONNECTED"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET_CONNECTED"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN_CONNECTED"
                else -> "OTHER_TRANSPORT"
            }
        }.getOrDefault("UNKNOWN")
    }
}
