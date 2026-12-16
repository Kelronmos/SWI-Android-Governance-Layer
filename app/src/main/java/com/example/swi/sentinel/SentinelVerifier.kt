package com.example.swi.sentinel

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.swi.core.CheckStatus
import com.example.swi.core.EvidenceState
import com.example.swi.core.IntegrationStatus
import java.io.File
import java.security.MessageDigest

data class SentinelEvidenceItem(
    val fileName: String,
    val recordedSha256: String?,
    val computedSha256: String?,
    val state: EvidenceState,
    val note: String
)

data class SentinelVerificationReport(
    val integrationStatus: IntegrationStatus,
    val sentinelCheckStatus: CheckStatus,
    val evidenceCheckStatus: CheckStatus,
    val termuxInstalled: Boolean,
    val evidenceDirectoryPath: String,
    val evidenceItems: List<SentinelEvidenceItem>,
    val limitations: List<String>
)

data class CekReconciliationReport(
    val claimedState: String,
    val establishedState: EvidenceState,
    val discrepancySummary: String
)

/**
 * Verifies Sentinel integration boundaries and local Sentinel evidence integrity
 * without modifying or fabricating evidence files.
 */
class SentinelVerifier(private val context: Context) {

    fun verify(evidenceDirOverride: File? = null): SentinelVerificationReport {
        val termuxInstalled = isPackageInstalled("com.termux")
        val evidenceDir = evidenceDirOverride ?: File(context.filesDir, "sentinel_evidence")
        val manifestFile = File(evidenceDir, "manifest.sha256")
        val items = mutableListOf<SentinelEvidenceItem>()
        val limitations = mutableListOf(
            "External Sentinel Python runtime is not embedded in this APK.",
            "Android applications cannot execute private Termux scripts without explicit, permission-scoped IPC.",
            "A local SHA-256 match proves content identity against the recorded hash only; it does not establish publisher authority."
        )

        val integrationStatus = IntegrationStatus.NOT_CONNECTED
        val sentinelCheckStatus = CheckStatus.NOT_CONNECTED

        val evidenceCheckStatus: CheckStatus = when {
            !evidenceDir.exists() || !manifestFile.exists() -> {
                limitations.add("No local Sentinel evidence manifest found at ${manifestFile.name}; evidence integrity is UNKNOWN.")
                CheckStatus.UNKNOWN
            }
            else -> {
                val manifestEntries = parseSha256Manifest(manifestFile)
                if (manifestEntries.isEmpty()) {
                    limitations.add("Evidence manifest ${manifestFile.name} contains no verifiable entries.")
                    CheckStatus.UNKNOWN
                } else {
                    var anyFailed = false
                    var anyUnknown = false
                    for ((fileName, expectedHash) in manifestEntries) {
                        val target = File(evidenceDir, fileName)
                        if (!target.exists() || !target.isFile) {
                            anyFailed = true
                            items.add(
                                SentinelEvidenceItem(
                                    fileName = fileName,
                                    recordedSha256 = expectedHash,
                                    computedSha256 = null,
                                    state = EvidenceState.FAILED,
                                    note = "Referenced evidence file is missing."
                                )
                            )
                        } else {
                            val computed = computeSha256(target)
                            if (computed.equals(expectedHash, ignoreCase = true)) {
                                items.add(
                                    SentinelEvidenceItem(
                                        fileName = fileName,
                                        recordedSha256 = expectedHash,
                                        computedSha256 = computed,
                                        state = EvidenceState.VERIFIED,
                                        note = "SHA-256 matches recorded manifest hash (integrity verified, authority separate)."
                                    )
                                )
                            } else {
                                anyFailed = true
                                items.add(
                                    SentinelEvidenceItem(
                                        fileName = fileName,
                                        recordedSha256 = expectedHash,
                                        computedSha256 = computed,
                                        state = EvidenceState.FAILED,
                                        note = "SHA-256 mismatch detected; evidence file preserved untouched."
                                    )
                                )
                            }
                        }
                    }
                    when {
                        anyFailed -> CheckStatus.FAIL
                        anyUnknown -> CheckStatus.UNKNOWN
                        else -> CheckStatus.PASS
                    }
                }
            }
        }

        return SentinelVerificationReport(
            integrationStatus = integrationStatus,
            sentinelCheckStatus = sentinelCheckStatus,
            evidenceCheckStatus = evidenceCheckStatus,
            termuxInstalled = termuxInstalled,
            evidenceDirectoryPath = evidenceDir.absolutePath,
            evidenceItems = items,
            limitations = limitations
        )
    }

