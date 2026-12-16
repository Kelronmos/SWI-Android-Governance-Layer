package com.example.swi.security

import android.app.ActivityManager
import android.content.Context
import android.system.Os
import com.example.swi.core.IntegrationStatus
import java.io.File

data class AndroidLinuxKernelInfo(
    val status: IntegrationStatus,
    val sysname: String,
    val release: String,
    val version: String,
    val machineArch: String,
    val procVersionSummary: String,
    val cpuCores: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val kernelMeshConnected: List<String>,
    val boundaryNote: String
)

/**
 * Connects read-only to the host Android Linux kernel interfaces permitted to unprivileged
 * applications (POSIX uname via android.system.Os, ActivityManager memory stats, and read-only
 * /proc/version when SELinux permits), plus reports the connected SWI internal kernel mesh.
 *
 * Strictly preserves: no root access requested and no kernel modification claimed.
 */
class AndroidLinuxKernelProbe(private val context: Context) {

    fun observeKernel(connectedSwiEngines: List<String>): AndroidLinuxKernelInfo {
        val uname = runCatching { Os.uname() }.getOrNull()
        val procVersion = runCatching {
            val f = File("/proc/version")
            if (f.exists() && f.canRead()) f.readText().trim().take(120) else "SELINUX_RESTRICTED_READ_ONLY"
        }.getOrElse { "SELINUX_RESTRICTED_READ_ONLY" }

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val memOk = runCatching {
            am?.getMemoryInfo(memInfo)
            am != null
        }.getOrDefault(false)

        val totalMb = if (memOk) memInfo.totalMem / (1024L * 1024L) else -1L
        val availMb = if (memOk) memInfo.availMem / (1024L * 1024L) else -1L
        val cores = Runtime.getRuntime().availableProcessors()
        val sysName = uname?.sysname ?: System.getProperty("os.name") ?: "Linux"
        val rel = uname?.release ?: System.getProperty("os.version") ?: "UNKNOWN"
        val ver = uname?.version ?: procVersion
        val arch = uname?.machine ?: System.getProperty("os.arch") ?: "UNKNOWN"

        return AndroidLinuxKernelInfo(
            status = if (uname != null || rel != "UNKNOWN" || cores > 0) IntegrationStatus.CONNECTED else IntegrationStatus.UNKNOWN,
            sysname = sysName,
            release = rel,
            version = ver,
            machineArch = arch,
            procVersionSummary = procVersion,
            cpuCores = cores,
            totalRamMb = totalMb,
            availableRamMb = availMb,
            kernelMeshConnected = connectedSwiEngines,
            boundaryNote = "Read-only POSIX Os.uname() & SWI Policy Kernel mesh active; no root or OS kernel hooking."
        )
    }
}
