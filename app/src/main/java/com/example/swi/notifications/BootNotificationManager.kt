package com.example.swi.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.swi.core.BootState
import com.example.swi.core.DiagnosticOutcome

data class NotificationPublishResult(
    val published: Boolean,
    val state: BootState,
    val notificationId: Int,
    val reason: String
)

/**
 * Consolidated, low-interruption notification publisher for boot diagnostics.
 * - Uses a single stable notification ID (1001) so repeated runs replace rather than spam.
 * - Never sends per-stage notifications or notifications from late/cancelled workers.
 * - Never claims notification delivery when POST_NOTIFICATIONS or channel is disabled.
 * - Action "OPEN DIAGNOSTIC DETAILS" opens details only on explicit user tap.
 */
class BootNotificationManager(private val context: Context) {

    private val lock = Any()
    private var lastPublishedRunId: String? = null

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            val bootSummaryChannel = NotificationChannel(
                CHANNEL_BOOT_SUMMARY,
                context.getString(R.string.channel_boot_summary_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_boot_summary_desc)
                setShowBadge(false)
            }

            val securityEventsChannel = NotificationChannel(
                CHANNEL_SECURITY_EVENTS,
                context.getString(R.string.channel_security_events_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_security_events_desc)
            }

            nm.createNotificationChannel(bootSummaryChannel)
            nm.createNotificationChannel(securityEventsChannel)
        }
    }

    fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        val compat = NotificationManagerCompat.from(context)
        if (!compat.areNotificationsEnabled()) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val channel = nm?.getNotificationChannel(CHANNEL_BOOT_SUMMARY)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                return false
            }
        }
        return true
    }

    fun publishBootSummary(
        runId: String,
        outcome: DiagnosticOutcome,
        isCancelledOrLate: Boolean = false
    ): NotificationPublishResult = synchronized(lock) {
        if (isCancelledOrLate) {
            return NotificationPublishResult(
                published = false,
                state = BootState.DIAGNOSTIC_CANCELLED,
                notificationId = BOOT_SUMMARY_NOTIFICATION_ID,
                reason = "Cancelled or late worker prevented from publishing notification."
            )
        }

        if (lastPublishedRunId == runId) {
            return NotificationPublishResult(
                published = false,
                state = BootState.NOTIFICATION_PUBLISHED,
                notificationId = BOOT_SUMMARY_NOTIFICATION_ID,
                reason = "Duplicate notification suppressed for runId=$runId."
            )
        }

        ensureChannels()

        if (!canPostNotifications()) {
            return NotificationPublishResult(
                published = false,
                state = BootState.NOTIFICATION_UNAVAILABLE,
                notificationId = BOOT_SUMMARY_NOTIFICATION_ID,
                reason = "POST_NOTIFICATIONS denied or notification channel disabled."
            )
        }

        val (title, body) = when (outcome) {
            DiagnosticOutcome.READY -> Pair(
                context.getString(R.string.notif_ready_title),
                context.getString(R.string.notif_ready_body)
            )
            DiagnosticOutcome.DEGRADED -> Pair(
                context.getString(R.string.notif_degraded_title),
                context.getString(R.string.notif_degraded_body)
            )
            DiagnosticOutcome.UNKNOWN -> Pair(
                context.getString(R.string.notif_unknown_title),
                context.getString(R.string.notif_unknown_body)
            )
        }

        val openDetailsIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_DIAGNOSTIC_DETAILS
            putExtra(EXTRA_RUN_ID, runId)
            putExtra(EXTRA_OPEN_DIAGNOSTIC_DETAILS, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            BOOT_SUMMARY_NOTIFICATION_ID,
            openDetailsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_BOOT_SUMMARY)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(
                0,
                context.getString(R.string.notif_action_open_details),
                pendingIntent
            )
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(BOOT_SUMMARY_NOTIFICATION_ID, notification)
            lastPublishedRunId = runId
            NotificationPublishResult(
                published = true,
                state = BootState.NOTIFICATION_PUBLISHED,
                notificationId = BOOT_SUMMARY_NOTIFICATION_ID,
                reason = "Consolidated boot summary published for $outcome."
            )
        } catch (se: SecurityException) {
            NotificationPublishResult(
                published = false,
                state = BootState.NOTIFICATION_UNAVAILABLE,
                notificationId = BOOT_SUMMARY_NOTIFICATION_ID,
                reason = "Notification permission rejected at dispatch: ${se.message}"
            )
        }
    }

    fun clearBootSummaryNotification() {
        NotificationManagerCompat.from(context).cancel(BOOT_SUMMARY_NOTIFICATION_ID)
    }

    companion object {
        const val CHANNEL_BOOT_SUMMARY = "swi_boot_summary"
        const val CHANNEL_SECURITY_EVENTS = "swi_security_events"
        const val BOOT_SUMMARY_NOTIFICATION_ID = 1001
        const val ACTION_OPEN_DIAGNOSTIC_DETAILS = "org.swi.universal.ACTION_OPEN_DIAGNOSTIC_DETAILS"
        const val EXTRA_OPEN_DIAGNOSTIC_DETAILS = "extra_open_diagnostic_details"
        const val EXTRA_RUN_ID = "extra_run_id"
    }
}
