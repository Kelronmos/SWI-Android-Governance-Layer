package com.example.swi.security

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.print.PrintHelper
import com.example.swi.core.IntegrationStatus

data class FireflyRouteSnapshot(
    val status: IntegrationStatus,
    val activeNetworkTransport: String,
    val externalDisplayCount: Int,
    val shareTargetsResolved: Int,
    val printSubsystemSupported: Boolean,
    val scopeSummary: String
)

/**
 * Connects Firefly's local on-device observation & routing channels (network transport,
 * external displays, Android Sharesheet targets, and Print Spooler availability).
 *
 * Non-negotiable invariant: FIREFLY_ROUTE != PERMISSION.
 * Firefly can NEVER approve, permit, or trigger privileged execution.
 */
class FireflyLocalRouter(private val context: Context) {

    fun inspectRoutes(): FireflyRouteSnapshot {
        val transport = observeNetworkTransport()
        val displays = QrTransportManager.discoverExternalDisplays(context).size
        val shareIntent = Intent(Intent.ACTION_SEND).apply { type = "image/png" }
        val shareCount = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(shareIntent, PackageManager.MATCH_DEFAULT_ONLY).size
        }.getOrDefault(0)
        val printSupported = PrintHelper.systemSupportsPrint()

        return FireflyRouteSnapshot(
            status = IntegrationStatus.CONNECTED,
            activeNetworkTransport = transport,
            externalDisplayCount = displays,
            shareTargetsResolved = shareCount,
            printSubsystemSupported = printSupported,
            scopeSummary = "Local Android router CONNECTED ($transport, $displays ext display, $shareCount share targets, print=$printSupported); zero approval authority"
        )
    }

    private fun observeNetworkTransport(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "CM_UNAVAILABLE"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return "OFFLINE") ?: return "NO_CAPABILITIES"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "OTHER_TRANSPORT"
        }
    }
}
