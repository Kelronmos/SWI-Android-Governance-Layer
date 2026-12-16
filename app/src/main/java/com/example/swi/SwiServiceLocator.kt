package com.example.swi

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.swi.audit.AuditRepository
import com.example.swi.boot.BootDiagnosticCoordinator
import com.example.swi.boot.DefaultDiagnosticChecksRunner
import com.example.swi.boot.DeviceObserver
import com.example.swi.core.CheckStatus
import com.example.swi.core.CoreComponentBoundary
import com.example.swi.core.CoreComponentId
import com.example.swi.core.IntegrationStatus
import com.example.swi.core.JoeAuthorityEngine
import com.example.swi.core.SwiKernel
import com.example.swi.lifecycle.LifecycleManager
import com.example.swi.nist.NistEvidenceFramework
import com.example.swi.notifications.BootNotificationManager
import com.example.swi.registry.KelronmosRepoVerifier
import com.example.swi.registry.PlatformAdapterRegistry
import com.example.swi.registry.RegistryState
import com.example.swi.registry.UniversalRegistry
import com.example.swi.security.AccountabilityAcceptanceState
import com.example.swi.security.AccountabilityManager
import com.example.swi.security.AlitaHardwareProbe
import com.example.swi.security.AndroidLinuxKernelProbe
import com.example.swi.security.FireflyLocalRouter
import com.example.swi.security.JoeAssistantGovernor
import com.example.swi.security.QrEnrolmentModule
import com.example.swi.sentinel.SentinelVerifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.swiDataStore by preferencesDataStore(name = "swi_preferences")

class SwiAppContainer(private val appContext: Context) {
    internal fun matchesContext(context: Context): Boolean = appContext === context

    val auditRepository = AuditRepository(appContext)
    val joeEngine = JoeAuthorityEngine()
    val swiKernel = SwiKernel(joeEngine)
    val assistantGovernor = JoeAssistantGovernor(joeEngine, swiKernel)
    val alitaProbe = AlitaHardwareProbe(appContext)
    val fireflyRouter = FireflyLocalRouter(appContext)
    val linuxKernelProbe = AndroidLinuxKernelProbe(appContext)
    val nistFramework = NistEvidenceFramework(appContext)
    val universalRegistry = UniversalRegistry()
    val kelronmosRepoVerifier = KelronmosRepoVerifier()
    val platformAdapters = PlatformAdapterRegistry()
    val lifecycleManager = LifecycleManager(universalRegistry, platformAdapters, swiKernel)
    val qrEnrolment = QrEnrolmentModule()
    val accountabilityManager = AccountabilityManager()
    val deviceObserver = DeviceObserver(appContext)
    val sentinelVerifier = SentinelVerifier(appContext)
    val notificationManager = BootNotificationManager(appContext)

    val bootCoordinator = BootDiagnosticCoordinator(
        checksRunner = DefaultDiagnosticChecksRunner(
            deviceObserver = deviceObserver,
            sentinelVerifier = sentinelVerifier,
            registrySummaryCheck = {
                val all = universalRegistry.listAll()
                val hasRevoked = all.any { it.registryState == RegistryState.REVOKED }
                val hasVerified = all.any { it.registryState == RegistryState.VERIFIED }
                val status = when {
                    hasRevoked -> CheckStatus.FAIL
                    hasVerified -> CheckStatus.PASS
                    else -> CheckStatus.UNKNOWN
                }
                val notes = buildList {
                    if (!hasVerified) {
                        add("Prototype registry manifests are UNSIGNED/UNVERIFIED; component verification remains UNKNOWN until signed release manifests are verified.")
                    }
                }
                status to notes
            }
        ),
        notificationManager = notificationManager,
        onRecordCompleted = { record ->
            auditRepository.recordDiagnostic(record)
        }
    )

