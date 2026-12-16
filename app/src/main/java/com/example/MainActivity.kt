package com.example

import android.app.assist.AssistContent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.swi.notifications.BootNotificationManager
import com.example.swi.security.AccountabilityAcceptanceState
import com.example.swi.security.ScannerCameraMode
import com.example.swi.ui.SwiDashboardViewModel
import com.example.swi.ui.screens.AboutDocumentationScreen
import com.example.swi.ui.screens.AuditHistoryScreen
import com.example.swi.ui.screens.ComponentRegistryScreen
import com.example.swi.ui.screens.DeviceInfoScreen
import com.example.swi.ui.screens.DiagnosticsScreen
import com.example.swi.ui.screens.InstallManagerScreen
import com.example.swi.ui.screens.JoeAuthorityScreen
import com.example.swi.ui.screens.MainDashboardScreen
import com.example.swi.ui.screens.ModulesHubScreen
import com.example.swi.ui.screens.NistEvidenceScreen
import com.example.swi.ui.screens.QrEnrolmentScreen
import com.example.swi.ui.screens.RollbackManagerScreen
import com.example.swi.ui.screens.SecurityStatusScreen
import com.example.swi.ui.screens.SentinelEvidenceScreen
import com.example.swi.ui.screens.SettingsScreen
import com.example.swi.ui.screens.SwiRoutes
import com.example.swi.ui.screens.UninstallManagerScreen
import com.example.swi.ui.screens.UpdateManagerScreen
import com.example.swi.ui.screens.WelcomeEnrolmentScreen
import com.example.ui.theme.SwiUniversalTheme

class MainActivity : FragmentActivity() {
    private var latestAssistJsonProvider: (() -> String)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val openDetailsFromNotification = shouldOpenDiagnosticsFromIntent(intent)
        val incomingAssistIntent = intent.takeIf { isAssistActionIntent(it) }
        setContent {
            SwiUniversalTheme {
                val vm: SwiDashboardViewModel = viewModel()
                latestAssistJsonProvider = { vm.buildAssistContentJson() }
                SwiUniversalApp(
                    openDetailsFromNotification = openDetailsFromNotification,
                    incomingAssistIntent = incomingAssistIntent,
                    viewModel = vm
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        runCatching {
            val structured = latestAssistJsonProvider?.invoke()
                ?: """{"@context":"https://schema.org","@type":"SoftwareApplication","name":"SWI Universal","contextRedacted":true}"""
            outContent.structuredData = structured
            outContent.webUri = Uri.parse("https://swi.universal.local/dashboard")
        }
    }

    private fun shouldOpenDiagnosticsFromIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.action == BootNotificationManager.ACTION_OPEN_DIAGNOSTIC_DETAILS ||
            intent.getBooleanExtra(BootNotificationManager.EXTRA_OPEN_DIAGNOSTIC_DETAILS, false)
    }

    private fun isAssistActionIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_ASSIST || action == Intent.ACTION_VOICE_COMMAND
    }
}

private data class TopLevelNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

