package org.swi.universal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import com.example.swi.SwiServiceLocator

/**
 * Permitted Android boot receiver in package org.swi.universal.
 * - Listens for ACTION_BOOT_COMPLETED, ACTION_LOCKED_BOOT_COMPLETED, and MY_PACKAGE_REPLACED.
 * - Guards against credential-encrypted storage access during locked Direct Boot.
 * - Validates user preference and active run deduplication.
 * - Schedules bounded StartupDiagnosticWorker via WorkManager.
 * - Returns immediately without blocking main thread or launching any Activity.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val appContext = context.applicationContext
        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val um = appContext.getSystemService(Context.USER_SERVICE) as? UserManager
            if (um != null && !um.isUserUnlocked) {
                // Defer to ACTION_BOOT_COMPLETED once credential-encrypted storage unlocks.
                return
            }
        }

        val container = runCatching { SwiServiceLocator.getInstance(appContext) }.getOrNull() ?: return

        val bootEnabled = runCatching { container.isBootDiagnosticsEnabledSync() }.getOrDefault(false)
        if (!bootEnabled) {
            container.auditRepository.recordEvent(
                category = "BOOT_RECEIVER",
                summary = "Broadcast ($action) observed; StartupDiagnosticWorker not scheduled because boot diagnostics is disabled or storage is unavailable.",
                outcome = "OBSERVED"
            )
            return
        }

        if (container.bootCoordinator.isRunActive()) {
            container.auditRepository.recordEvent(
                category = "BOOT_RECEIVER",
                summary = "Repeated broadcast ($action) ignored while diagnostic run is already active.",
                outcome = "DEDUPLICATED"
            )
            return
        }

        val scheduled = runCatching {
            val workId = StartupDiagnosticWorker.enqueue(
                context = appContext,
                trigger = action,
                replaceExisting = false,
                normalTargetMs = StartupDiagnosticWorker.NORMAL_TARGET_MS,
                absoluteDeadlineMs = StartupDiagnosticWorker.ABSOLUTE_DEADLINE_MS
            )
            container.auditRepository.recordEvent(
                category = "BOOT_RECEIVER",
                summary = "Observed $action and scheduled StartupDiagnosticWorker ($workId) with ${StartupDiagnosticWorker.NORMAL_TARGET_MS}ms/${StartupDiagnosticWorker.ABSOLUTE_DEADLINE_MS}ms time bounds.",
                outcome = "SCHEDULED"
            )
            true
        }.getOrElse { err ->
            container.auditRepository.recordEvent(
                category = "BOOT_RECEIVER",
                summary = "Failed to schedule StartupDiagnosticWorker for $action: ${err.message}",
                outcome = "STARTUP_RESTRICTED"
            )
            false
        }

        if (!scheduled) return
    }

    companion object {
        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}