    fun reconcileWithCek(report: SentinelVerificationReport): List<CekReconciliationReport> {
        return listOf(
            CekReconciliationReport(
                claimedState = "External Sentinel Daemon",
                establishedState = EvidenceState.NOT_CONNECTED,
                discrepancySummary = if (report.termuxInstalled) {
                    "Termux package observed, but no verified Sentinel IPC contract is connected."
                } else {
                    "Sentinel integration is NOT_CONNECTED; local APK does not assume external inspection."
                }
            ),
            CekReconciliationReport(
                claimedState = "Local Sentinel Evidence Chain",
                establishedState = when (report.evidenceCheckStatus) {
                    CheckStatus.PASS -> EvidenceState.VERIFIED
                    CheckStatus.FAIL -> EvidenceState.FAILED
                    CheckStatus.NOT_CONNECTED -> EvidenceState.NOT_CONNECTED
                    CheckStatus.UNKNOWN, CheckStatus.NOT_RUN -> EvidenceState.UNKNOWN
                },
                discrepancySummary = if (report.evidenceItems.isEmpty()) {
                    "No local manifest.sha256 verified; state remains UNKNOWN rather than PASS."
                } else {
                    "Evaluated ${report.evidenceItems.size} local evidence item(s) without mutating source files."
                }
            )
        )
    }

    private fun parseSha256Manifest(manifestFile: File): List<Pair<String, String>> {
        return runCatching {
            manifestFile.readLines()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .mapNotNull { line ->
                    val parts = line.split(Regex("\\s+"), limit = 2)
                    if (parts.size == 2 && parts[0].length == 64) {
                        parts[1].removePrefix("*") to parts[0]
                    } else {
                        null
                    }
                }
        }.getOrDefault(emptyList())
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Explicit on-device test fixture helper: writes a local diagnostic snapshot and
     * SHA-256 manifest inside app-private filesDir/sentinel_evidence so users can test
     * real SHA-256 verification on-device when no external Sentinel bundle exists.
     */
    fun createLocalTestEvidenceSnapshot(deviceModel: String, androidApi: Int) {
        val dir = File(context.filesDir, "sentinel_evidence").apply { mkdirs() }
        val payload = File(dir, "local_device_snapshot.json")
        payload.writeText(
            """{"fixture":"local_on_device_test","model":"$deviceModel","api":$androidApi,"authority":"NOT_GRANTED"}"""
        )
        val sha = computeSha256(payload)
        File(dir, "manifest.sha256").writeText("$sha  local_device_snapshot.json\n")
    }

    fun simulateLocalTamperForTest(): Boolean {
        val dir = File(context.filesDir, "sentinel_evidence")
        val payload = File(dir, "local_device_snapshot.json")
        if (!payload.exists()) return false
        payload.appendText("\n/* tampered_for_verification_test */")
        return true
    }

    fun clearLocalTestEvidence() {
        val dir = File(context.filesDir, "sentinel_evidence")
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    companion object {
        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                var read = input.read(buffer)
                while (read > 0) {
                    digest.update(buffer, 0, read)
                    read = input.read(buffer)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun computeSha256Bytes(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(bytes).joinToString("") { "%02x".format(it) }
        }
    }
}