private val TopLevelItems = listOf(
    TopLevelNavItem(SwiRoutes.DASHBOARD, "Dashboard", Icons.Default.Dashboard, "nav_dashboard"),
    TopLevelNavItem(SwiRoutes.REGISTRY, "Registry", Icons.Default.Storage, "nav_registry"),
    TopLevelNavItem(SwiRoutes.DIAGNOSTICS, "Diagnostics", Icons.Default.Memory, "nav_diagnostics"),
    TopLevelNavItem(SwiRoutes.JOE_AUTHORITY, "Authority", Icons.Default.Security, "nav_authority"),
    TopLevelNavItem(SwiRoutes.MODULES_HUB, "Modules", Icons.Default.Apps, "nav_modules")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwiUniversalApp(
    openDetailsFromNotification: Boolean = false,
    incomingAssistIntent: Intent? = null,
    viewModel: SwiDashboardViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: SwiRoutes.DASHBOARD

    LaunchedEffect(openDetailsFromNotification, incomingAssistIntent) {
        if (incomingAssistIntent != null) {
            viewModel.receiveDeviceAssistIntent(incomingAssistIntent)
            navController.navigate(SwiRoutes.JOE_AUTHORITY) {
                launchSingleTop = true
            }
        } else if (openDetailsFromNotification) {
            navController.navigate(SwiRoutes.DIAGNOSTICS) {
                launchSingleTop = true
            }
        }
    }

    val isTopLevelTab = currentRoute in setOf(
        SwiRoutes.DASHBOARD,
        SwiRoutes.REGISTRY,
        SwiRoutes.MODULES_HUB
    )

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    val navigateBack: () -> Unit = {
        if (!navController.popBackStack()) {
            navController.navigate(SwiRoutes.DASHBOARD) {
                popUpTo(SwiRoutes.DASHBOARD) { inclusive = true }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail && isTopLevelTab) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    TopLevelItems.forEach { item ->
                        NavigationRailItem(
                            selected = currentRoute == item.route,
                            onClick = { navigateTo(item.route) },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    if (isTopLevelTab) {
                        TopAppBar(
                            title = {
                                Text(
                                    text = "SWI Universal",
                                    style = MaterialTheme.typography.headlineMedium
                                )
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                                titleContentColor = MaterialTheme.colorScheme.onBackground
                            )
                        )
                    }
                },
                bottomBar = {
                    if (!useRail && isTopLevelTab) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            TopLevelItems.forEach { item ->
                                NavigationBarItem(
                                    selected = currentRoute == item.route,
                                    onClick = { navigateTo(item.route) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    label = { Text(item.label) },
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(modifier = Modifier.widthIn(max = 860.dp)) {
                        NavHost(
                            navController = navController,
                            startDestination = SwiRoutes.DASHBOARD
                        ) {
                            composable(SwiRoutes.DASHBOARD) {
                                MainDashboardScreen(
                                    state = state,
                                    onNavigate = navigateTo,
                                    onRunDiagnostic = { viewModel.runBoundedDiagnosticNow() },
                                    contentPadding = innerPadding
                                )
                            }
                            composable(SwiRoutes.WELCOME) {
                                WelcomeEnrolmentScreen(
                                    state = state,
                                    agreementText = viewModel.agreementText,
                                    safeguards = viewModel.fairReviewSafeguards,
                                    onAcceptAccountability = {
                                        viewModel.setAccountabilityState(AccountabilityAcceptanceState.ACCEPTED_VOLUNTARILY)
                                        viewModel.setScannerMode(ScannerCameraMode.FRONT_FACE_NOSE)
                                        navigateTo(SwiRoutes.QR_ENROLMENT)
                                    },
                                    onDeclineAccountability = {
                                        viewModel.setAccountabilityState(AccountabilityAcceptanceState.DECLINED)
                                    },
                                    onContinueToDashboard = { navigateTo(SwiRoutes.DASHBOARD) },
                                    onOpenQrEnrolment = { navigateTo(SwiRoutes.QR_ENROLMENT) },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.REGISTRY) {
                                ComponentRegistryScreen(
                                    state = state,
                                    onCheckKelronmosRepo = { token -> viewModel.checkKelronmosRepositories(token) },
                                    onOpenInstall = { navigateTo(SwiRoutes.INSTALL_MANAGER) },
                                    onOpenUpdate = { navigateTo(SwiRoutes.UPDATE_MANAGER) },
                                    onBack = null,
                                    contentPadding = innerPadding
                                )
                            }
                            composable(SwiRoutes.DEVICE_INFO) {
                                DeviceInfoScreen(
                                    state = state,
                                    onRefresh = { viewModel.refreshObservations() },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.DIAGNOSTICS) {
                                DiagnosticsScreen(
                                    state = state,
                                    onRunDiagnostic = { viewModel.runBoundedDiagnosticNow() },
                                    onScheduleWorkManager = { viewModel.scheduleWorkManagerDiagnostic() },
                                    onSimulateBootBroadcast = { viewModel.simulateBootBroadcastOnDevice() },
                                    onShareJson = { viewModel.shareLatestDiagnosticJson() },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.SECURITY_STATUS) {
                                SecurityStatusScreen(
                                    state = state,
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.SENTINEL_EVIDENCE) {
                                SentinelEvidenceScreen(
                                    state = state,
                                    onRefresh = { viewModel.refreshObservations() },
                                    onCreateTestFixture = { viewModel.createLocalEvidenceFixture() },
                                    onSimulateTamper = { viewModel.simulateEvidenceTamper() },
                                    onClearFixture = { viewModel.clearLocalEvidenceFixture() },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.JOE_AUTHORITY) {
                                val uiContext = androidx.compose.ui.platform.LocalContext.current
                                JoeAuthorityScreen(
                                    state = state,
                                    onTestJoeEvaluation = { human, role, action, scope, source, verified ->
                                        viewModel.evaluateJoePolicyCheck(
                                            humanIdentity = human,
                                            role = role,
                                            workflow = "DIAGNOSTIC_INSPECTION",
                                            action = action,
                                            scope = scope,
                                            source = source,
                                            evidenceVerified = verified
                                        )
                                    },
                                    onAuthorizeFullLocalSwi = { human, role, confirmed ->
                                        viewModel.authorizeFullLocalSwiOperations(human, role, confirmed)
                                    },
                                    onRevokeGrant = { grantId -> viewModel.revokeJoeGrant(grantId) },
                                    onRevokeAllGrants = { viewModel.revokeAllJoeGrants() },
                                    onSetGovernanceMode = { mode -> viewModel.setAssistantGovernanceMode(mode) },
                                    onToggleAssistRedact = { redact -> viewModel.setAssistContentRedaction(redact) },
                                    onBuildAssistRoleIntent = { viewModel.buildAssistRoleIntent(uiContext) },
                                    onOpenAssistantSettings = { viewModel.openSystemAssistantSettings() },
                                    onLaunchSystemAssistant = { viewModel.launchSystemDeviceAssistant(uiContext) },
                                    onRefreshAssistant = { viewModel.refreshAssistantStatus() },
                                    onTestGovernedAssistantAction = { action ->
                                        viewModel.governAssistantProposedAction(action)
                                    },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.INSTALL_MANAGER) {
                                InstallManagerScreen(
                                    state = state,
                                    onEvaluateInstall = { id, platform ->
                                        viewModel.evaluateInstallFlow(id, platform)
                                    },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.UPDATE_MANAGER) {
                                UpdateManagerScreen(
                                    state = state,
                                    onEvaluateUpdate = { cap, ver, code ->
                                        viewModel.evaluateUpdateFlow(cap, ver, code)
                                    },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.ROLLBACK_MANAGER) {
                                RollbackManagerScreen(
                                    state = state,
                                    onEvaluateRollback = { cap ->
                                        viewModel.evaluateRollbackFlow(cap)
                                    },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.UNINSTALL_MANAGER) {
                                UninstallManagerScreen(
                                    state = state,
                                    onSelectOption = { option, componentId ->
                                        viewModel.handleUninstallOption(option, componentId)
                                    },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.QR_ENROLMENT) {
                                val uiContext = androidx.compose.ui.platform.LocalContext.current
                                QrEnrolmentScreen(
                                    state = state,
                                    onGenerateChallenge = { viewModel.generateQrChallenge() },
                                    onRedeemChallenge = { challenge, overrideDevice ->
                                        viewModel.redeemQrChallenge(challenge, overrideDevice)
                                    },
                                    onQrPayloadScanned = { raw, source ->
                                        viewModel.onQrPayloadScanned(raw, source)
                                    },
                                    onCancelChallenge = { id -> viewModel.cancelQrChallenge(id) },
                                    onToggleScanner = { active -> viewModel.setScannerActive(active) },
                                    onSwitchScannerMode = { mode -> viewModel.setScannerMode(mode) },
                                    onFaceTelemetry = { obs -> viewModel.onFaceTelemetryUpdated(obs) },
                                    onConfirmSwiNose = { obs, delta -> viewModel.confirmSwiNoseHumanProof(obs, delta) },
                                    onConfirmProximityTouch = { snap, dur ->
                                        viewModel.confirmProximityTouchHumanProof(snap, dur)
                                    },
                                    onFingerprintResult = { res -> viewModel.recordFingerprintCheckResult(res) },
                                    onCastQr = { ch, disp -> viewModel.castQrToExternalDisplay(uiContext, ch, disp) },
                                    onStopCast = { viewModel.stopCastingQr() },
                                    onRefreshDisplays = { viewModel.refreshExternalDisplays() },
                                    onShareQrImage = { ch -> viewModel.shareQrChallengeImage(ch) },
                                    onShareQrLink = { ch -> viewModel.shareQrChallengeLink(ch) },
                                    onCopyQrPayload = { ch -> viewModel.copyQrPayload(ch) },
                                    onPrintQr = { ch -> viewModel.printQrChallenge(uiContext, ch) },
                                    onUpdateOperator = { op, role -> viewModel.updateOperatorLogin(op, role) },
                                    onGenerate1200DpiJpg = { viewModel.generate1200DpiMachineBindingJpg() },
                                    onShareJpg = { viewModel.shareLatest1200DpiJpg() },
                                    onSaveJpgToPictures = { viewModel.exportLatest1200DpiJpgToGallery() },
                                    onPrintJpg = { viewModel.printLatest1200DpiJpg(uiContext) },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.AUDIT_HISTORY) {
                                AuditHistoryScreen(
                                    state = state,
                                    onClearAudit = { viewModel.clearLocalAudit() },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.SETTINGS) {
                                SettingsScreen(
                                    state = state,
                                    onToggleBootDiagnostics = { enabled ->
                                        viewModel.setBootDiagnosticsEnabled(enabled)
                                    },
                                    onRefreshPermissions = { viewModel.refreshObservations() },
                                    onOpenChannelSettings = { viewModel.openNotificationChannelSettings() },
                                    onOpenAppSettings = { viewModel.openAndroidAppSettings() },
                                    onOpenUninstall = { navigateTo(SwiRoutes.UNINSTALL_MANAGER) },
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.ABOUT) {
                                AboutDocumentationScreen(
                                    state = state,
                                    onBack = navigateBack
                                )
                            }
                            composable(SwiRoutes.MODULES_HUB) {
                                ModulesHubScreen(
                                    state = state,
                                    onNavigate = navigateTo,
                                    contentPadding = innerPadding
                                )
                            }
                            composable(SwiRoutes.NIST_EVIDENCE) {
                                NistEvidenceScreen(
                                    state = state,
                                    onRunNistPackage = { viewModel.runNistReproPackage() },
                                    onShareNistManifest = { viewModel.shareNistSha256Manifest() },
                                    onBack = navigateBack
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
