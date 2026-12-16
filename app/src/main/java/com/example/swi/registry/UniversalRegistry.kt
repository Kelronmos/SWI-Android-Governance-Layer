package com.example.swi.registry

import com.example.swi.sentinel.SentinelVerifier

enum class PlatformTarget(val displayName: String, val supportedFormats: List<String>) {
    ANDROID("Android", listOf("APK", "AAB")),
    WINDOWS("Windows", listOf("MSIX", "MSI", "EXE")),
    LINUX("Linux", listOf("DEB", "RPM", "AppImage")),
    KALI_LINUX("Kali Linux", listOf("DEB", "Python package", "CLI package")),
    MACOS("macOS", listOf("PKG", "DMG", "App Store")),
    IOS("iOS", listOf("App Store", "Managed distribution", "IPA"))
}

enum class RegistryState {
    NOT_REGISTERED,
    DISCOVERED,
    REGISTERED,
    VERIFICATION_PENDING,
    VERIFIED,
    INCOMPATIBLE,
    UNAVAILABLE,
    UNKNOWN,
    REVOKED
}

enum class ComponentLifecycleState {
    DISCOVERED,
    REGISTERED,
    IDENTIFIED,
    VERIFIED,
    COMPATIBLE,
    INSTALLABLE,
    INSTALLED,
    UPDATE_AVAILABLE,
    UPDATE_AUTHORIZED,
    UPDATED,
    REMOVAL_REQUESTED,
    REMOVED
}

enum class SignatureStatus {
    SIGNED_VERIFIED,
    UNSIGNED,
    SIGNATURE_MISSING,
    SIGNATURE_INVALID,
    PROVENANCE_INVALID
}

data class PlatformPackageDescriptor(
    val platform: PlatformTarget,
    val packageFormat: String,
    val packageUrl: String,
    val packageSha256: String,
    val signatureStatus: SignatureStatus,
    val minOsVersion: String,
    val supportedAbis: List<String> = emptyList(),
    val installMethod: String,
    val uninstallInstructions: String
)

data class RegistryCapability(
    val canonicalId: String,
    val displayName: String,
    val description: String,
    val category: String,
    val authoritativeRepo: String,
    val sourceOwner: String,
    val version: String,
    val versionCode: Int,
    val releaseChannel: String,
    val dependencies: List<String>,
    val requiredPermissions: List<String>,
    val provenance: String,
    val buildEvidence: String,
    val testEvidence: String,
    val installInstructions: String,
    val updateInstructions: String,
    val rollbackInstructions: String,
    val uninstallInstructions: String,
    val dataRetentionPolicy: String,
    val updatePolicy: String,
    val lastVerificationMs: Long?,
    val registryState: RegistryState,
    val lifecycleState: ComponentLifecycleState,
    val platformPackages: List<PlatformPackageDescriptor>,
    val priorTrustedVersion: String? = null,
    val priorTrustedSha256: String? = null
)

sealed class RegistryMutationResult {
    data class Success(val capability: RegistryCapability) : RegistryMutationResult()
    data class Rejected(val reason: String) : RegistryMutationResult()
}

data class ManifestVerificationResult(
    val verified: Boolean,
    val registryState: RegistryState,
    val reason: String
)

/**
 * Universal Component Registry enforcing ONE_CAPABILITY = ONE_CANONICAL_IDENTITY.
 * Prevents duplicate logical assets across platforms, rejects unsigned/revoked manifests,
 * and ensures a SHA-256 match alone never grants publisher verification.
 */
class UniversalRegistry {
    private val lock = Any()
    private val capabilities = linkedMapOf<String, RegistryCapability>()

    init {
        seedBaselineCapabilities()
    }

    fun listAll(): List<RegistryCapability> = synchronized(lock) {
        capabilities.values.toList()
    }

    fun getById(canonicalId: String): RegistryCapability? = synchronized(lock) {
        capabilities[canonicalId]
    }