    val bootDiagnosticsEnabledFlow: Flow<Boolean> = appContext.swiDataStore.data.map { prefs ->
        prefs[KEY_BOOT_DIAGNOSTICS_ENABLED] ?: true
    }

    val accountabilityStateFlow: Flow<AccountabilityAcceptanceState> = appContext.swiDataStore.data.map { prefs ->
        val raw = prefs[KEY_ACCOUNTABILITY_STATE]
        runCatching { AccountabilityAcceptanceState.valueOf(raw ?: "") }
            .getOrDefault(AccountabilityAcceptanceState.NOT_REVIEWED)
    }

    val cameraVerifiedFlow: Flow<Boolean> = appContext.swiDataStore.data.map { prefs ->
        prefs[KEY_CAMERA_VERIFIED] ?: false
    }

    fun isBootDiagnosticsEnabledSync(): Boolean = runBlocking {
        bootDiagnosticsEnabledFlow.first()
    }

    suspend fun setBootDiagnosticsEnabled(enabled: Boolean) {
        appContext.swiDataStore.edit { prefs ->
            prefs[KEY_BOOT_DIAGNOSTICS_ENABLED] = enabled
        }
        auditRepository.recordEvent(
            category = "SETTINGS",
            summary = "Boot diagnostics integration ${if (enabled) "enabled" else "disabled"} by user.",
            outcome = "OBSERVED"
        )
    }

    suspend fun setAccountabilityState(state: AccountabilityAcceptanceState) {
        appContext.swiDataStore.edit { prefs ->
            prefs[KEY_ACCOUNTABILITY_STATE] = state.name
            if (state == AccountabilityAcceptanceState.DECLINED) {
                prefs[KEY_CAMERA_VERIFIED] = false
            }
        }
        auditRepository.recordEvent(
            category = "ACCOUNTABILITY",
            summary = "User set voluntary accountability state to ${state.name}.",
            outcome = "OBSERVED"
        )
    }

    suspend fun setCameraVerified(verified: Boolean, channel: String) {
        appContext.swiDataStore.edit { prefs ->
            prefs[KEY_CAMERA_VERIFIED] = verified
        }
        auditRepository.recordEvent(
            category = "CAMERA_PRODUCTION_GATE",
            summary = "Camera verification state updated to $verified via $channel.",
            outcome = if (verified) "AUTHORIZED" else "REVOKED"
        )
    }

    fun observeConnectedKernelMesh() = linuxKernelProbe.observeKernel(
        connectedSwiEngines = listOf(
            "SWI_POLICY_KERNEL",
            "JOE_LOCAL_AND_ASSIST_KERNEL",
            "ALITA_ANDROID_KEYSTORE_PROBE",
            "SENTINEL_LOCAL_SHA256",
            "FIREFLY_LOCAL_ROUTER",
            "CEK_RECONCILER",
            "QR_CAMERAX_MLKIT_1200DPI",
            "NIST_REPRO_FRAMEWORK"
        )
    )

