package com.example.swi.registry

import android.os.Build
import com.example.swi.core.IntegrationStatus

data class PlatformAdapterInfo(
    val target: PlatformTarget,
    val supportedFormats: List<String>,
    val connectionStatus: IntegrationStatus,
    val privilegeBoundary: String,
    val diagnosticSummary: String
)

data class AdapterOperationResult(
    val target: PlatformTarget,
    val status: IntegrationStatus,
    val executed: Boolean,
    val detail: String
)

interface PlatformAdapter {
    val target: PlatformTarget
    fun inspectCapability(): PlatformAdapterInfo
    fun checkCompatibility(capability: RegistryCapability): Pair<Boolean, String>
    fun handoffInstall(capability: RegistryCapability): AdapterOperationResult
    fun handoffUninstall(capability: RegistryCapability): AdapterOperationResult
}

class AndroidPlatformAdapter : PlatformAdapter {
    override val target = PlatformTarget.ANDROID

    override fun inspectCapability(): PlatformAdapterInfo {
        return PlatformAdapterInfo(
            target = target,
            supportedFormats = target.supportedFormats,
            connectionStatus = IntegrationStatus.CONNECTED,
            privilegeBoundary = "Android user-space PackageInstaller handoff only; no root, no silent background install, no bootloader access.",
            diagnosticSummary = "Active on ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT}, ABI ${Build.SUPPORTED_ABIS?.firstOrNull() ?: "UNKNOWN"})."
        )
    }

    override fun checkCompatibility(capability: RegistryCapability): Pair<Boolean, String> {
        val pkg = capability.platformPackages.firstOrNull { it.platform == PlatformTarget.ANDROID }
            ?: return false to "No Android package descriptor registered for ${capability.canonicalId}."

        val hostAbis = Build.SUPPORTED_ABIS?.toSet().orEmpty()
        if (pkg.supportedAbis.isNotEmpty() && hostAbis.isNotEmpty() && pkg.supportedAbis.none { it in hostAbis }) {
            return false to "ABI mismatch: package requires ${pkg.supportedAbis}, device supports $hostAbis."
        }
        return true to "Android package descriptor (${pkg.packageFormat}) matches host ABI constraints."
    }

    override fun handoffInstall(capability: RegistryCapability): AdapterOperationResult {
        val pkg = capability.platformPackages.firstOrNull { it.platform == PlatformTarget.ANDROID }
            ?: return AdapterOperationResult(
                target = target,
                status = IntegrationStatus.UNSUPPORTED,
                executed = false,
                detail = "No Android package descriptor available."
            )
        return if (pkg.packageUrl.startsWith("local://org.swi.universal")) {
            AdapterOperationResult(
                target = target,
                status = IntegrationStatus.CONNECTED,
                executed = false,
                detail = "Host application is already installed locally; external PackageInstaller handoff not invoked."
            )
        } else {
            AdapterOperationResult(
                target = target,
                status = IntegrationStatus.NOT_CONNECTED,
                executed = false,
                detail = "Authoritative signed APK artifact not downloaded; PackageInstaller handoff held."
            )
        }
    }

    override fun handoffUninstall(capability: RegistryCapability): AdapterOperationResult {
        return AdapterOperationResult(
            target = target,
            status = IntegrationStatus.CONNECTED,
            executed = false,
            detail = "Uninstall requires Android ACTION_DELETE user confirmation; silent removal is not permitted."
        )
    }
}

class RemotePlatformAdapter(
    override val target: PlatformTarget,
    private val boundaryNote: String,
    private val diagnosticNote: String
) : PlatformAdapter {

    override fun inspectCapability(): PlatformAdapterInfo {
        return PlatformAdapterInfo(
            target = target,
            supportedFormats = target.supportedFormats,
            connectionStatus = IntegrationStatus.NOT_CONNECTED,
            privilegeBoundary = boundaryNote,
            diagnosticSummary = diagnosticNote
        )
    }

    override fun checkCompatibility(capability: RegistryCapability): Pair<Boolean, String> {
        val pkg = capability.platformPackages.firstOrNull { it.platform == target }
            ?: return false to "No ${target.displayName} package descriptor registered."
        return true to "Descriptor present (${pkg.packageFormat}), remote verification NOT_CONNECTED."
    }

    override fun handoffInstall(capability: RegistryCapability): AdapterOperationResult {
        return AdapterOperationResult(
            target = target,
            status = IntegrationStatus.UNSUPPORTED,
            executed = false,
            detail = "Android client cannot install ${target.displayName} packages directly; authenticated ${target.displayName} management agent is NOT_CONNECTED."
        )
    }

    override fun handoffUninstall(capability: RegistryCapability): AdapterOperationResult {
        return AdapterOperationResult(
            target = target,
            status = IntegrationStatus.UNSUPPORTED,
            executed = false,
            detail = "Remote ${target.displayName} agent is NOT_CONNECTED; local Android client cannot remove remote OS packages."
        )
    }
}

class PlatformAdapterRegistry {
    private val adapters: Map<PlatformTarget, PlatformAdapter> = mapOf(
        PlatformTarget.ANDROID to AndroidPlatformAdapter(),
        PlatformTarget.WINDOWS to RemotePlatformAdapter(
            target = PlatformTarget.WINDOWS,
            boundaryNote = "Requires authenticated Windows management agent; Android APK cannot invoke MSIX/MSI/EXE installers remotely.",
            diagnosticNote = "Windows service diagnostics NOT_CONNECTED."
        ),
        PlatformTarget.LINUX to RemotePlatformAdapter(
            target = PlatformTarget.LINUX,
            boundaryNote = "Requires authorized Linux package/service agent for DEB/RPM/AppImage.",
            diagnosticNote = "Linux host diagnostics NOT_CONNECTED."
        ),
        PlatformTarget.KALI_LINUX to RemotePlatformAdapter(
            target = PlatformTarget.KALI_LINUX,
            boundaryNote = "Explicit CLI/DEB/Python privilege boundaries enforced on target host; no remote privilege escalation.",
            diagnosticNote = "Kali environment NOT_CONNECTED."
        ),
        PlatformTarget.MACOS to RemotePlatformAdapter(
            target = PlatformTarget.MACOS,
            boundaryNote = "Subject to macOS Gatekeeper and notarization; cannot bypass OS security.",
            diagnosticNote = "macOS agent NOT_CONNECTED."
        ),
        PlatformTarget.IOS to RemotePlatformAdapter(
            target = PlatformTarget.IOS,
            boundaryNote = "Subject to iOS sandbox, App Store, and MDM/managed distribution rules.",
            diagnosticNote = "iOS companion NOT_CONNECTED (UNSUPPORTED on Android host)."
        )
    )

    fun allAdapters(): List<PlatformAdapter> = PlatformTarget.entries.mapNotNull { adapters[it] }

    fun get(target: PlatformTarget): PlatformAdapter = adapters.getValue(target)
}