    fun register(capability: RegistryCapability): RegistryMutationResult = synchronized(lock) {
        if (capability.canonicalId.isBlank() || capability.displayName.isBlank()) {
            return RegistryMutationResult.Rejected("Invalid manifest: canonicalId and displayName are required.")
        }
        if (capability.authoritativeRepo.isBlank() || capability.sourceOwner.isBlank()) {
            return RegistryMutationResult.Rejected("Invalid manifest: authoritativeRepo and sourceOwner are required.")
        }
        val existing = capabilities[capability.canonicalId]
        if (existing != null) {
            if (existing.registryState == RegistryState.REVOKED) {
                return RegistryMutationResult.Rejected(
                    "Capability ${capability.canonicalId} is REVOKED and cannot be re-registered without revocation clearance."
                )
            }
            if (existing.version == capability.version && existing.versionCode == capability.versionCode) {
                return RegistryMutationResult.Rejected(
                    "Duplicate canonical identity detected: ${capability.canonicalId} v${capability.version} already registered."
                )
            }
            if (capability.versionCode < existing.versionCode) {
                return RegistryMutationResult.Rejected(
                    "Version conflict / downgrade rejected for ${capability.canonicalId}: ${capability.versionCode} < ${existing.versionCode}."
                )
            }
        }
        if (capability.platformPackages.isEmpty()) {
            return RegistryMutationResult.Rejected("Invalid manifest: at least one platform package descriptor is required.")
        }

        // Enforce that a component never enters as VERIFIED solely by registration.
        val normalized = capability.copy(
            registryState = if (capability.registryState == RegistryState.VERIFIED) {
                RegistryState.VERIFICATION_PENDING
            } else {
                capability.registryState
            }
        )
        capabilities[capability.canonicalId] = normalized
        return RegistryMutationResult.Success(normalized)
    }

    fun revoke(canonicalId: String, reason: String): RegistryMutationResult = synchronized(lock) {
        val existing = capabilities[canonicalId]
            ?: return RegistryMutationResult.Rejected("Component $canonicalId not found.")
        val updated = existing.copy(
            registryState = RegistryState.REVOKED,
            testEvidence = "REVOKED: $reason"
        )
        capabilities[canonicalId] = updated
        return RegistryMutationResult.Success(updated)
    }

    fun verifyPackageManifest(
        canonicalId: String,
        platform: PlatformTarget,
        actualPackageBytes: ByteArray? = null,
        observedSha256: String? = null
    ): ManifestVerificationResult = synchronized(lock) {
        val capability = capabilities[canonicalId]
            ?: return ManifestVerificationResult(
                verified = false,
                registryState = RegistryState.NOT_REGISTERED,
                reason = "Component $canonicalId is not registered."
            )

        if (capability.registryState == RegistryState.REVOKED) {
            return ManifestVerificationResult(
                verified = false,
                registryState = RegistryState.REVOKED,
                reason = "Component $canonicalId is REVOKED."
            )
        }

        val pkg = capability.platformPackages.firstOrNull { it.platform == platform }
            ?: return ManifestVerificationResult(
                verified = false,
                registryState = RegistryState.INCOMPATIBLE,
                reason = "No package descriptor for platform ${platform.displayName}."
            )

        if (pkg.signatureStatus != SignatureStatus.SIGNED_VERIFIED) {
            return ManifestVerificationResult(
                verified = false,
                registryState = RegistryState.UNKNOWN,
                reason = "Signature check failed (${pkg.signatureStatus}). A SHA-256 hash alone does not verify publisher identity."
            )
        }

        if (capability.provenance.isBlank() || capability.provenance.contains("INVALID", ignoreCase = true)) {
            return ManifestVerificationResult(
                verified = false,
                registryState = RegistryState.UNKNOWN,
                reason = "Invalid or missing provenance metadata."
            )
        }

        val computedHash = when {
            actualPackageBytes != null -> SentinelVerifier.computeSha256Bytes(actualPackageBytes)
            observedSha256 != null -> observedSha256
            else -> null
        }

        if (computedHash == null || pkg.packageSha256.length != 64) {
            return ManifestVerificationResult(
                verified = false,
                registryState = RegistryState.UNKNOWN,
                reason = "Package bytes or valid 64-char SHA-256 digest unavailable for verification."
            )
        }

        if (!computedHash.equals(pkg.packageSha256, ignoreCase = true)) {
            return ManifestVerificationResult(
                verified = false,
                registryState = RegistryState.INCOMPATIBLE,
                reason = "SHA-256 mismatch: expected ${pkg.packageSha256.take(12)}..., got ${computedHash.take(12)}..."
            )
        }

        val updated = capability.copy(
            registryState = RegistryState.VERIFIED,
            lifecycleState = if (capability.lifecycleState == ComponentLifecycleState.INSTALLED) {
                ComponentLifecycleState.INSTALLED
            } else {
                ComponentLifecycleState.VERIFIED
            }
        )
        capabilities[canonicalId] = updated
        return ManifestVerificationResult(
            verified = true,
            registryState = RegistryState.VERIFIED,
            reason = "Signed manifest, provenance, and SHA-256 verified for ${capability.canonicalId}."
        )
    }