    fun getCoreComponentBoundaries(): List<CoreComponentBoundary> {
        val alita = alitaProbe.probe()
        val firefly = fireflyRouter.inspectRoutes()
        val sentinel = sentinelVerifier.verify()
        val kernelInfo = observeConnectedKernelMesh()

        return listOf(
            CoreComponentBoundary(
                id = CoreComponentId.SWI_KERNEL,
                displayName = "SWI Kernel",
                roleSummary = "Policy kernel + read-only Linux uname (${kernelInfo.release}, ${kernelInfo.machineArch}) probe.",
                status = IntegrationStatus.CONNECTED,
                authorityScope = "Connected: In-process policy kernel + POSIX uname mesh (no root/OS hook)",
                limitations = kernelInfo.boundaryNote
            ),
            CoreComponentBoundary(
                id = CoreComponentId.JOE,
                displayName = "JOE",
                roleSummary = "Human authority evaluator + Device Assistant On-Device API Governor (ROLE_ASSISTANT / ACTION_ASSIST).",
                status = IntegrationStatus.CONNECTED,
                authorityScope = "Connected locally: Scoped grants + Keyguard/Biometric + Assistant Governor (Remote server NOT_CONNECTED)",
                limitations = "Boot diagnostics, notifications, and Device Assistant can never create an unapproved remote production grant."
            ),
            CoreComponentBoundary(
                id = CoreComponentId.ALITA,
                displayName = "ALITA",
                roleSummary = "AndroidKeyStore / TEE / StrongBox hardware posture probe.",
                status = alita.status,
                authorityScope = alita.scopeSummary,
                limitations = alita.limitations.joinToString(" ")
            ),
            CoreComponentBoundary(
                id = CoreComponentId.SENTINEL,
                displayName = "Sentinel",
                roleSummary = "Local SHA-256 evidence checker + hardware sensor & camera telemetry.",
                status = IntegrationStatus.CONNECTED,
                authorityScope = "Connected locally: Read-only SHA-256 verifier + sensors (External Termux IPC: ${sentinel.integrationStatus.name})",
                limitations = "Read-only over local evidence directory; external Termux daemon remains ${sentinel.integrationStatus.name}."
            ),
            CoreComponentBoundary(
                id = CoreComponentId.FIREFLY,
                displayName = "Firefly",
                roleSummary = "Discovery, network, display cast, share targets, and print routing.",
                status = firefly.status,
                authorityScope = firefly.scopeSummary,
                limitations = "FIREFLY_ROUTE != PERMISSION."
            ),
            CoreComponentBoundary(
                id = CoreComponentId.CEK,
                displayName = "CEK",
                roleSummary = "Claimed vs established evidence reconciliation & NIST claim auditor.",
                status = IntegrationStatus.CONNECTED,
                authorityScope = "Connected: Reconciles local proof, failure register, & NIST claims",
                limitations = "CEK cannot bypass JOE authorization."
            ),
            CoreComponentBoundary(
                id = CoreComponentId.UNIVERSAL_ADAPTER,
                displayName = "Universal Adapter",
                roleSummary = "Canonical capability identity and cross-platform compatibility boundaries.",
                status = IntegrationStatus.CONNECTED,
                authorityScope = "Connected: Android adapter + Print/Share/Cast/Camera active (Windows/Linux/macOS/iOS remote agents NOT_CONNECTED)",
                limitations = "Cannot perform privileged operations on remote OS targets without an authenticated remote agent."
            ),
            CoreComponentBoundary(
                id = CoreComponentId.COMMONSENSE,
                displayName = "Commonsense & NIST",
                roleSummary = "Operational lessons & NIST Proof/Reproducibility Framework (CSF 2.0, SP 800-53 r5.2.0, AI RMF).",
                status = IntegrationStatus.CONNECTED,
                authorityScope = "Connected: Reproducible local evidence bundle + SHA256SUMS generator (Advisory != Certification)",
                limitations = "NIST mapping and local tests do not establish certification or production authorization."
            )
        )
    }

    companion object {
        private val KEY_BOOT_DIAGNOSTICS_ENABLED = booleanPreferencesKey("boot_diagnostics_enabled")
        private val KEY_ACCOUNTABILITY_STATE = stringPreferencesKey("accountability_state")
        private val KEY_CAMERA_VERIFIED = booleanPreferencesKey("camera_verified")
    }
}

object SwiServiceLocator {
    @Volatile
    private var instance: SwiAppContainer? = null

    fun getInstance(context: Context): SwiAppContainer {
        val appCtx = context.applicationContext
        val current = instance
        if (current != null && current.matchesContext(appCtx)) {
            return current
        }
        return synchronized(this) {
            val locked = instance
            if (locked != null && locked.matchesContext(appCtx)) {
                locked
            } else {
                SwiAppContainer(appCtx).also { instance = it }
            }
        }
    }
}