    private fun seedBaselineCapabilities() {
        capabilities["org.swi.universal.dashboard"] = RegistryCapability(
            canonicalId = "org.swi.universal.dashboard",
            displayName = "SWI Universal Dashboard",
            description = "Core SWI management interface, local bounded boot diagnostics, and authority boundary inspector.",
            category = "Core Management",
            authoritativeRepo = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD",
            sourceOwner = "Trusts Motion / Kelronmos",
            version = "0.2.0",
            versionCode = 2,
            releaseChannel = "prototype-debug",
            dependencies = emptyList(),
            requiredPermissions = listOf("RECEIVE_BOOT_COMPLETED", "POST_NOTIFICATIONS"),
            provenance = "Local Android Debug Build (org.swi.universal)",
            buildEvidence = "Gradle debug build pipeline",
            testEvidence = "Local unit & Robolectric verification",
            installInstructions = "Installed locally as org.swi.universal Android package.",
            updateInstructions = "Compare release manifest, verify signature and SHA-256, obtain JOE approval, hand off via Android PackageInstaller.",
            rollbackInstructions = "Restore prior verified 0.1.0 artifact after JOE confirmation; user data preserved.",
            uninstallInstructions = "Standard Android Settings -> Apps -> SWI Universal -> Uninstall, or use Uninstall Manager.",
            dataRetentionPolicy = "App-private audit and diagnostic logs retained locally until user exports or clears.",
            updatePolicy = "Explicit human approval required; automatic silent upgrades prohibited.",
            lastVerificationMs = null,
            registryState = RegistryState.REGISTERED,
            lifecycleState = ComponentLifecycleState.INSTALLED,
            platformPackages = listOf(
                PlatformPackageDescriptor(
                    platform = PlatformTarget.ANDROID,
                    packageFormat = "APK",
                    packageUrl = "local://org.swi.universal/0.2.0/app-debug.apk",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.UNSIGNED,
                    minOsVersion = "Android 7.0 (API 24); target SM-A127F Android 13",
                    supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
                    installMethod = "Android PackageInstaller handoff",
                    uninstallInstructions = "Standard Android app uninstall"
                ),
                PlatformPackageDescriptor(
                    platform = PlatformTarget.WINDOWS,
                    packageFormat = "MSIX",
                    packageUrl = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD/releases/unconfigured",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.SIGNATURE_MISSING,
                    minOsVersion = "Windows 10/11",
                    installMethod = "Authenticated Windows Management Agent (NOT_CONNECTED)",
                    uninstallInstructions = "Windows Apps & Features"
                ),
                PlatformPackageDescriptor(
                    platform = PlatformTarget.LINUX,
                    packageFormat = "AppImage",
                    packageUrl = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD/releases/unconfigured",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.SIGNATURE_MISSING,
                    minOsVersion = "Linux x86_64 / arm64",
                    installMethod = "Authenticated Linux Agent / DEB / RPM (NOT_CONNECTED)",
                    uninstallInstructions = "apt remove / rpm -e / delete AppImage"
                )
            ),
            priorTrustedVersion = "0.1.0",
            priorTrustedSha256 = null
        )

        capabilities["org.swi.sentinel"] = RegistryCapability(
            canonicalId = "org.swi.sentinel",
            displayName = "SWI Sentinel Observer",
            description = "Separately versioned device & evidence observer. Preserves evidence chains without claiming execution authority.",
            category = "Observation & Evidence",
            authoritativeRepo = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD",
            sourceOwner = "Trusts Motion / Kelronmos",
            version = "0.1.0",
            versionCode = 1,
            releaseChannel = "external-unconnected",
            dependencies = emptyList(),
            requiredPermissions = listOf("Permission-scoped IPC (not yet connected)"),
            provenance = "Separate Sentinel workspace (untouched by Android client)",
            buildEvidence = "External repository inspection pending",
            testEvidence = "NOT_CONNECTED",
            installInstructions = "Requires explicit permission-scoped IPC bridge; Termux private files are not directly accessible from APK.",
            updateInstructions = "Managed independently in Sentinel repository.",
            rollbackInstructions = "Preserve existing evidence files and hashes; never silently reset.",
            uninstallInstructions = "Disable IPC bridge in SWI Settings.",
            dataRetentionPolicy = "Existing evidence files and SHA-256 manifests preserved read-only.",
            updatePolicy = "Manual verification only.",
            lastVerificationMs = null,
            registryState = RegistryState.UNAVAILABLE,
            lifecycleState = ComponentLifecycleState.REGISTERED,
            platformPackages = listOf(
                PlatformPackageDescriptor(
                    platform = PlatformTarget.KALI_LINUX,
                    packageFormat = "Python package",
                    packageUrl = "local://sentinel/unconnected",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.SIGNATURE_MISSING,
                    minOsVersion = "Kali Linux / Python 3.11+",
                    installMethod = "Explicit CLI/venv install (NOT_CONNECTED from Android)",
                    uninstallInstructions = "pip uninstall swi-sentinel"
                ),
                PlatformPackageDescriptor(
                    platform = PlatformTarget.ANDROID,
                    packageFormat = "APK",
                    packageUrl = "local://sentinel/not-bundled",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.SIGNATURE_MISSING,
                    minOsVersion = "Android 13",
                    installMethod = "NOT_CONNECTED",
                    uninstallInstructions = "N/A"
                )
            )
        )

        capabilities["org.swi.joe.authority"] = RegistryCapability(
            canonicalId = "org.swi.joe.authority",
            displayName = "JOE Human Authority Service",
            description = "Human authority, consent, scope, nonce, and expiry enforcement boundary.",
            category = "Security & Authority",
            authoritativeRepo = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD",
            sourceOwner = "Trusts Motion / Kelronmos",
            version = "0.1.0",
            versionCode = 1,
            releaseChannel = "local-policy-engine",
            dependencies = listOf("org.swi.universal.dashboard"),
            requiredPermissions = listOf("Authenticated human identity & fresh evidence"),
            provenance = "Local deterministic policy evaluator + remote service boundary (NOT_CONNECTED)",
            buildEvidence = "In-process Kotlin policy engine",
            testEvidence = "Authority unit tests",
            installInstructions = "Embedded policy evaluator active; remote JOE server endpoint NOT_CONNECTED.",
            updateInstructions = "Requires signed release manifest and human verification.",
            rollbackInstructions = "Revoke issued grants and fall back to HOLD/REFUSE default.",
            uninstallInstructions = "Revokes local authority cache without deleting audit records.",
            dataRetentionPolicy = "Consumed nonces and revocation list retained for replay prevention.",
            updatePolicy = "Human approval mandatory.",
            lastVerificationMs = null,
            registryState = RegistryState.VERIFICATION_PENDING,
            lifecycleState = ComponentLifecycleState.IDENTIFIED,
            platformPackages = listOf(
                PlatformPackageDescriptor(
                    platform = PlatformTarget.LINUX,
                    packageFormat = "DEB",
                    packageUrl = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD/joe/unconfigured",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.SIGNATURE_MISSING,
                    minOsVersion = "Debian / Ubuntu / Linux",
                    installMethod = "Remote authority service (NOT_CONNECTED)",
                    uninstallInstructions = "dpkg -r swi-joe"
                ),
                PlatformPackageDescriptor(
                    platform = PlatformTarget.MACOS,
                    packageFormat = "PKG",
                    packageUrl = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD/joe/unconfigured",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.SIGNATURE_MISSING,
                    minOsVersion = "macOS 13+",
                    installMethod = "Gatekeeper signed PKG (NOT_CONNECTED)",
                    uninstallInstructions = "pkgutil --forget org.swi.joe"
                ),
                PlatformPackageDescriptor(
                    platform = PlatformTarget.IOS,
                    packageFormat = "App Store",
                    packageUrl = "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD/joe/unconfigured",
                    packageSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                    signatureStatus = SignatureStatus.SIGNATURE_MISSING,
                    minOsVersion = "iOS 16+",
                    installMethod = "App Store / Managed distribution (UNSUPPORTED on Android)",
                    uninstallInstructions = "iOS Home Screen remove"
                )
            )
        )
    }
}
